package com.engelsizhazirlik.app

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.engelsizhazirlik.app.data.preferences.UserPreferencesRepository
import com.engelsizhazirlik.app.data.remote.llm.ClaudeLlmProvider
import com.engelsizhazirlik.app.data.remote.llm.DeepSeekLlmProvider
import com.engelsizhazirlik.app.data.remote.llm.GeminiLlmProvider
import com.engelsizhazirlik.app.data.remote.llm.GrokLlmProvider
import com.engelsizhazirlik.app.data.remote.llm.LlmError
import com.engelsizhazirlik.app.data.remote.llm.LlmRouter
import com.engelsizhazirlik.app.data.remote.llm.OpenAiLlmProvider
import com.engelsizhazirlik.app.data.security.EncryptedApiKeyStore
import com.engelsizhazirlik.app.domain.model.LlmProviderType
import com.engelsizhazirlik.app.domain.model.MathSpeechStyle
import com.engelsizhazirlik.app.domain.model.QuestionOption
import com.engelsizhazirlik.app.domain.model.SectionType
import com.engelsizhazirlik.app.domain.model.TargetExam
import com.engelsizhazirlik.app.domain.usecase.NetScoreCalculator
import com.engelsizhazirlik.app.parser.BookStructureParser
import com.engelsizhazirlik.app.parser.ExtractedDocumentPage
import com.engelsizhazirlik.app.parser.MlKitBundledOcrFallback
import com.engelsizhazirlik.app.parser.PdfColumnExtractor
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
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
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RealDeviceFixesV2IntegrationTest {

    private lateinit var context: Context
    private lateinit var tempDir: File
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PDFBoxResourceLoader.init(context)
        tempDir = File(context.cacheDir, "v2_fixes_${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun ekpss60Questions_splitsGenelYetenekAndGenelKulturWithStandaloneNumbersAndInlineOptions() {
        val gyBuilder = StringBuilder("GENEL YETENEK TESTİ\n")
        for (i in 1..30) {
            if (i % 3 == 1) {
                // Standalone question number line + inline A-E options
                gyBuilder.appendLine("$i.")
                gyBuilder.appendLine("Genel yetenek paragraf ve sayısal mantık sorusu $i nedir?")
                gyBuilder.appendLine("A) Seçenek $i-A B) Seçenek $i-B C) Seçenek $i-C D) Seçenek $i-D E) Seçenek $i-E")
            } else {
                gyBuilder.appendLine("$i ) Genel yetenek sorusu numara $i nasıl çözülür?")
                gyBuilder.appendLine("A) Birinci B) İkinci C) Üçüncü D) Dördüncü E) Beşinci")
            }
        }

        val gkBuilder = StringBuilder("GENEL KÜLTÜR TESTİ\n")
        for (i in 1..30) {
            gkBuilder.appendLine("$i- Genel kültür tarih ve vatandaşlık sorusu $i hangisidir?")
            gkBuilder.appendLine("A) Adana B) Bursa C) Ceyhan D) Denizli E) Edirne")
        }

        val keyBuilder = StringBuilder("CEVAP ANAHTARI\n")
        keyBuilder.appendLine("GENEL YETENEK")
        keyBuilder.appendLine((1..30).joinToString(" ") { "$it-A" })
        keyBuilder.appendLine("GENEL KÜLTÜR")
        keyBuilder.appendLine((1..30).joinToString(" ") { "$it-C" })

        val pages = listOf(
            ExtractedDocumentPage(1, gyBuilder.toString()),
            ExtractedDocumentPage(2, gkBuilder.toString()),
            ExtractedDocumentPage(3, keyBuilder.toString())
        )

        val parsed = BookStructureParser.parse(
            title = "EKPSS 2026 Deneme 1",
            sourceFormat = "pdf",
            pages = pages
        )

        val studyNotes = parsed.sections.filter { it.type == SectionType.STUDY_NOTE.name }
        assertTrue("Expected zero STUDY_NOTE sections, found ${studyNotes.map { it.title }}", studyNotes.isEmpty())

        val questionSections = parsed.sections.filter { it.questionCount > 0 }
        assertEquals("Expected 2 subject sections (Genel Yetenek + Genel Kültür): ${questionSections.map { it.title to it.questionCount }}", 2, questionSections.size)
        assertEquals("Genel Yetenek", questionSections[0].title)
        assertEquals(30, questionSections[0].questionCount)
        assertEquals("Genel Kültür", questionSections[1].title)
        assertEquals(30, questionSections[1].questionCount)
        assertEquals(60, parsed.questions.size)

        val gyQuestions = parsed.questions.filter { it.sectionId == questionSections[0].id }
        val gkQuestions = parsed.questions.filter { it.sectionId == questionSections[1].id }
        assertTrue("All 30 Genel Yetenek answers must match A (0)", gyQuestions.all { it.correctOptionIndex == 0 })
        assertTrue("All 30 Genel Kültür answers must match C (2)", gkQuestions.all { it.correctOptionIndex == 2 })

        // Verify all inline options parsed properly
        val firstOpts = json.decodeFromString<List<QuestionOption>>(gyQuestions.first().optionsJson)
        assertEquals(5, firstOpts.size)
    }

    @Test
    fun tytAndLgsMultiSubjectExams_createDistinctSubjectFoldersAndNeverDumpIntoSingleTurkishFolder() {
        val tytText = """
            TYT DENEME 1
            TÜRKÇE TESTİ
            1. Paragrafın ana düşüncesi aşağıdakilerden hangisidir?
            A) Bir B) İki C) Üç D) Dört E) Beş
            2. Yazım yanlışı hangi seçenekte vardır?
            A) Bir B) İki C) Üç D) Dört E) Beş
            SOSYAL BİLİMLER TESTİ
            1. İlk Türk devletlerinde yönetim anlayışı nasıldır?
            A) Bir B) İki C) Üç D) Dört E) Beş
            TEMEL MATEMATİK TESTİ
            1. x² - 9 = 0 denkleminin pozitif kökü kaçtır?
            A) 1 B) 2 C) 3 D) 4 E) 5
            FEN BİLİMLERİ TESTİ
            1. Hücrede enerji üretimi hangi organelde yapılır?
            A) Ribozom B) Mitokondri C) Lizozom D) Golgi E) Koful
        """.trimIndent()

        val tytParsed = BookStructureParser.parse("TYT Deneme", "pdf", listOf(ExtractedDocumentPage(1, tytText)))
        val tytTitles = tytParsed.sections.filter { it.questionCount > 0 }.map { it.title }
        assertEquals(listOf("Türkçe", "Sosyal Bilimler", "Temel Matematik", "Fen Bilimleri"), tytTitles)

        val lgsText = """
            LGS DENEME 1
            TÜRKÇE
            1. Aşağıdaki cümlelerden hangisi özneldir?
            A) Bir B) İki C) Üç D) Dört
            T.C. İNKILAP TARİHİ VE ATATÜRKÇÜLÜK
            1. Millî Mücadele hangi kongre ile başlamıştır?
            A) Erzurum B) Sivas C) Amasya D) Alaşehir
            DİN KÜLTÜRÜ VE AHLAK BİLGİSİ
            1. Zekât hangi oranla verilir?
            A) 1/40 B) 1/20 C) 1/10 D) 1/5
            YABANCI DİL
            1. Choose the best option to complete the dialogue.
            A) Sure B) Never C) Later D) No
            MATEMATİK
            1. 2³ + 4 sonucu kaçtır?
            A) 10 B) 12 C) 14 D) 16
            FEN BİLİMLERİ
            1. DNA'nın yapı birimi aşağıdakilerden hangisidir?
            A) Nükleotit B) Gen C) Kromozom D) Protein
        """.trimIndent()

        val lgsParsed = BookStructureParser.parse("LGS Deneme", "pdf", listOf(ExtractedDocumentPage(1, lgsText)))
        val lgsTitles = lgsParsed.sections.filter { it.questionCount > 0 }.map { it.title }
        assertEquals(
            listOf(
                "Türkçe",
                "T.C. İnkılap Tarihi ve Atatürkçülük",
                "Din Kültürü ve Ahlak Bilgisi",
                "Yabancı Dil",
                "Matematik",
                "Fen Bilimleri"
            ),
            lgsTitles
        )

        // Also confirm YDS zero-penalty net calculation
        val ydsNet = NetScoreCalculator.calculate(correctCount = 60, wrongCount = 20, blankCount = 0, targetExam = TargetExam.YDS)
        assertEquals(60.0, ydsNet.netScore, 0.001)
    }

    @Test
    fun questionBankAndHybridBook_preservesUnitTopicProseAndTestTypesAndRescuesHeaderlessQuestions() {
        val hybridText = """
            1. ÜNİTE: SAYILAR
            KONU: Üslü İfadeler
            Bir gerçek sayının kendisi ile tekrarlı çarpımı üslü ifade olarak tanımlanır ve matematiksel işlemlerde temel yapı taşıdır.
            KAZANIM TESTİ 1
            1. 2³ değeri kaçtır?
            A) 4 B) 6 C) 8 D) 10 E) 12
            TARAMA TESTİ 1
            1. 3² + 1 değeri kaçtır?
            A) 9 B) 10 C) 11 D) 12 E) 13
            ÜNİTE DEĞERLENDİRME TESTİ
            1. 5² değeri kaçtır?
            A) 15 B) 20 C) 25 D) 30 E) 35
        """.trimIndent()

        val parsed = BookStructureParser.parse("Matematik Soru Bankası", "pdf", listOf(ExtractedDocumentPage(1, hybridText)))
        assertTrue(parsed.sections.any { it.type == SectionType.UNIT.name && it.title.contains("ÜNİTE") })
        assertTrue(parsed.sections.any { it.type == SectionType.TOPIC.name && it.title.contains("Üslü") })
        assertTrue(parsed.sections.any { it.type == SectionType.STUDY_NOTE.name })
        val testTitles = parsed.sections.filter { it.type == SectionType.TEST.name }.map { it.title }
        assertTrue("Expected Kazanım/Tarama/Değerlendirme tests: $testTitles", testTitles.size == 3)

        // Hard guard: raw block containing >= 2 numbered questions & options MUST NOT become STUDY_NOTE
        val headerlessText = """
            Soru 1: Türkiye'nin başkenti neresidir?
            A) İstanbul B) Ankara C) İzmir D) Bursa E) Adana
            2) En büyük gezegen hangisidir?
            A) Mars B) Venüs C) Jüpiter D) Merkür E) Dünya
            3- Aşağıdakilerden hangisi asal sayıdır?
            A) 4 B) 6 C) 7 D) 9 E) 15
        """.trimIndent()
        assertTrue(BookStructureParser.looksLikeQuestionBlock(headerlessText))
        val headerlessParsed = BookStructureParser.parse("Başlıksız PDF", "pdf", listOf(ExtractedDocumentPage(1, headerlessText)))
        assertTrue(headerlessParsed.sections.none { it.type == SectionType.STUDY_NOTE.name })
        assertEquals(3, headerlessParsed.questions.size)
        assertEquals("Test 1", headerlessParsed.sections.first().title)
    }

    @Test
    fun smartOcrTrigger_firesOnShortPagesGarbledCidFontsAndMissingQuestionMarkers() = runBlocking {
        // Direct heuristic checks
        assertTrue(PdfColumnExtractor.shouldTriggerSmartOcr(listOf("Kısa"), nonWhitespaceChars = 4))
        val garbled = listOf("\uE001\uE002\uFFFD\uE003\uE004\uFFFD\uE005\uE006\uFFFD###\$\$\$@@@!!!\uE007\uE008\uFFFD".repeat(5))
        assertTrue("Garbled CID ratio < 0.35", PdfColumnExtractor.computeMeaningfulTurkishRatio(garbled) < 0.35f)
        assertTrue(PdfColumnExtractor.shouldTriggerSmartOcr(garbled, nonWhitespaceChars = garbled.first().length))
        val proseWithoutMarkers = listOf("Bu uzun metin sayfasında soru veya şık işareti bulunmamaktadır ancak yüz karakterden uzundur ve Türkçe harfler içerir.")
        assertEquals(0, PdfColumnExtractor.countQuestionAndOptionMarkers(proseWithoutMarkers))
        assertTrue(PdfColumnExtractor.shouldTriggerSmartOcr(proseWithoutMarkers, nonWhitespaceChars = 110))

        // End-to-end PdfColumnExtractor verification using a fake OCR subclass on a PDF with short text
        val pdfFile = File(tempDir, "short_scan.pdf")
        PDDocument().use { doc ->
            val page = PDPage(PDRectangle.A4)
            doc.addPage(page)
            val fontFile = File("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf")
            val font = PDType0Font.load(doc, fontFile)
            PDPageContentStream(doc, page).use { cs ->
                cs.beginText()
                cs.setFont(font, 12f)
                cs.newLineAtOffset(50f, 750f)
                cs.showText("Sayfa 1")
                cs.endText()
            }
            doc.save(pdfFile)
        }

        val ocrCalls = AtomicInteger(0)
        val fakeOcr = object : MlKitBundledOcrFallback() {
            override suspend fun recognizeBitmap(bitmap: Bitmap): String {
                ocrCalls.incrementAndGet()
                return """
                    GENEL YETENEK
                    1. OCR ile kurtarılan soru metni?
                    A) Bir B) İki C) Üç D) Dört E) Beş
                """.trimIndent()
            }
            override fun close() {}
        }
        val extractor = PdfColumnExtractor(fakeOcr)
        val pages = extractor.extractPages(pdfFile, File(tempDir, "figs"))
        assertEquals("Smart OCR should have been triggered on < 80 char page", 1, ocrCalls.get())
        assertTrue("OCR text should be chosen over < 80 char stub", pages.first().usedOcr)
        assertTrue(pages.first().text.contains("OCR ile kurtarılan"))
    }

    @Test
    fun allFiveLlmProviders_supportLiveModels404Fallback400SanitizationChunkedMultimodalAndLoudErrors() = runBlocking {
        // 1. Gemini: default gemini-3.8-flash, NO temperature/topP/topK, live /models 404 fallback, multimodal PDF slice
        val geminiBodies = mutableListOf<String>()
        val geminiUrls = mutableListOf<String>()
        val geminiClient = mockClient { req ->
            val url = req.url.toString()
            geminiUrls.add(url)
            val reqBody = requestBodyString(req)
            if (reqBody.isNotEmpty()) geminiBodies.add(reqBody)
            when {
                req.method == "GET" && url.contains("/v1beta/models") -> jsonResponse(
                    200,
                    """{"models":[{"name":"models/gemini-3.8-flash","displayName":"Gemini 3.8 Flash","supportedGenerationMethods":["generateContent"]},{"name":"models/gemini-helium","displayName":"Gemini Helium","supportedGenerationMethods":["generateContent"]}]}"""
                )
                url.contains("retired-gemini-model") -> jsonResponse(
                    404,
                    """{"error":{"message":"Model not found"}}"""
                )
                else -> jsonResponse(
                    200,
                    """{"candidates":[{"content":{"parts":[{"text":"{\"sections\":[{\"title\":\"Genel Yetenek\",\"type\":\"EXAM\",\"subjectName\":\"Genel Yetenek\",\"questions\":[{\"number\":1,\"questionText\":\"Gemini PDF soru 1?\",\"options\":{\"A\":\"1\",\"B\":\"2\",\"C\":\"3\",\"D\":\"4\",\"E\":\"5\"}}]}]}"}]}}]}"""
                )
            }
        }
        val gemini = GeminiLlmProvider(geminiClient, json)
        var resolvedGemini = ""
        val geminiRes = gemini.parseDocumentChunk(
            apiKey = "gem-key",
            preferredModel = "retired-gemini-model",
            chunkPrompt = "Sayfa 1-2",
            attachments = listOf(com.engelsizhazirlik.app.data.remote.llm.LlmMediaAttachment("application/pdf", "%PDF-1.4".toByteArray())),
            onModelResolved = { resolvedGemini = it }
        )
        assertTrue("Gemini 404 fallback must succeed: $geminiRes", geminiRes.isSuccess)
        assertEquals("gemini-3.8-flash", resolvedGemini)
        assertTrue("Gemini payload must include application/pdf inlineData", geminiBodies.last().contains("application/pdf"))
        assertFalse("Gemini must NEVER send temperature", geminiBodies.last().contains("\"temperature\""))
        assertFalse("Gemini must NEVER send topP/top_p", geminiBodies.last().contains("topP") || geminiBodies.last().contains("top_p"))
        assertFalse("Gemini must NEVER send topK/top_k", geminiBodies.last().contains("topK") || geminiBodies.last().contains("top_k"))

        // 2. OpenAI: HTTP 400 temperature & max_tokens auto-sanitization -> max_completion_tokens + JPEG image_url
        val openAiBodies = mutableListOf<String>()
        val openAiClient = mockClient { req ->
            val url = req.url.toString()
            val body = requestBodyString(req)
            if (body.isNotEmpty()) openAiBodies.add(body)
            when {
                req.method == "GET" && url.contains("/v1/models") -> jsonResponse(
                    200,
                    """{"data":[{"id":"gpt-4.1-mini"},{"id":"whisper-1"}]}"""
                )
                body.contains("\"temperature\"") -> jsonResponse(
                    400,
                    """{"error":{"message":"Unsupported parameter: 'temperature' is not supported with this model."}}"""
                )
                body.contains("\"max_tokens\"") -> jsonResponse(
                    400,
                    """{"error":{"message":"Unsupported parameter: 'max_tokens' is not supported. Use 'max_completion_tokens' instead."}}"""
                )
                else -> jsonResponse(
                    200,
                    """{"choices":[{"message":{"content":"{\"questions\":[{\"number\":1,\"questionText\":\"OpenAI soru\",\"options\":{\"A\":\"1\",\"B\":\"2\",\"C\":\"3\",\"D\":\"4\"}}]}"}}]}"""
                )
            }
        }
        val openAi = OpenAiLlmProvider(openAiClient, json)
        val openAiModels = openAi.listAvailableModels("oai-key").getOrThrow()
        assertTrue(openAiModels.any { it.id == "gpt-4.1-mini" && it.supportsVision })
        assertTrue("whisper must be filtered out", openAiModels.none { it.id == "whisper-1" })
        val openAiRes = openAi.parseDocumentChunk(
            apiKey = "oai-key",
            preferredModel = "gpt-4.1-mini",
            chunkPrompt = "Sayfa 1-2",
            attachments = listOf(com.engelsizhazirlik.app.data.remote.llm.LlmMediaAttachment("image/jpeg", byteArrayOf(1, 2, 3)))
        )
        assertTrue("OpenAI 400 parameter adaptation must succeed", openAiRes.isSuccess)
        assertFalse(openAiBodies.last().contains("\"temperature\""))
        assertTrue(openAiBodies.last().contains("\"max_completion_tokens\""))
        assertTrue(openAiBodies.last().contains("data:image/jpeg;base64,"))

        // 3. Claude: document application/pdf + live /v1/models
        var claudeBody = ""
        val claudeClient = mockClient { req ->
            if (req.method == "GET") {
                jsonResponse(200, """{"data":[{"id":"claude-sonnet-4-20250514","display_name":"Claude Sonnet 4"}]}""")
            } else {
                claudeBody = requestBodyString(req)
                jsonResponse(200, """{"content":[{"type":"text","text":"{\"questions\":[{\"number\":1,\"questionText\":\"Claude PDF\",\"options\":{\"A\":\"1\",\"B\":\"2\",\"C\":\"3\",\"D\":\"4\"}}]}"}]}""")
            }
        }
        val claude = ClaudeLlmProvider(claudeClient, json)
        val claudeTest = claude.testConnectionAndDiscoverModels("cl-key", null).getOrThrow()
        assertEquals("claude-sonnet-4-20250514", claudeTest.activeModel)
        val claudeChunk = claude.parseDocumentChunk(
            apiKey = "cl-key",
            preferredModel = "claude-sonnet-4-20250514",
            chunkPrompt = "Sayfa 1-2",
            attachments = listOf(com.engelsizhazirlik.app.data.remote.llm.LlmMediaAttachment("application/pdf", "%PDF".toByteArray()))
        )
        assertTrue(claudeChunk.isSuccess)
        assertTrue(claudeBody.contains("\"type\":\"document\""))

        // 4. Grok & DeepSeek: live discovery + text chunk parsing
        val grokClient = mockClient { req ->
            if (req.method == "GET") jsonResponse(200, """{"data":[{"id":"grok-3-mini"}]}""")
            else jsonResponse(200, """{"choices":[{"message":{"content":"{\"questions\":[{\"number\":1,\"questionText\":\"Grok soru\",\"options\":{\"A\":\"1\",\"B\":\"2\",\"C\":\"3\",\"D\":\"4\"}}]}"}}]}""")
        }
        val grok = GrokLlmProvider(grokClient, json)
        assertTrue(grok.testConnectionAndDiscoverModels("gr-key", null).isSuccess)

        val deepSeekClient = mockClient { req ->
            if (req.method == "GET") jsonResponse(200, """{"data":[{"id":"deepseek-chat"}]}""")
            else jsonResponse(200, """{"choices":[{"message":{"content":"{\"questions\":[{\"number\":1,\"questionText\":\"DeepSeek soru\",\"options\":{\"A\":\"1\",\"B\":\"2\",\"C\":\"3\",\"D\":\"4\"}}]}"}}]}""")
        }
        val deepSeek = DeepSeekLlmProvider(deepSeekClient, json)
        assertTrue(deepSeek.testConnectionAndDiscoverModels("ds-key", null).isSuccess)

        // 5. LlmRouter non-silent error surfacing on HTTP 401
        val failingClient = mockClient { _ ->
            jsonResponse(401, """{"error":{"message":"Invalid API key"}}""")
        }
        val prefs = UserPreferencesRepository(context)
        prefs.setSelectedLlmProvider(LlmProviderType.GEMINI)
        val keyStore = EncryptedApiKeyStore(context)
        keyStore.saveApiKey(LlmProviderType.GEMINI, "bad-key")
        val router = LlmRouter(context, failingClient, json, keyStore, prefs)
        val localPages = listOf(
            ExtractedDocumentPage(1, "GENEL YETENEK\n1. Yerel yedek soru?\nA) 1 B) 2 C) 3 D) 4 E) 5")
        )
        val outcome = router.parseBookInChunks(
            title = "Hata Raporu Testi",
            sourceFormat = "txt",
            sourcePdfFile = null,
            pages = localPages,
            mathStyle = MathSpeechStyle.DETAILED,
            highlightNegativeStem = true
        )
        assertNotNull("LLM failure must NEVER be silent", outcome.warningTurkish)
        assertTrue("Warning must explain HTTP 401/403 in Turkish: ${outcome.warningTurkish}", outcome.warningTurkish!!.contains("401"))
        assertEquals(1, outcome.parsedBook.questions.size)
        keyStore.clearAll()
    }

    private fun mockClient(handler: (Request) -> Response): OkHttpClient {
        return OkHttpClient.Builder()
            .addInterceptor { chain -> handler(chain.request()) }
            .build()
    }

    private fun requestBodyString(request: Request): String {
        val body = request.body ?: return ""
        val buf = Buffer()
        body.writeTo(buf)
        return buf.readUtf8()
    }

    private fun jsonResponse(code: Int, body: String): Response {
        val req = Request.Builder().url("https://mock.local").build()
        return Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("HTTP $code")
            .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
            .build()
    }
}
