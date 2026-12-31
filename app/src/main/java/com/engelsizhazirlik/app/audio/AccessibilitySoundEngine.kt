package com.engelsizhazirlik.app.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.accessibility.AccessibilityManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Synthesizes clean acoustic cues using AudioTrack with USAGE_ASSISTANCE_ACCESSIBILITY and
 * CONTENT_TYPE_SONIFICATION without ever requesting AudioFocus, so TalkBack and Jieshuo
 * speech output is never interrupted.
 * Guarantees AudioTrack release inside finally blocks and attenuates gain while touch exploration is active.
 */
@Singleton
class AccessibilitySoundEngine @Inject constructor(
    @ApplicationContext private val context: Context?
) {
    constructor() : this(null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile
    private var activeToneJob: Job? = null

    private val sampleRate = 24000
    private val accessibilityAttributes: AudioAttributes by lazy {
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
    }

    private val clickSamples: ShortArray by lazy { generateTone(freqHz = 720.0, durationMs = 45, decay = 28.0, gain = 0.28) }
    private val correctSamples: ShortArray by lazy {
        concatSamples(
            generateTone(freqHz = 523.25, durationMs = 95, decay = 8.0, gain = 0.30),
            generateTone(freqHz = 659.25, durationMs = 135, decay = 6.0, gain = 0.32)
        )
    }
    private val wrongSamples: ShortArray by lazy {
        concatSamples(
            generateTone(freqHz = 280.0, durationMs = 120, decay = 6.0, gain = 0.32),
            generateTone(freqHz = 210.0, durationMs = 170, decay = 5.0, gain = 0.30)
        )
    }
    private val gongSamples: ShortArray by lazy {
        generateGong(baseFreqHz = 330.0, durationMs = 900)
    }

    fun playOptionClick(enabled: Boolean) {
        if (!enabled) return
        playPcmAsync(clickSamples)
    }

    fun playCorrectChime(enabled: Boolean) {
        if (!enabled) return
        playPcmAsync(correctSamples)
    }

    fun playWrongAlert(enabled: Boolean) {
        if (!enabled) return
        playPcmAsync(wrongSamples)
    }

    fun playFiveMinuteGong(enabled: Boolean) {
        if (!enabled) return
        playPcmAsync(gongSamples)
    }

    fun stopAll() {
        activeToneJob?.cancel()
        activeToneJob = null
    }

    fun triggerHaptic(view: View?, enabled: Boolean, isWarning: Boolean = false) {
        if (!enabled || view == null) return
        val constant = if (isWarning) {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                HapticFeedbackConstants.REJECT
            } else {
                HapticFeedbackConstants.LONG_PRESS
            }
        } else {
            HapticFeedbackConstants.KEYBOARD_TAP
        }
        runCatching { view.performHapticFeedback(constant) }
    }

    private fun isScreenReaderActive(): Boolean {
        val ctx = context ?: return false
        return runCatching {
            val manager = ctx.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            manager != null && manager.isEnabled && manager.isTouchExplorationEnabled
        }.getOrDefault(false)
    }

    private fun playPcmAsync(rawSamples: ShortArray) {
        activeToneJob?.cancel()
        val samples = if (isScreenReaderActive()) {
            ShortArray(rawSamples.size) { i -> (rawSamples[i] * 0.55f).toInt().toShort() }
        } else {
            rawSamples
        }
        activeToneJob = scope.launch {
            var track: AudioTrack? = null
            try {
                val byteCount = samples.size * 2
                val format = AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()

                track = AudioTrack.Builder()
                    .setAudioAttributes(accessibilityAttributes)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(byteCount)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(samples, 0, samples.size)
                track.play()
                val waitMs = ((samples.size * 1000L) / sampleRate) + 60L
                delay(waitMs)
            } catch (_: kotlinx.coroutines.CancellationException) {
                // Re-checked cleanup occurs in finally block.
            } catch (_: Throwable) {
                // Acoustic cues must never crash exam flow on audio hardware failures.
            } finally {
                runCatching {
                    track?.pause()
                    track?.flush()
                    track?.stop()
                }
                runCatching {
                    track?.release()
                }
            }
        }
    }

    private fun generateTone(freqHz: Double, durationMs: Int, decay: Double, gain: Double): ShortArray {
        val count = (sampleRate * durationMs) / 1000
        val out = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / sampleRate
            val env = exp(-decay * t) * fadeIn(i, count)
            val sample = sin(2.0 * PI * freqHz * t) * env * gain
            out[i] = (sample.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun generateGong(baseFreqHz: Double, durationMs: Int): ShortArray {
        val count = (sampleRate * durationMs) / 1000
        val out = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / sampleRate
            val env = exp(-3.0 * t) * fadeIn(i, count)
            val wave = (
                0.55 * sin(2.0 * PI * baseFreqHz * t) +
                    0.28 * sin(2.0 * PI * (baseFreqHz * 1.503) * t) +
                    0.17 * sin(2.0 * PI * (baseFreqHz * 2.756) * t)
                ) * env * 0.42
            out[i] = (wave.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun fadeIn(index: Int, total: Int): Double {
        val fadeSamples = (total * 0.05).toInt().coerceAtLeast(1)
        val fadeOutStart = (total * 0.85).toInt()
        return when {
            index < fadeSamples -> index.toDouble() / fadeSamples
            index > fadeOutStart -> (total - index).toDouble() / (total - fadeOutStart).coerceAtLeast(1)
            else -> 1.0
        }
    }

    private fun concatSamples(a: ShortArray, b: ShortArray): ShortArray {
        val merged = ShortArray(a.size + b.size)
        a.copyInto(merged, 0)
        b.copyInto(merged, a.size)
        return merged
    }
}
