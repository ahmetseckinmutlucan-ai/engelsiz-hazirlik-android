package com.engelsizhazirlik.app.data.remote.llm

import android.graphics.Bitmap
import com.engelsizhazirlik.app.parser.PdfColumnExtractor
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.rendering.ImageType
import com.tom_roush.pdfbox.rendering.PDFRenderer
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Extracts 2-3 page PDF slices (application/pdf) for Gemini/Claude multimodal chunk parsing
 * and 220 DPI JPEG page images for OpenAI/Grok vision-capable models, with strict resource cleanup.
 */
object PdfChunkMediaExtractor {

    fun extractPdfSliceBytes(
        pdfFile: File,
        pageIndicesZeroBased: List<Int>
    ): ByteArray? {
        if (!pdfFile.exists() || pageIndicesZeroBased.isEmpty()) return null
        return runCatching {
            PDDocument.load(pdfFile).use { sourceDoc ->
                val validIndices = pageIndicesZeroBased.filter { it in 0 until sourceDoc.numberOfPages }
                if (validIndices.isEmpty()) return null
                PDDocument().use { sliceDoc ->
                    validIndices.forEach { idx ->
                        sliceDoc.importPage(sourceDoc.getPage(idx))
                    }
                    ByteArrayOutputStream().use { out ->
                        sliceDoc.save(out)
                        out.toByteArray()
                    }
                }
            }
        }.getOrNull()
    }

    fun renderPagesAsJpegBytes(
        pdfFile: File,
        pageIndicesZeroBased: List<Int>,
        targetDpi: Float = 220f,
        jpegQuality: Int = 82
    ): List<ByteArray> {
        if (!pdfFile.exists() || pageIndicesZeroBased.isEmpty()) return emptyList()
        return runCatching {
            val images = mutableListOf<ByteArray>()
            PDDocument.load(pdfFile).use { sourceDoc ->
                val renderer = PDFRenderer(sourceDoc)
                for (pageIndex in pageIndicesZeroBased) {
                    if (pageIndex !in 0 until sourceDoc.numberOfPages) continue
                    val page = sourceDoc.getPage(pageIndex)
                    val safeDpi = PdfColumnExtractor.computeSafeRenderDpi(
                        page.mediaBox.width,
                        page.mediaBox.height,
                        targetDpi
                    )
                    val bitmap = try {
                        renderer.renderImageWithDPI(pageIndex, safeDpi, ImageType.RGB)
                    } catch (_: OutOfMemoryError) {
                        System.gc()
                        null
                    } ?: continue
                    try {
                        ByteArrayOutputStream().use { out ->
                            bitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality, out)
                            images.add(out.toByteArray())
                        }
                    } finally {
                        if (!bitmap.isRecycled) {
                            bitmap.recycle()
                        }
                    }
                }
            }
            images
        }.getOrDefault(emptyList())
    }
}
