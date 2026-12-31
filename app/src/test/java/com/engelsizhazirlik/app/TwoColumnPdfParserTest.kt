package com.engelsizhazirlik.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.engelsizhazirlik.app.parser.HorizontalStroke
import com.engelsizhazirlik.app.parser.MlKitBundledOcrFallback
import com.engelsizhazirlik.app.parser.PdfColumnExtractor
import com.engelsizhazirlik.app.parser.PdfGlyphBox
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TwoColumnPdfParserTest {

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        PDFBoxResourceLoader.init(context)
    }

    @Test
    fun reconstructsLeftColumnBeforeRightColumnAndDetectsUnderlineAndStripsHeaders() {
        val leftGlyphs = buildWordGlyphs("1. Sol ust soru metni", startX = 40f, y = 120f) +
            buildWordGlyphs("A) Secenek bir sol", startX = 40f, y = 140f) +
            buildWordGlyphs("2. Sol alt soru ozgun", startX = 40f, y = 300f)
        val rightGlyphs = buildWordGlyphs("3. Sag ust soru metni", startX = 330f, y = 120f) +
            buildWordGlyphs("A) Secenek bir sag", startX = 330f, y = 140f) +
            buildWordGlyphs("4. Sag alt soru metni", startX = 330f, y = 300f)
        val pageNumGlyphs = buildWordGlyphs("12", startX = 290f, y = 760f)

        // Underline "ozgun" in left column at y = 300
        val ozgunGlyphs = leftGlyphs.filter { it.y == 300f && it.x >= 115f }
        val underlineStroke = HorizontalStroke(
            xStart = ozgunGlyphs.minOf { it.x },
            xEnd = ozgunGlyphs.maxOf { it.x + it.width },
            y = 302.5f
        )

        val lines = PdfColumnExtractor.reconstructPageLines(
            glyphs = rightGlyphs + leftGlyphs + pageNumGlyphs,
            pageWidth = 595f,
            pageHeight = 842f,
            horizontalLines = listOf(underlineStroke)
        )

        val joined = lines.joinToString("\n")
        val q1 = joined.indexOf("1. Sol ust")
        val q2 = joined.indexOf("2. Sol alt")
        val q3 = joined.indexOf("3. Sag ust")
        val q4 = joined.indexOf("4. Sag alt")

        assertTrue("Expected Q1 before Q2: $joined", q1 in 0 until q2)
        assertTrue("Expected Q2 before Q3 (left col before right col): $joined", q2 in 0 until q3)
        assertTrue("Expected Q3 before Q4: $joined", q3 in 0 until q4)
        assertTrue("Expected standalone page number stripped: $lines", lines.none { it.trim() == "12" })
        assertTrue("Expected underline marker around ozgun: $joined", joined.contains("[[U]]"))
    }

    @Test
    fun extractsRealTwoColumnPdfEndToEndAndStripsRepeatingHeaders() {
        runBlocking {
            val tempPdf = File.createTempFile("two_col_test_", ".pdf", context.cacheDir)
            val figuresDir = File(context.cacheDir, "test_figs").apply { mkdirs() }

            PDDocument().use { doc ->
                repeat(2) { pageIdx ->
                    val page = PDPage(PDRectangle.A4)
                    doc.addPage(page)
                    PDPageContentStream(doc, page).use { cs ->
                        cs.setFont(PDType1Font.HELVETICA, 11f)
                        // Repeating header
                        drawText(cs, "ENGELSIZ DENEME KITAPCIGI", 180f, 805f)
                        // Left column
                        drawText(cs, "${pageIdx * 4 + 1}. Left top question text here alpha beta", 40f, 700f)
                        drawText(cs, "A) Choice one left side", 40f, 680f)
                        drawText(cs, "${pageIdx * 4 + 2}. Left bottom question text here gamma", 40f, 500f)
                        // Right column
                        drawText(cs, "${pageIdx * 4 + 3}. Right top question text here delta", 320f, 700f)
                        drawText(cs, "A) Choice one right side", 320f, 680f)
                        drawText(cs, "${pageIdx * 4 + 4}. Right bottom question text here omega", 320f, 500f)
                        // Repeating footer
                        drawText(cs, "Ucretsiz Sinav Kitabi", 220f, 35f)
                    }
                }
                doc.save(tempPdf)
            }

            val extractor = PdfColumnExtractor(MlKitBundledOcrFallback())
            val pages = extractor.extractPages(tempPdf, figuresDir)
            assertTrue("Expected 2 extracted pages", pages.size == 2)

            val p1 = pages[0].text
            val q1 = p1.indexOf("1. Left top")
            val q2 = p1.indexOf("2. Left bottom")
            val q3 = p1.indexOf("3. Right top")
            val q4 = p1.indexOf("4. Right bottom")

            assertTrue("Expected Q1 -> Q2 -> Q3 -> Q4 in PDF page 1: $p1", q1 >= 0 && q1 < q2 && q2 < q3 && q3 < q4)
            assertTrue("Expected repeating header stripped: $p1", !p1.contains("ENGELSIZ DENEME KITAPCIGI"))
            assertTrue("Expected repeating footer stripped: $p1", !p1.contains("Ucretsiz Sinav Kitabi"))

            tempPdf.delete()
            figuresDir.deleteRecursively()
        }
    }

    private fun drawText(cs: PDPageContentStream, text: String, x: Float, y: Float) {
        cs.beginText()
        cs.newLineAtOffset(x, y)
        cs.showText(text)
        cs.endText()
    }

    private fun buildWordGlyphs(text: String, startX: Float, y: Float): List<PdfGlyphBox> {
        var cursorX = startX
        return text.map { ch ->
            val width = if (ch == ' ') 4f else 5.5f
            PdfGlyphBox(
                text = ch.toString(),
                x = cursorX,
                y = y,
                width = width,
                height = 10f,
                fontSize = 10f
            ).also { cursorX += width }
        }
    }
}
