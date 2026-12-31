package com.engelsizhazirlik.app.audio

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.accessibility.AccessibilityManager
import com.engelsizhazirlik.app.R
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class StudyTtsState(
    val isReady: Boolean = false,
    val isPlaying: Boolean = false,
    val isPaused: Boolean = false,
    val currentChunkIndex: Int = 0,
    val totalChunks: Int = 0,
    val speechRate: Float = 1.0f,
    val statusMessage: String? = null
)

/**
 * Hands-free Turkish TextToSpeech player for study notes ("Baştan Sona Dinle") with
 * speed control (0.75x - 2.5x), accessibility audio attributes, auto-pause when TalkBack
 * focus or touch exploration changes, lifecycle pause handling, and full shutdown cleanup.
 */
@Singleton
class StudyTtsPlayer @Inject constructor(
    @ApplicationContext private val context: Context
) : TextToSpeech.OnInitListener {

    private val appContext: Context = context.applicationContext ?: context
    private var tts: TextToSpeech? = null
    private var chunks: List<String> = emptyList()
    private var pendingSpeakOnInit: Boolean = false
    private var touchExplorationListener: AccessibilityManager.TouchExplorationStateChangeListener? = null
    private val _state = MutableStateFlow(StudyTtsState())
    val state: StateFlow<StudyTtsState> = _state.asStateFlow()

    fun ensureInitialized() {
        registerTouchExplorationListenerIfNeeded()
        if (tts != null) return
        runCatching {
            tts = TextToSpeech(appContext, this)
        }.onFailure {
            pendingSpeakOnInit = false
            _state.value = _state.value.copy(
                isReady = false,
                isPlaying = false,
                statusMessage = appContext.getString(R.string.study_tts_unavailable)
            )
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val engine = tts ?: return
            runCatching {
                engine.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
            }
            val turkish = Locale.forLanguageTag("tr-TR")
            val langResult = engine.setLanguage(turkish)
            val usable = langResult != TextToSpeech.LANG_MISSING_DATA &&
                langResult != TextToSpeech.LANG_NOT_SUPPORTED
            engine.setSpeechRate(_state.value.speechRate)
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    val idx = utteranceId?.removePrefix("chunk_")?.toIntOrNull() ?: return
                    val current = _state.value
                    if (!current.isPlaying || current.isPaused) return
                    val next = idx + 1
                    if (next < chunks.size) {
                        _state.value = current.copy(currentChunkIndex = next)
                        speakChunk(next)
                    } else {
                        _state.value = current.copy(isPlaying = false, isPaused = false, currentChunkIndex = 0)
                    }
                }

                @Deprecated("Deprecated in Android SDK")
                override fun onError(utteranceId: String?) {
                    _state.value = _state.value.copy(
                        isPlaying = false,
                        isPaused = false,
                        statusMessage = appContext.getString(R.string.study_tts_error)
                    )
                }
            })
            _state.value = _state.value.copy(
                isReady = usable,
                statusMessage = if (usable) null else appContext.getString(R.string.study_tts_unavailable)
            )
            if (usable && pendingSpeakOnInit && chunks.isNotEmpty()) {
                pendingSpeakOnInit = false
                speakChunk(_state.value.currentChunkIndex.coerceIn(0, chunks.lastIndex))
            } else if (!usable) {
                pendingSpeakOnInit = false
                _state.value = _state.value.copy(isPlaying = false)
            }
        } else {
            pendingSpeakOnInit = false
            _state.value = _state.value.copy(
                isReady = false,
                isPlaying = false,
                statusMessage = appContext.getString(R.string.study_tts_unavailable)
            )
        }
    }

    fun startFromBeginning(spokenContent: String, rate: Float) {
        ensureInitialized()
        chunks = splitIntoChunks(spokenContent)
        if (chunks.isEmpty()) return
        setSpeed(rate)
        _state.value = _state.value.copy(
            isPlaying = true,
            isPaused = false,
            currentChunkIndex = 0,
            totalChunks = chunks.size,
            statusMessage = null
        )
        if (_state.value.isReady) {
            pendingSpeakOnInit = false
            speakChunk(0)
        } else {
            pendingSpeakOnInit = true
        }
    }

    fun pause(autoPausedByFocus: Boolean = false) {
        pendingSpeakOnInit = false
        if (!_state.value.isPlaying) return
        runCatching { tts?.stop() }
        _state.value = _state.value.copy(
            isPlaying = false,
            isPaused = true,
            statusMessage = if (autoPausedByFocus) {
                appContext.getString(R.string.study_tts_auto_paused)
            } else {
                null
            }
        )
    }

    fun onLifecyclePause() {
        if (_state.value.isPlaying) {
            pause(autoPausedByFocus = false)
        }
    }

    fun resume() {
        val current = _state.value
        if (chunks.isEmpty() || current.isPlaying) return
        _state.value = current.copy(isPlaying = true, isPaused = false, statusMessage = null)
        if (current.isReady) {
            speakChunk(current.currentChunkIndex.coerceIn(0, chunks.lastIndex))
        } else {
            pendingSpeakOnInit = true
            ensureInitialized()
        }
    }

    fun stop() {
        pendingSpeakOnInit = false
        runCatching { tts?.stop() }
        _state.value = _state.value.copy(
            isPlaying = false,
            isPaused = false,
            currentChunkIndex = 0,
            statusMessage = null
        )
    }

    fun setSpeed(rate: Float) {
        val clamped = rate.coerceIn(0.75f, 2.5f)
        runCatching { tts?.setSpeechRate(clamped) }
        _state.value = _state.value.copy(speechRate = clamped)
    }

    /** Automatically pauses continuous TTS playback when TalkBack / Jieshuo focus moves. */
    fun onAccessibilityFocusChanged() {
        if (_state.value.isPlaying) {
            pause(autoPausedByFocus = true)
        }
    }

    fun shutdown() {
        pendingSpeakOnInit = false
        unregisterTouchExplorationListener()
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        chunks = emptyList()
        _state.value = StudyTtsState(speechRate = _state.value.speechRate)
    }

    private fun registerTouchExplorationListenerIfNeeded() {
        if (touchExplorationListener != null) return
        runCatching {
            val manager = appContext.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
                ?: return
            val listener = AccessibilityManager.TouchExplorationStateChangeListener { enabled ->
                if (enabled && _state.value.isPlaying) {
                    pause(autoPausedByFocus = true)
                }
            }
            manager.addTouchExplorationStateChangeListener(listener)
            touchExplorationListener = listener
        }
    }

    private fun unregisterTouchExplorationListener() {
        val listener = touchExplorationListener ?: return
        runCatching {
            val manager = appContext.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            manager?.removeTouchExplorationStateChangeListener(listener)
        }
        touchExplorationListener = null
    }

    private fun speakChunk(index: Int) {
        val text = chunks.getOrNull(index) ?: return
        val engine = tts ?: return
        if (!_state.value.isReady) return
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "chunk_$index")
    }

    private fun splitIntoChunks(text: String): List<String> {
        return text.split(Regex("""(?<=[.!?])\s+|\n+"""))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }
}
