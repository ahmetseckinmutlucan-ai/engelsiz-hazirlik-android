package com.engelsizhazirlik.app.parser

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Offline bundled Google ML Kit OCR fallback for scanned PDF pages (200-250 DPI).
 * Lazily initializes and explicitly closes the native recognizer to prevent RAM retention
 * after large 300-500 page PDF imports. Orders two-column header, left, right, and footer blocks.
 */
@Singleton
open class MlKitBundledOcrFallback @Inject constructor() {

    private var activeRecognizer: TextRecognizer? = null

    @Synchronized
    private fun getOrCreateRecognizer(): TextRecognizer {
        return activeRecognizer ?: TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            .also { activeRecognizer = it }
    }

    @Synchronized
    open fun close() {
        runCatching { activeRecognizer?.close() }
        activeRecognizer = null
    }

    open suspend fun recognizeBitmap(bitmap: Bitmap): String {
        val visionText = try {
            val image = InputImage.fromBitmap(bitmap, 0)
            getOrCreateRecognizer().process(image).await()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Gracefully return empty when native ML Kit runtime is unavailable (e.g., JVM/Robolectric tests)
            return ""
        }
        val blocks = visionText.textBlocks
        if (blocks.isEmpty()) return ""

        val midX = bitmap.width / 2f
        val topThreshold = bitmap.height * 0.25f
        val bottomThreshold = bitmap.height * 0.75f
        val topHeaderBlocks = mutableListOf<Text.TextBlock>()
        val leftColumnBlocks = mutableListOf<Text.TextBlock>()
        val rightColumnBlocks = mutableListOf<Text.TextBlock>()
        val bottomFooterBlocks = mutableListOf<Text.TextBlock>()

        for (block in blocks) {
            val box = block.boundingBox ?: continue
            val spansCenter = box.left < midX * 0.85f && box.right > midX * 1.15f
            when {
                spansCenter && box.centerY() < topThreshold -> topHeaderBlocks.add(block)
                spansCenter && box.centerY() > bottomThreshold -> bottomFooterBlocks.add(block)
                spansCenter -> topHeaderBlocks.add(block)
                box.centerX() < midX -> leftColumnBlocks.add(block)
                else -> rightColumnBlocks.add(block)
            }
        }

        val orderedText = if (leftColumnBlocks.isNotEmpty() && rightColumnBlocks.isNotEmpty()) {
            val combined = buildList {
                addAll(topHeaderBlocks.sortedBy { it.boundingBox?.top ?: 0 })
                addAll(leftColumnBlocks.sortedBy { it.boundingBox?.top ?: 0 })
                addAll(rightColumnBlocks.sortedBy { it.boundingBox?.top ?: 0 })
                addAll(bottomFooterBlocks.sortedBy { it.boundingBox?.top ?: 0 })
            }
            combined.joinToString("\n") { it.text }
        } else {
            blocks.sortedBy { it.boundingBox?.top ?: 0 }.joinToString("\n") { it.text }
        }

        return TurkishPostOcrCleaner.clean(orderedText)
    }
}
