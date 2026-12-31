package com.engelsizhazirlik.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.engelsizhazirlik.app.data.local.EngelsizDatabase
import com.engelsizhazirlik.app.domain.model.MathSpeechStyle
import com.engelsizhazirlik.app.domain.model.QuestionOption
import com.engelsizhazirlik.app.parser.BookStructureParser
import com.engelsizhazirlik.app.parser.DocxExtractor
import com.engelsizhazirlik.app.parser.EpubExtractor
import com.engelsizhazirlik.app.parser.ExtractedDocumentPage
import com.engelsizhazirlik.app.parser.MlKitBundledOcrFallback
import com.engelsizhazirlik.app.parser.PdfColumnExtractor
import com.engelsizhazirlik.app.parser.TxtExtractor
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EndToEndFileImportIntegrationTest {

    private lateinit var context: Context
    private lateinit var database: EngelsizDatabase
    private lateinit var tempDir: File
    private val json = Json { ignoreUnknownKeys = true }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PDFBoxResourceLoader.init(context)
        database = Room.inMemoryDatabaseBuilder(context, EngelsizDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        tempDir = File(context.cacheDir, "e2e_import_tests_${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        database.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun twoColumnTurkishPdf_withMathRomanNegativeStemFiveOptionsAndAnswerKey_persistsToRoomEndToEnd() {
        runBlocking {
            val fontFile = resolveTurkishUnicodeTtf()
            assertNotNull("Test ortamında Türkçe Unicode destekli TTF yazı tipi bulunamadı", fontFile)

            val pdfFile = File(tempDir, "turkish_two_column.pdf")
            PDDocument().use { doc ->
                val page = PDPage(PDRectangle.A4)
                doc.addPage(page)
                val font = PDType0Font.load(doc, fontFile!!)

                PDPageContentStream(doc, page).use { cs ->
                    fun drawText(x: Float, y: Float, size: Float, text: String) {
                        cs.beginText()
                        cs.setFont(font, size)
                        cs.newLineAtOffset(x, y)
                        cs.showText(text)
                        cs.endText()
                    }

                    // Spanning top headings
                    drawText(220f, 790f, 13f, "MATEMATİK")
                    drawText(240f, 768f, 12f, "TEST 1")

                    // Left column: Question 1 with x², fraction, and 5 options
                    drawText(42f, 720f, 10.5f, "1. x² - 4 = 0 ve (2x + 4)/(x - 1)")
                    drawText(42f, 703f, 10.5f, "ifadesinin değeri kaçtır?")
                    drawText(42f, 682f, 10.5f, "A) 1")
                    drawText(42f, 665f, 10.5f, "B) 2")
                    drawText(42f, 648f, 10.5f, "C) 4")
                    drawText(42f, 631f, 10.5f, "D) 6")
                    drawText(42f, 614f, 10.5f, "E) 8")

                    // Right column: Question 2 with Roman numerals, negative stem, vector underline, 5 options
                    drawText(320f, 720f, 10.5f, "2. Gerçek sayılar kümesinde:")
                    drawText(320f, 703f, 10.5f, "I. Her tam sayı rasyoneldir.")
                    drawText(320f, 686f, 10.5f, "II. Sıfır pozitif bir sayıdır.")
                    drawText(320f, 669f, 10.5f, "III. En küçük asal sayı 2'dir.")
                    val stemPrefix = "ifadelerinden hangileri "
                    val underlinedWord = "söylenemez?"
                    drawText(320f, 652f, 10.5f, stemPrefix + underlinedWord)
                    val prefixWidth = font.getStringWidth(stemPrefix) / 1000f * 10.5f
                    val wordWidth = font.getStringWidth(underlinedWord) / 1000f * 10.5f
                    cs.setLineWidth(0.9f)
                    cs.moveTo(320f + prefixWidth, 650f)
                    cs.lineTo(320f + prefixWidth + wordWidth, 650f)
                    cs.stroke()

                    drawText(320f, 631f, 10.5f, "A) Yalnız I")
                    drawText(320f, 614f, 10.5f, "B) Yalnız II")
                    drawText(320f, 597f, 10.5f, "C) I ve II")
                    drawText(320f, 580f, 10.5f, "D) II ve III")
                    drawText(320f, 563f, 10.5f, "E) I, II ve III")

                    // Bottom answer key strip
                    drawText(200f, 110f, 10.5f, "CEVAP ANAHTARI: 1-C 2-B")
                }

                doc.save(pdfFile)
            }

            val extractor = PdfColumnExtractor(MlKitBundledOcrFallback())
            val pages = extractor.extractPages(pdfFile, File(tempDir, "pdf_figs"))
            val parsed = BookStructureParser.parse(
                title = "Çift Sütun Türkçe PDF",
                sourceFormat = "pdf",
                pages = pages,
                mathStyle = MathSpeechStyle.DETAILED,
                highlightNegativeStem = true
            )

            database.transactionsDao().importParsedBookAtomically(
                book = parsed.book,
                sections = parsed.sections,
                questions = parsed.questions
            )

            val storedBook = database.bookDao().getBookById(parsed.book.id)
            assertNotNull(storedBook)
            assertTrue(
                "Book hasAnswerKey should be true. Extracted pages:\n${pages.joinToString("\n---\n") { it.text }}\nQuestions=${parsed.questions.map { "${it.questionNumber}:${it.correctOptionIndex}:${it.displayText.take(30)}" }}",
                storedBook!!.hasAnswerKey
            )
            assertEquals(2, storedBook.totalQuestions)

            val storedSections = database.sectionDao().getSectionsForBookOnce(parsed.book.id)
            assertTrue("Expected at least one section with answer key", storedSections.any { it.hasAnswerKey })

            val storedQuestions = database.questionDao().getQuestionsForBookOnce(parsed.book.id)
            assertEquals("Expected 2 questions in Room", 2, storedQuestions.size)

            val q1 = storedQuestions[0]
            val q2 = storedQuestions[1]
            assertEquals(1, q1.questionNumber)
            assertEquals(2, q2.questionNumber)

            val q1Options = json.decodeFromString<List<QuestionOption>>(q1.optionsJson)
            val q2Options = json.decodeFromString<List<QuestionOption>>(q2.optionsJson)
            assertEquals(5, q1Options.size)
            assertEquals(5, q2Options.size)

            assertTrue("Q1 spokenText should convert x² to 'x kare': ${q1.spokenText}", q1.spokenText.contains("x kare"))
            assertTrue(
                "Q1 spokenText should pronounce fraction: ${q1.spokenText}",
                q1.spokenText.contains("kesir başı") && q1.spokenText.contains("bölü")
            )
            assertEquals("Q1 answer key should be C (index 2)", 2, q1.correctOptionIndex)

            assertTrue("Q2 should be flagged as negative stem", q2.isNegativeStem)
            assertTrue("Q2 spokenText should highlight negative stem: ${q2.spokenText}", q2.spokenText.contains("Dikkat, olumsuz soru:"))
            assertTrue("Q2 spokenText should convert Roman numeral I: ${q2.spokenText}", q2.spokenText.contains("1. öncül"))
            assertTrue("Q2 spokenText should convert Roman numeral II: ${q2.spokenText}", q2.spokenText.contains("2. öncül"))
            assertTrue("Q2 spokenText should convert Roman numeral III: ${q2.spokenText}", q2.spokenText.contains("3. öncül"))
            assertTrue(
                "Q2 spokenText should preserve vector underline: ${q2.spokenText}",
                q2.spokenText.contains("altı çizili ifade başı") && q2.spokenText.contains("altı çizili ifade sonu")
            )
            assertTrue(
                "Q2 option B should convert Roman numeral II: ${q2Options[1].spokenText}",
                q2Options[1].spokenText.contains("2")
            )
            assertEquals("Q2 answer key should be B (index 1)", 1, q2.correctOptionIndex)
        }
    }

    @Test
    fun realDocxFile_withUnderlinedWordAndOmmlMath_persistsToRoomEndToEnd() {
        runBlocking {
            val docxFile = File(tempDir, "sample_turkish.docx")
            val contentTypes = """
                <?xml version="1.0" encoding="UTF-8"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                    <Default Extension="xml" ContentType="application/xml"/>
                </Types>
            """.trimIndent()
            val documentXml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                            xmlns:m="http://schemas.openxmlformats.org/officeDocument/2006/math">
                  <w:body>
                    <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>TÜRKÇE</w:t></w:r></w:p>
                    <w:p><w:r><w:t>TEST 1</w:t></w:r></w:p>
                    <w:p>
                      <w:r><w:t>1. Aşağıdaki ifadede </w:t></w:r>
                      <w:r><w:rPr><w:u w:val="single"/></w:rPr><w:t>değinilmemiştir</w:t></w:r>
                      <w:r><w:t> sözcüğü ile </w:t></w:r>
                      <m:oMath><m:sSup><m:e><m:t>x</m:t></m:e><m:sup><m:t>2</m:t></m:sup></m:sSup></m:oMath>
                      <w:r><w:t> ifadesi nasıl okunur?</w:t></w:r>
                    </w:p>
                    <w:p><w:r><w:t>A) Birinci seçenek</w:t></w:r></w:p>
                    <w:p><w:r><w:t>B) İkinci seçenek</w:t></w:r></w:p>
                    <w:p><w:r><w:t>C) Üçüncü seçenek</w:t></w:r></w:p>
                    <w:p><w:r><w:t>D) Dördüncü seçenek</w:t></w:r></w:p>
                    <w:p><w:r><w:t>E) Beşinci seçenek</w:t></w:r></w:p>
                    <w:p><w:r><w:t>CEVAP ANAHTARI: 1-D</w:t></w:r></w:p>
                  </w:body>
                </w:document>
            """.trimIndent()

            ZipOutputStream(FileOutputStream(docxFile)).use { zip ->
                zip.putNextEntry(ZipEntry("[Content_Types].xml"))
                zip.write(contentTypes.toByteArray(Charsets.UTF_8))
                zip.closeEntry()

                zip.putNextEntry(ZipEntry("word/document.xml"))
                zip.write(documentXml.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }

            val pages = DocxExtractor.extract(docxFile, File(tempDir, "docx_figs"))
            val parsed = BookStructureParser.parse(
                title = "DOCX Deneme Kitabı",
                sourceFormat = "docx",
                pages = pages
            )
            database.transactionsDao().importParsedBookAtomically(parsed.book, parsed.sections, parsed.questions)

            val savedQuestions = database.questionDao().getQuestionsForBookOnce(parsed.book.id)
            assertEquals(1, savedQuestions.size)
            val q = savedQuestions.first()
            assertTrue(
                "DOCX underline must be preserved: ${q.spokenText}",
                q.spokenText.contains("altı çizili ifade başı değinilmemiştir altı çizili ifade sonu")
            )
            assertTrue("DOCX OMML superscript should become 'x kare': ${q.spokenText}", q.spokenText.contains("x kare"))
            assertEquals(5, json.decodeFromString<List<QuestionOption>>(q.optionsJson).size)
            assertEquals(3, q.correctOptionIndex)
        }
    }

    @Test
    fun realEpubFile_withH1SupAndUnderline_persistsToRoomEndToEnd() {
        runBlocking {
            val epubFile = File(tempDir, "sample_turkish.epub")
            val containerXml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                    <rootfiles>
                        <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
                    </rootfiles>
                </container>
            """.trimIndent()
            val contentOpf = """
                <?xml version="1.0" encoding="UTF-8"?>
                <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
                    <manifest>
                        <item id="ch1" href="chapter1.xhtml" media-type="application/xhtml+xml"/>
                    </manifest>
                    <spine>
                        <itemref idref="ch1"/>
                    </spine>
                </package>
            """.trimIndent()
            val chapterXhtml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <html xmlns="http://www.w3.org/1999/xhtml">
                  <body>
                    <h1>MATEMATİK</h1>
                    <h2>TEST 1</h2>
                    <p>1. x<sup>2</sup> + 5 ifadesi için hangisi <u>kesinlikle</u> söylenemez?</p>
                    <p>A) Pozitiftir</p>
                    <p>B) Tam sayı olabilir</p>
                    <p>C) Çift olabilir</p>
                    <p>D) Tek olabilir</p>
                    <p>E) Negatiftir</p>
                    <p>CEVAP ANAHTARI: 1-E</p>
                  </body>
                </html>
            """.trimIndent()

            ZipOutputStream(FileOutputStream(epubFile)).use { zip ->
                zip.putNextEntry(ZipEntry("mimetype"))
                zip.write("application/epub+zip".toByteArray(Charsets.US_ASCII))
                zip.closeEntry()

                zip.putNextEntry(ZipEntry("META-INF/container.xml"))
                zip.write(containerXml.toByteArray(Charsets.UTF_8))
                zip.closeEntry()

                zip.putNextEntry(ZipEntry("OEBPS/content.opf"))
                zip.write(contentOpf.toByteArray(Charsets.UTF_8))
                zip.closeEntry()

                zip.putNextEntry(ZipEntry("OEBPS/chapter1.xhtml"))
                zip.write(chapterXhtml.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }

            val pages = EpubExtractor.extract(epubFile, File(tempDir, "epub_figs"))
            val parsed = BookStructureParser.parse(
                title = "EPUB Kitabı",
                sourceFormat = "epub",
                pages = pages
            )
            database.transactionsDao().importParsedBookAtomically(parsed.book, parsed.sections, parsed.questions)

            val savedSections = database.sectionDao().getSectionsForBookOnce(parsed.book.id)
            assertTrue(
                "Expected Matematik subject on EPUB section, found ${savedSections.map { it.subjectName }}",
                savedSections.any { it.subjectName.equals("Matematik", ignoreCase = true) }
            )

            val savedQuestions = database.questionDao().getQuestionsForBookOnce(parsed.book.id)
            assertEquals(1, savedQuestions.size)
            val q = savedQuestions.first()
            assertTrue("EPUB <sup> should become 'x kare': ${q.spokenText}", q.spokenText.contains("x kare"))
            assertTrue(
                "EPUB <u> should be preserved: ${q.spokenText}",
                q.spokenText.contains("altı çizili ifade başı kesinlikle altı çizili ifade sonu")
            )
            assertTrue("EPUB negative stem should be flagged", q.isNegativeStem)
            assertEquals(5, json.decodeFromString<List<QuestionOption>>(q.optionsJson).size)
            assertEquals(4, q.correctOptionIndex)
        }
    }

    @Test
    fun windows1254EncodedTurkishTxtFile_persistsToRoomWithoutMojibake() {
        runBlocking {
            val txtContent = """
                TÜRKÇE
                TEST 1
                1. Aşağıdaki sözcüklerden hangisi ğ, ü, ş, ı, ö, ç, İ, Ğ, Ü, Ş, Ö, Ç harflerinin Türkçe kullanımına uygundur?
                A) Çağdaş öğretim
                B) Güneş ışığı
                C) Şehir içi ulaşım
                D) Özgür düşünce
                E) Çeşitli sınavlar
                CEVAP ANAHTARI: 1-A
            """.trimIndent()

            val win1254 = Charset.forName("windows-1254")
            val rawBytes = txtContent.toByteArray(win1254)

            // Verify raw bytes are truly non-UTF-8 Windows-1254 bytes
            val strictUtf8 = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            var utf8Rejected = false
            try {
                strictUtf8.decode(ByteBuffer.wrap(rawBytes))
            } catch (_: Exception) {
                utf8Rejected = true
            }
            assertTrue("Sample bytes must be invalid UTF-8 to prove Windows-1254 fallback", utf8Rejected)

            val txtFile = File(tempDir, "turkish_win1254.txt")
            txtFile.writeBytes(rawBytes)

            val decoded = TxtExtractor.extract(txtFile)
            val parsed = BookStructureParser.parse(
                title = "Windows-1254 Türkçe Kitap",
                sourceFormat = "txt",
                pages = listOf(ExtractedDocumentPage(pageNumber = 1, text = decoded))
            )
            database.transactionsDao().importParsedBookAtomically(parsed.book, parsed.sections, parsed.questions)

            val savedQuestions = database.questionDao().getQuestionsForBookOnce(parsed.book.id)
            assertEquals(1, savedQuestions.size)
            val q = savedQuestions.first()
            assertTrue("Turkish letters must survive intact: ${q.displayText}", q.displayText.contains("ğ, ü, ş, ı, ö, ç, İ, Ğ, Ü, Ş, Ö, Ç"))
            assertFalse("No replacement char allowed", q.displayText.contains('\uFFFD'))
            val options = json.decodeFromString<List<QuestionOption>>(q.optionsJson)
            assertEquals(5, options.size)
            assertEquals("Çağdaş öğretim", options[0].displayText)
            assertEquals(0, q.correctOptionIndex)
        }
    }

    private fun resolveTurkishUnicodeTtf(): File? {
        val preferred = listOf(
            File("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"),
            File("/usr/share/fonts/truetype/liberation/LiberationSans-Regular.ttf")
        )
        preferred.firstOrNull { it.exists() }?.let { return it }
        return File("/usr/share/fonts").walkTopDown()
            .firstOrNull { it.isFile && it.extension.equals("ttf", ignoreCase = true) }
    }
}
