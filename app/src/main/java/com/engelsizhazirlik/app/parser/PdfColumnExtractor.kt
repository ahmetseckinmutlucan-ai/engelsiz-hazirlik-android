package com.engelsizhazirlik.app.parser

import android.graphics.Bitmap
import com.tom_roush.pdfbox.contentstream.PDFGraphicsStreamEngine
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.rendering.ImageType
import com.tom_roush.pdfbox.rendering.PDFRenderer
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.sqrt

data class PdfGlyphBox(
    val text: String,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val fontSize: Float
)

data class HorizontalStroke(
    val xStart: Float,
    val xEnd: Float,
    val y: Float
)

data class FigureBounds(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float
)

/**
 * Extracts text from single-column, two-column, and scanned PDF books using pdfbox-android:
 * - Coordinate-based left-then-right two-column reconstruction
 * - Header/footer/page-number removal (in-place to minimize peak RAM)
 * - Vector underline stroke detection -> [[U]]word[[/U]]
 * - Sub-page embedded figure detection & cropping (skips full-page scan backgrounds)
 * - Dynamic OOM-safe DPI rendering + single bitmap reuse for OCR and figure cropping
 * - Guaranteed recycling of every Bitmap and closing of PDDocument + native ML Kit recognizer
 */
@Singleton
class PdfColumnExtractor @Inject constructor(
    private val ocrFallback: MlKitBundledOcrFallback
) {
    suspend fun extractPages(
        file: File,
        figuresDir: File,
        onPageProgress: suspend (currentPage: Int, totalPages: Int) -> Unit = { _, _ -> }
    ): List<ExtractedDocumentPage> {
        if (!file.exists() || file.length() == 0L) {
            throw EmptyDocumentException()
        }

        figuresDir.mkdirs()
        val rawPages = mutableListOf<List<String>>()
        val figurePathsPerPage = mutableListOf<List<String>>()
        val ocrFlags = mutableListOf<Boolean>()

        val document = try {
            PDDocument.load(file)
        } catch (e: InvalidPasswordException) {
            throw EncryptedPdfException()
        } catch (e: Exception) {
            throw CorruptDocumentException(cause = e)
        }

        try {
            document.use { doc ->
                val totalPages = doc.numberOfPages
                if (totalPages <= 0) {
                    throw EmptyDocumentException()
                }
                val renderer = PDFRenderer(doc)

                for (pageIndex in 0 until totalPages) {
                    onPageProgress(pageIndex + 1, totalPages)
                    val page = doc.getPage(pageIndex)
                    val mediaBox = page.mediaBox
                    val pageWidth = mediaBox.width
                    val pageHeight = mediaBox.height

                    // 1. Capture glyph coordinates
                    val glyphs = mutableListOf<PdfGlyphBox>()
                    val stripper = object : PDFTextStripper() {
                        init {
                            startPage = pageIndex + 1
                            endPage = pageIndex + 1
                            sortByPosition = false
                        }

                        override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
                            textPositions?.forEach { tp ->
                                glyphs.add(
                                    PdfGlyphBox(
                                        text = tp.unicode,
                                        x = tp.xDirAdj,
                                        y = tp.yDirAdj,
                                        width = tp.widthDirAdj,
                                        height = tp.heightDir,
                                        fontSize = tp.fontSizeInPt
                                    )
                                )
                            }
                        }
                    }
                    stripper.getText(doc)

                    // 2. Capture horizontal underline strokes & sub-page figure bounds
                    val graphicsProbe = GraphicsElementProbe(page)
                    runCatching { graphicsProbe.processPage(page) }
                    val strokes = graphicsProbe.horizontalStrokes
                    val subPageFigures = graphicsProbe.figures
                        .filter { isEmbeddedSubPageFigure(it, pageWidth, pageHeight) }
                        .take(4)

                    val nonWhitespaceChars = glyphs.sumOf { it.text.count { ch -> !ch.isWhitespace() } }
                    val reconstructed = reconstructPageLines(
                        glyphs = glyphs,
                        pageWidth = pageWidth,
                        pageHeight = pageHeight,
                        horizontalLines = strokes
                    )
                    val triggerOcr = shouldTriggerSmartOcr(reconstructed, nonWhitespaceChars)
                    val croppedFigures: List<String>

                    if (triggerOcr || subPageFigures.isNotEmpty()) {
                        val safeDpi = computeSafeRenderDpi(
                            pageWidth,
                            pageHeight,
                            if (triggerOcr) OCR_RENDER_DPI else FIGURE_RENDER_DPI
                        )
                        val pageBitmap = renderPageBitmapSafely(renderer, pageIndex, safeDpi)
                        if (pageBitmap != null) {
                            try {
                                croppedFigures = if (subPageFigures.isNotEmpty()) {
                                    cropFiguresFromBitmap(pageBitmap, pageIndex, pageWidth, pageHeight, subPageFigures, figuresDir)
                                } else {
                                    emptyList()
                                }
                                if (triggerOcr) {
                                    val ocrText = ocrFallback.recognizeBitmap(pageBitmap)
                                    val ocrLines = ocrText.lines().filter { it.isNotBlank() }
                                    val (chosenLines, usedOcr) = selectSuperiorExtraction(
                                        pdfLines = reconstructed,
                                        ocrLines = ocrLines,
                                        pdfNonWhitespace = nonWhitespaceChars
                                    )
                                    rawPages.add(chosenLines)
                                    ocrFlags.add(usedOcr)
                                } else {
                                    rawPages.add(reconstructed)
                                    ocrFlags.add(false)
                                }
                            } finally {
                                if (!pageBitmap.isRecycled) {
                                    pageBitmap.recycle()
                                }
                            }
                        } else {
                            croppedFigures = emptyList()
                            rawPages.add(reconstructed)
                            ocrFlags.add(false)
                        }
                    } else {
                        croppedFigures = emptyList()
                        rawPages.add(reconstructed)
                        ocrFlags.add(false)
                    }
                    figurePathsPerPage.add(croppedFigures)
                }
            }
        } finally {
            ocrFallback.close()
        }

        // 3. Remove repeating headers/footers in-place to avoid duplicating large page lists
        stripRepeatingHeadersAndFootersInPlace(rawPages)
        val result = ArrayList<ExtractedDocumentPage>(rawPages.size)
        for (idx in rawPages.indices) {
            val lines = rawPages[idx]
            val text = TurkishPostOcrCleaner.clean(lines.joinToString("\n"))
            rawPages[idx] = emptyList() // release line list immediately
            result.add(
                ExtractedDocumentPage(
                    pageNumber = idx + 1,
                    text = text,
                    figurePaths = figurePathsPerPage.getOrElse(idx) { emptyList() },
                    usedOcr = ocrFlags.getOrElse(idx) { false }
                )
            )
        }
        if (result.all { it.text.isBlank() && it.figurePaths.isEmpty() }) {
            throw EmptyDocumentException()
        }
        return result
    }

    private fun renderPageBitmapSafely(
        renderer: PDFRenderer,
        pageIndex: Int,
        dpi: Float
    ): Bitmap? {
        return try {
            renderer.renderImageWithDPI(pageIndex, dpi, ImageType.RGB)
        } catch (_: OutOfMemoryError) {
            System.gc()
            val fallbackDpi = (dpi * 0.65f).coerceAtLeast(MIN_RENDER_DPI)
            try {
                renderer.renderImageWithDPI(pageIndex, fallbackDpi, ImageType.RGB)
            } catch (_: OutOfMemoryError) {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun cropFiguresFromBitmap(
        pageBitmap: Bitmap,
        pageIndex: Int,
        pageWidth: Float,
        pageHeight: Float,
        figures: List<FigureBounds>,
        figuresDir: File
    ): List<String> {
        val paths = mutableListOf<String>()
        val scaleX = pageBitmap.width / pageWidth.coerceAtLeast(1f)
        val scaleY = pageBitmap.height / pageHeight.coerceAtLeast(1f)
        for (bounds in figures) {
            val left = (bounds.x * scaleX).toInt().coerceIn(0, pageBitmap.width - 1)
            val top = (bounds.y * scaleY).toInt().coerceIn(0, pageBitmap.height - 1)
            val w = (bounds.width * scaleX).toInt().coerceAtLeast(1)
                .coerceAtMost(pageBitmap.width - left)
            val h = (bounds.height * scaleY).toInt().coerceAtLeast(1)
                .coerceAtMost(pageBitmap.height - top)
            if (w < 32 || h < 32) continue

            val cropped = try {
                Bitmap.createBitmap(pageBitmap, left, top, w, h)
            } catch (_: OutOfMemoryError) {
                System.gc()
                continue
            }
            try {
                val outFile = File(figuresDir, "pdf_p${pageIndex + 1}_${UUID.randomUUID()}.png")
                FileOutputStream(outFile).use { out ->
                    cropped.compress(Bitmap.CompressFormat.PNG, 92, out)
                }
                paths.add(outFile.absolutePath)
            } finally {
                if (!cropped.isRecycled) {
                    cropped.recycle()
                }
            }
        }
        return paths
    }

    companion object {
        private const val OCR_RENDER_DPI = 220f
        private const val FIGURE_RENDER_DPI = 220f
        private const val MIN_RENDER_DPI = 36f
        const val MAX_BITMAP_PIXELS = 4_800_000L

        private val standalonePageNumberRegex = Regex(
            """(?i)^\s*(?:sayfa\s*)?(?:-\s*)?\d{1,4}(?:\s*/\s*\d{1,4})?(?:\s*-)?\s*$"""
        )

        internal fun computeSafeRenderDpi(
            pageWidthPt: Float,
            pageHeightPt: Float,
            targetDpi: Float = OCR_RENDER_DPI
        ): Float {
            val safeW = pageWidthPt.coerceAtLeast(72f)
            val safeH = pageHeightPt.coerceAtLeast(72f)
            val projectedPx = (safeW / 72.0) * targetDpi * (safeH / 72.0) * targetDpi
            if (projectedPx <= MAX_BITMAP_PIXELS) return targetDpi
            val scale = sqrt(MAX_BITMAP_PIXELS.toDouble() / projectedPx)
            return (targetDpi * scale.toFloat()).coerceIn(MIN_RENDER_DPI, targetDpi)
        }

        internal fun isEmbeddedSubPageFigure(
            bounds: FigureBounds,
            pageWidth: Float,
            pageHeight: Float
        ): Boolean {
            if (bounds.width < 48f || bounds.height < 48f) return false
            val coversWholePage = bounds.width >= pageWidth * 0.88f && bounds.height >= pageHeight * 0.88f
            return !coversWholePage
        }

        private val meaningfulLetterRegex = Regex("""[a-zA-ZçğıöşüÇĞİÖŞÜ]""")
        private val smartQuestionMarkerRegex = Regex("""(?im)^\s*(?:soru\s*\d{1,3}|\d{1,3}\s*[\.\)\-–])""")
        private val smartOptionMarkerRegex = Regex("""(?im)(?:^|\s)[A-E]\s*[\)\.\-]\s*\S""")

        internal fun computeMeaningfulTurkishRatio(lines: List<String>): Float {
            var totalNonWhitespace = 0
            var validLetters = 0
            for (line in lines) {
                for (ch in line) {
                    if (ch.isWhitespace()) continue
                    totalNonWhitespace++
                    val isReplacementOrPua = ch == '\uFFFD' || ch in '\uE000'..'\uF8FF' || ch.code < 0x20
                    if (!isReplacementOrPua && (meaningfulLetterRegex.matches(ch.toString()) || ch.isDigit())) {
                        validLetters++
                    }
                }
            }
            if (totalNonWhitespace == 0) return 0f
            return validLetters.toFloat() / totalNonWhitespace.toFloat()
        }

        internal fun countQuestionAndOptionMarkers(lines: List<String>): Int {
            var count = 0
            for (line in lines) {
                if (smartQuestionMarkerRegex.containsMatchIn(line)) count++
                count += smartOptionMarkerRegex.findAll(line).count()
            }
            return count
        }

        internal fun shouldTriggerSmartOcr(
            reconstructedLines: List<String>,
            nonWhitespaceChars: Int
        ): Boolean {
            if (nonWhitespaceChars < 80) return true
            if (computeMeaningfulTurkishRatio(reconstructedLines) < 0.35f) return true
            if (countQuestionAndOptionMarkers(reconstructedLines) == 0) return true
            return false
        }

        internal fun selectSuperiorExtraction(
            pdfLines: List<String>,
            ocrLines: List<String>,
            pdfNonWhitespace: Int
        ): Pair<List<String>, Boolean> {
            if (ocrLines.isEmpty()) return pdfLines to false
            if (pdfNonWhitespace < 80) return ocrLines to true
            if (computeMeaningfulTurkishRatio(pdfLines) < 0.35f) return ocrLines to true
            val pdfMarkers = countQuestionAndOptionMarkers(pdfLines)
            val ocrMarkers = countQuestionAndOptionMarkers(ocrLines)
            return if (ocrMarkers > pdfMarkers) {
                ocrLines to true
            } else {
                pdfLines to false
            }
        }

        /**
         * Pure coordinate-based single/two-column line reconstruction.
         * Strips top/bottom margin page numbers and wraps underlined words in [[U]]...[[/U]].
         */
        fun reconstructPageLines(
            glyphs: List<PdfGlyphBox>,
            pageWidth: Float,
            pageHeight: Float,
            horizontalLines: List<HorizontalStroke> = emptyList()
        ): List<String> {
            if (glyphs.isEmpty()) return emptyList()

            val midX = pageWidth / 2f
            val gutterMin = pageWidth * 0.42f
            val gutterMax = pageWidth * 0.58f

            // Detect whether glyphs cleanly populate both left and right columns
            val nonBlank = glyphs.filter { it.text.isNotBlank() }
            val leftGlyphs = nonBlank.filter { it.x + it.width * 0.5f < gutterMin }
            val rightGlyphs = nonBlank.filter { it.x + it.width * 0.5f > gutterMax }
            val isTwoColumn = leftGlyphs.size >= 10 && rightGlyphs.size >= 10

            val lines = if (!isTwoColumn) {
                groupIntoLines(glyphs, horizontalLines)
            } else {
                // Separate wide spanning header/footer rows from column-bound rows
                val rowBuckets = glyphs.groupBy { (it.y / 5f).toInt() }
                val topSpan = mutableListOf<PdfGlyphBox>()
                val left = mutableListOf<PdfGlyphBox>()
                val right = mutableListOf<PdfGlyphBox>()
                val bottomSpan = mutableListOf<PdfGlyphBox>()

                for ((_, rowGlyphs) in rowBuckets) {
                    val minX = rowGlyphs.minOf { it.x }
                    val maxX = rowGlyphs.maxOf { it.x + it.width }
                    val avgY = rowGlyphs.map { it.y }.average().toFloat()
                    val spansGutter = minX < midX && maxX > midX &&
                        !hasWideInternalGap(rowGlyphs, gutterMin, gutterMax)

                    if (spansGutter) {
                        if (avgY < pageHeight * 0.2f) topSpan.addAll(rowGlyphs)
                        else bottomSpan.addAll(rowGlyphs)
                    } else {
                        rowGlyphs.forEach { g ->
                            if (g.x < midX) left.add(g) else right.add(g)
                        }
                    }
                }

                buildList {
                    addAll(groupIntoLines(topSpan, horizontalLines))
                    addAll(groupIntoLines(left, horizontalLines))
                    addAll(groupIntoLines(right, horizontalLines))
                    addAll(groupIntoLines(bottomSpan, horizontalLines))
                }
            }

            return lines.filterNot { line ->
                standalonePageNumberRegex.matches(line)
            }
        }

        private fun hasWideInternalGap(
            rowGlyphs: List<PdfGlyphBox>,
            gutterMin: Float,
            gutterMax: Float
        ): Boolean {
            val sorted = rowGlyphs.sortedBy { it.x }
            for (i in 0 until sorted.lastIndex) {
                val end = sorted[i].x + sorted[i].width
                val nextStart = sorted[i + 1].x
                val gap = nextStart - end
                if (gap >= 18f && end <= gutterMax && nextStart >= gutterMin) {
                    return true
                }
            }
            return false
        }

        private fun groupIntoLines(
            glyphs: List<PdfGlyphBox>,
            horizontalLines: List<HorizontalStroke>
        ): List<String> {
            if (glyphs.isEmpty()) return emptyList()
            val sortedByY = glyphs.sortedBy { it.y }
            val rows = mutableListOf<MutableList<PdfGlyphBox>>()

            for (g in sortedByY) {
                val lastRow = rows.lastOrNull()
                if (lastRow == null) {
                    rows.add(mutableListOf(g))
                } else {
                    val baselineY = lastRow.map { it.y }.average().toFloat()
                    val tol = (lastRow.maxOf { it.fontSize }.coerceAtLeast(8f)) * 0.55f
                    if (abs(g.y - baselineY) <= tol) {
                        lastRow.add(g)
                    } else {
                        rows.add(mutableListOf(g))
                    }
                }
            }

            return rows.mapNotNull { row ->
                val ordered = row.sortedBy { it.x }
                val lineBuilder = StringBuilder()
                var prevEnd: Float? = null
                var underlineOpen = false

                for (glyph in ordered) {
                    val isUnderlined = glyph.text.isNotBlank() && horizontalLines.any { stroke ->
                        val dy = stroke.y - glyph.y
                        dy in -1.5f..6.5f &&
                            stroke.xStart <= glyph.x + glyph.width &&
                            stroke.xEnd >= glyph.x
                    }

                    if (prevEnd != null) {
                        val gap = glyph.x - prevEnd
                        val spaceThreshold = (glyph.fontSize.coerceAtLeast(8f)) * 0.22f
                        if (gap > spaceThreshold && !lineBuilder.endsWith(" ")) {
                            if (underlineOpen && !isUnderlined) {
                                lineBuilder.append(TurkishExamTextNormalizer.UNDERLINE_END)
                                underlineOpen = false
                            }
                            lineBuilder.append(' ')
                        }
                    }

                    if (isUnderlined && !underlineOpen) {
                        lineBuilder.append(TurkishExamTextNormalizer.UNDERLINE_START)
                        underlineOpen = true
                    } else if (!isUnderlined && underlineOpen && glyph.text.isNotBlank()) {
                        lineBuilder.append(TurkishExamTextNormalizer.UNDERLINE_END)
                        underlineOpen = false
                    }

                    lineBuilder.append(glyph.text)
                    prevEnd = glyph.x + glyph.width
                }

                if (underlineOpen) {
                    lineBuilder.append(TurkishExamTextNormalizer.UNDERLINE_END)
                }

                lineBuilder.toString()
                    .replace("${TurkishExamTextNormalizer.UNDERLINE_END}${TurkishExamTextNormalizer.UNDERLINE_START}", "")
                    .trim()
                    .takeIf { it.isNotEmpty() }
            }
        }

        fun stripRepeatingHeadersAndFooters(pages: List<List<String>>): List<List<String>> {
            val copy = pages.toMutableList()
            stripRepeatingHeadersAndFootersInPlace(copy)
            return copy
        }

        private fun stripRepeatingHeadersAndFootersInPlace(pages: MutableList<List<String>>) {
            if (pages.size < 2) return
            val edgeCounts = mutableMapOf<String, Int>()
            for (lines in pages) {
                val candidates = (lines.take(2) + lines.takeLast(2))
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .toSet()
                candidates.forEach { edgeCounts[it] = (edgeCounts[it] ?: 0) + 1 }
            }
            val threshold = (pages.size * 0.6).coerceAtLeast(2.0).toInt()
            val repeating = edgeCounts.filterValues { it >= threshold }.keys
            if (repeating.isEmpty()) return

            for (pageIdx in pages.indices) {
                val lines = pages[pageIdx]
                pages[pageIdx] = lines.filterIndexed { index, line ->
                    val isEdge = index < 2 || index >= lines.size - 2
                    !(isEdge && line.trim() in repeating)
                }
            }
        }
    }

    private class GraphicsElementProbe(page: PDPage) : PDFGraphicsStreamEngine(page) {
        val horizontalStrokes = mutableListOf<HorizontalStroke>()
        val figures = mutableListOf<FigureBounds>()

        private val pageHeight = page.mediaBox.height
        private var currentX = 0f
        private var currentY = 0f
        private val pendingLines = mutableListOf<HorizontalStroke>()

        override fun appendRectangle(p0: android.graphics.PointF?, p1: android.graphics.PointF?, p2: android.graphics.PointF?, p3: android.graphics.PointF?) {
            if (p0 == null || p2 == null) return
            val h = abs(p2.y - p0.y)
            val w = abs(p2.x - p0.x)
            if (h <= 2.5f && w >= 8f) {
                pendingLines.add(
                    HorizontalStroke(
                        xStart = minOf(p0.x, p2.x),
                        xEnd = maxOf(p0.x, p2.x),
                        y = pageHeight - minOf(p0.y, p2.y)
                    )
                )
            }
        }

        override fun drawImage(pdImage: com.tom_roush.pdfbox.pdmodel.graphics.image.PDImage?) {
            if (pdImage is PDImageXObject) {
                val ctm = graphicsState.currentTransformationMatrix
                val w = abs(ctm.scalingFactorX)
                val h = abs(ctm.scalingFactorY)
                val x = ctm.translateX
                val yTop = pageHeight - (ctm.translateY + h)
                figures.add(FigureBounds(x, yTop, w, h))
            }
        }

        override fun clip(windingRule: android.graphics.Path.FillType?) {}
        override fun moveTo(x: Float, y: Float) { currentX = x; currentY = y }
        override fun lineTo(x: Float, y: Float) {
            if (abs(y - currentY) <= 1.8f && abs(x - currentX) >= 8f) {
                pendingLines.add(
                    HorizontalStroke(
                        xStart = minOf(currentX, x),
                        xEnd = maxOf(currentX, x),
                        y = pageHeight - y
                    )
                )
            }
            currentX = x
            currentY = y
        }
        override fun curveTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {
            currentX = x3; currentY = y3
        }
        override fun getCurrentPoint(): android.graphics.PointF = android.graphics.PointF(currentX, currentY)
        override fun closePath() {}
        override fun endPath() { pendingLines.clear() }
        override fun strokePath() { horizontalStrokes.addAll(pendingLines); pendingLines.clear() }
        override fun fillPath(windingRule: android.graphics.Path.FillType?) { horizontalStrokes.addAll(pendingLines); pendingLines.clear() }
        override fun fillAndStrokePath(windingRule: android.graphics.Path.FillType?) { horizontalStrokes.addAll(pendingLines); pendingLines.clear() }
        override fun shadingFill(shadingName: COSName?) {}
    }
}
