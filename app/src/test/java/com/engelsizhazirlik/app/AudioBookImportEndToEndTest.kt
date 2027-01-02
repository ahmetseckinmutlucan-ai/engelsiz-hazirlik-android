package com.engelsizhazirlik.app

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.engelsizhazirlik.app.data.local.AttemptEntity
import com.engelsizhazirlik.app.data.local.EngelsizDatabase
import com.engelsizhazirlik.app.data.preferences.UserPreferencesRepository
import com.engelsizhazirlik.app.data.remote.llm.GeminiLlmProvider
import com.engelsizhazirlik.app.data.remote.llm.LlmError
import com.engelsizhazirlik.app.data.remote.llm.LlmRouter
import com.engelsizhazirlik.app.data.security.EncryptedApiKeyStore
import com.engelsizhazirlik.app.domain.model.ImportSectionSummary
import com.engelsizhazirlik.app.domain.model.ImportSummaryReport
import com.engelsizhazirlik.app.domain.model.LlmProviderType
import com.engelsizhazirlik.app.domain.model.MathSpeechStyle
import com.engelsizhazirlik.app.domain.model.QuestionOption
import com.engelsizhazirlik.app.domain.model.SectionType
import com.engelsizhazirlik.app.parser.AudioZipArchiveExtractor
import com.engelsizhazirlik.app.ui.screens.library.ImportReportDialog
import com.engelsizhazirlik.app.ui.screens.quiz.QuizScreenContent
import com.engelsizhazirlik.app.ui.screens.quiz.QuizUiState
import com.engelsizhazirlik.app.ui.theme.EngelsizHazirlikTheme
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AudioBookImportEndToEndTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: EngelsizDatabase
    private lateinit var tempDir: File
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, EngelsizDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        tempDir = File(context.cacheDir, "audio_e2e_${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        db.close()
        tempDir.deleteRecursively()
        EncryptedApiKeyStore(context).clearAll()
    }

    @Test
    fun geminiAudioZipEndToEnd_importsIntoRoomMatchesSpokenKeysAndOpensSingleQuestionQuiz() = runBlocking {
        val zipFile = createSyntheticMultiMp3Zip()
        val prefs = UserPreferencesRepository(context)
        prefs.setSelectedLlmProvider(LlmProviderType.GEMINI)
        val keyStore = EncryptedApiKeyStore(context)
        keyStore.saveApiKey(LlmProviderType.GEMINI, "fake-gemini-key")

        val audioCallCount = AtomicInteger(0)
        val geminiClient = mockClient { req ->
            val userPart = requestBodyString(req).substringAfter("\"contents\"")
            val idx = audioCallCount.incrementAndGet()
            val payloadJson = when {
                userPart.contains("Cevap_Anahtari.mp3") -> """
                    {"transcript":"Genel Yetenek bir Ceyhan iki Adana on Denizli. Genel Kültür bir Bursa.","sections":[],"answerKeys":{"Genel Yetenek":{"1":"C","2":"A","10":"D"},"Genel Kültür":{"1":"B"}}}
                """.trimIndent()
                userPart.contains("Genel Kültür") -> """
                    {"transcript":"Genel Kültür birinci soru: Başkent neresidir? Adana İstanbul, Bursa Ankara, Ceyhan İzmir, Denizli Bursa.","sections":[{"title":"Genel Kültür","type":"EXAM","subjectName":"Genel Kültür","questions":[{"number":1,"questionText":"Kültür birinci benzersiz sesli soru Türkiye'nin başkenti neresidir?","options":{"A":"İstanbul","B":"Ankara","C":"İzmir","D":"Bursa"}}]}]}
                """.trimIndent()
                userPart.contains("10.mp3") -> """
                    {"transcript":"Onuncu soru: Sesli onuncu soru metni?","sections":[{"title":"Genel Yetenek","type":"EXAM","subjectName":"Genel Yetenek","questions":[{"number":10,"questionText":"Onuncu benzersiz sesli soru metni nedir?","options":{"A":"1","B":"2","C":"3","D":"4"}}]}]}
                """.trimIndent()
                userPart.contains("2.mp3") -> """
                    {"transcript":"İkinci soru: x kare artı bir kaçtır?","sections":[{"title":"Genel Yetenek","type":"EXAM","subjectName":"Genel Yetenek","questions":[{"number":2,"questionText":"İkinci benzersiz sesli soru x² + 1 kaçtır?","options":{"A":"2","B":"3","C":"4","D":"5"}}]}]}
                """.trimIndent()
                else -> """
                    {"transcript":"Birinci soru: Sesli birinci soru ($idx)?","sections":[{"title":"Genel Yetenek","type":"EXAM","subjectName":"Genel Yetenek","questions":[{"number":1,"questionText":"Birinci benzersiz sesli soru metni nedir?","options":{"A":"Elma","B":"Armut","C":"Çilek","D":"Kiraz"}}]}]}
                """.trimIndent()
            }
            val escaped = json.encodeToString(kotlinx.serialization.serializer<String>(), payloadJson)
            jsonResponse(200, """{"candidates":[{"content":{"parts":[{"text":$escaped}]}}]}""")
        }

        val router = LlmRouter(context, geminiClient, json, keyStore, prefs)
        val outcome = AudioZipArchiveExtractor.extract(zipFile, tempDir).use { bundle ->
            assertEquals(5, bundle.audioItems.size)
            val tracks = bundle.audioItems.map { item ->
                LlmRouter.AudioTrackImportInput(
                    file = item.file,
                    displayFileName = item.displayFileName,
                    extension = item.extension,
                    sectionHint = item.sectionHint,
                    subjectHint = item.subjectHint,
                    isAnswerKeyFile = item.isAnswerKeyFile
                )
            }
            router.parseAudioTracksInChunks(
                title = "EKPSS Sesli Deneme",
                sourceFormat = "ZIP",
                tracks = tracks,
                mathStyle = MathSpeechStyle.DETAILED,
                highlightNegativeStem = true,
                tempWorkDir = File(tempDir, "work")
            ).getOrThrow()
        }

        val parsed = outcome.parsedBook
        db.transactionsDao().importParsedBookAtomically(parsed.book, parsed.sections, parsed.questions)

        val savedSections = db.sectionDao().getSectionsForBookOnce(parsed.book.id)
        val savedQuestions = db.questionDao().getQuestionsForBookOnce(parsed.book.id)
        assertTrue("No STUDY_NOTE must be created for audio questions", savedSections.none { it.type == SectionType.STUDY_NOTE.name })
        assertEquals(2, savedSections.size)
        assertEquals(4, savedQuestions.size)

        val gkSec = savedSections.first { it.title == "Genel Kültür" }
        val gySec = savedSections.first { it.title == "Genel Yetenek" }
        assertTrue("Transcript must be preserved for Ses Transkriptini Oku", gkSec.studyContentDisplay.contains("Başkent"))
        assertTrue("Transcript must be preserved for GY", gySec.studyContentDisplay.contains("x kare"))

        val gyQs = savedQuestions.filter { it.sectionId == gySec.id }.sortedBy { it.questionNumber }
        assertEquals(listOf(1, 2, 10), gyQs.map { it.questionNumber })
        assertEquals(2, gyQs[0].correctOptionIndex) // 1 -> C
        assertEquals(0, gyQs[1].correctOptionIndex) // 2 -> A
        assertEquals(3, gyQs[2].correctOptionIndex) // 10 -> D
        val gkQ1 = savedQuestions.first { it.sectionId == gkSec.id }
        assertEquals(1, gkQ1.correctOptionIndex) // 1 -> B

        // Verify ImportReportDialog displays "5 ses dosyası dinlendi" and QuizScreen shows strictly 1 question at a time
        val report = ImportSummaryReport(
            bookId = parsed.book.id,
            bookTitle = parsed.book.title,
            totalPagesScanned = 0,
            methodUsed = outcome.methodUsedLabel,
            sections = savedSections.map { ImportSectionSummary(it.title, it.type, it.questionCount) },
            totalQuestions = savedQuestions.size,
            answerKeyStatus = "Tümü eşleşti (4 soru)",
            totalAudioFilesListened = 5
        )
        val optionsMap = gyQs.associate { it.id to json.decodeFromString<List<QuestionOption>>(it.optionsJson) }
        val showReportState = androidx.compose.runtime.mutableStateOf(true)
        composeRule.setContent {
            val idxState = remember { mutableIntStateOf(0) }
            EngelsizHazirlikTheme {
                if (showReportState.value) {
                    ImportReportDialog(
                        report = report,
                        onOpenBook = { showReportState.value = false },
                        onDismiss = { showReportState.value = false }
                    )
                } else {
                    QuizScreenContent(
                        state = QuizUiState(
                            attempt = AttemptEntity(
                                id = "att_audio",
                                bookId = parsed.book.id,
                                sectionId = gySec.id,
                                title = gySec.title,
                                totalQuestions = gyQs.size
                            ),
                            questions = gyQs,
                            answersByQuestionId = emptyMap(),
                            optionsByQuestionId = optionsMap,
                            currentIndex = idxState.intValue
                        ),
                        onSelectOption = {},
                        onPrevQuestion = { if (idxState.intValue > 0) idxState.intValue-- },
                        onNextQuestion = { if (idxState.intValue < gyQs.lastIndex) idxState.intValue++ },
                        onJumpToQuestion = { idxState.intValue = it },
                        onJumpToFirstBlank = {},
                        onToggleFlag = {},
                        onToggleFavorite = {},
                        onSaveNote = {},
                        onDescribeFigure = {},
                        onAnnounce = {},
                        onFinishAttempt = {},
                        onConfirmExit = {}
                    )
                }
            }
        }
        composeRule.onNodeWithText("5 ses dosyası dinlendi", substring = true).assertIsDisplayed()
        composeRule.runOnIdle { showReportState.value = false }
        composeRule.waitForIdle()
        assertEquals(1, composeRule.onAllNodesWithText("Birinci benzersiz sesli soru", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("İkinci benzersiz sesli soru", substring = true).fetchSemanticsNodes().size)
        composeRule.onNode(hasText("Sonraki Soru")).fetchSemanticsNode().config[SemanticsActions.OnClick].action?.invoke()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithText("Birinci benzersiz sesli soru", substring = true).fetchSemanticsNodes().size)
        assertEquals(1, composeRule.onAllNodesWithText("İkinci benzersiz sesli soru", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun geminiFilesApi_uploadsPollsGeneratesAndAlwaysDeletesUploadedAudio() = runBlocking {
        val sampleFile = File(tempDir, "large_sample.mp3").apply { writeBytes(ByteArray(2048) { 1 }) }
        val deleteCalled = AtomicBoolean(false)
        val fileDataSent = AtomicBoolean(false)
        val mockClient = mockClient { req ->
            val url = req.url.toString()
            when {
                req.method == "POST" && url.contains("/upload/v1beta/files") -> Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("x-goog-upload-url", "https://generativelanguage.googleapis.com/upload/session/123")
                    .body("{}".toResponseBody("application/json".toMediaType()))
                    .build()
                req.method == "POST" && url.contains("/upload/session/123") -> jsonResponse(
                    200,
                    """{"file":{"name":"files/audio123","uri":"https://generativelanguage.googleapis.com/v1beta/files/audio123"}}"""
                )
                req.method == "GET" && url.contains("/v1beta/files/audio123") -> jsonResponse(
                    200,
                    """{"name":"files/audio123","state":"ACTIVE"}"""
                )
                req.method == "DELETE" && url.contains("/v1beta/files/audio123") -> {
                    deleteCalled.set(true)
                    jsonResponse(200, "{}")
                }
                else -> {
                    val body = requestBodyString(req)
                    if (body.contains("\"fileData\"") && body.contains("files/audio123")) {
                        fileDataSent.set(true)
                    }
                    jsonResponse(
                        200,
                        """{"candidates":[{"content":{"parts":[{"text":"{\"transcript\":\"Ses kaydı\",\"questions\":[{\"number\":1,\"questionText\":\"Files API soru?\",\"options\":{\"A\":\"1\",\"B\":\"2\",\"C\":\"3\",\"D\":\"4\"}}]}"}]}}]}"""
                    )
                }
            }
        }

        val provider = GeminiLlmProvider(mockClient, json, filesApiThresholdBytes = 100L)
        val res = provider.parseAudioChunk(
            apiKey = "gem-key",
            preferredModel = "gemini-3.8-flash",
            audioFile = sampleFile,
            mimeType = "audio/mpeg",
            chunkPrompt = "Dinle"
        )
        assertTrue("Gemini Files API parse must succeed: $res", res.isSuccess)
        assertTrue("Request must reference uploaded fileData", fileDataSent.get())
        assertTrue("Uploaded file MUST be deleted in finally block", deleteCalled.get())
    }

    @Test
    fun openAiWhisperAndChatGpt_transcribesTurkishAudioAndStructuresQuestions() = runBlocking {
        val prefs = UserPreferencesRepository(context)
        prefs.setSelectedLlmProvider(LlmProviderType.OPENAI)
        val keyStore = EncryptedApiKeyStore(context)
        keyStore.saveApiKey(LlmProviderType.OPENAI, "fake-openai-key")

        val hitWhisper = AtomicBoolean(false)
        val whisperHadTurkish = AtomicBoolean(false)
        val openAiClient = mockClient { req ->
            val url = req.url.toString()
            val body = requestBodyString(req)
            if (url.contains("/v1/audio/transcriptions")) {
                hitWhisper.set(true)
                if (body.contains("tr")) whisperHadTurkish.set(true)
                jsonResponse(200, """{"text":"Birinci soru: Hangisi asaldır? Adana 4, Bursa 6, Ceyhan 7, Denizli 9. Cevap anahtarı: bir Ceyhan."}""")
            } else {
                jsonResponse(
                    200,
                    """{"choices":[{"message":{"content":"{\"transcript\":\"Birinci soru: Hangisi asaldır?\",\"sections\":[{\"title\":\"Matematik\",\"type\":\"TEST\",\"subjectName\":\"Matematik\",\"questions\":[{\"number\":1,\"questionText\":\"Hangisi asaldır?\",\"options\":{\"A\":\"4\",\"B\":\"6\",\"C\":\"7\",\"D\":\"9\"}}]}],\"answerKeys\":{\"Matematik\":{\"1\":\"C\"}}}"}}]}"""
                )
            }
        }

        val mp3File = File(tempDir, "mat_test.mp3").apply { writeBytes(byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 1)) }
        val router = LlmRouter(context, openAiClient, json, keyStore, prefs)
        val outcome = router.parseAudioTracksInChunks(
            title = "OpenAI Sesli Test",
            sourceFormat = "MP3",
            tracks = listOf(LlmRouter.AudioTrackImportInput(mp3File, "mat_test.mp3", "mp3", "Matematik", "Matematik")),
            mathStyle = MathSpeechStyle.DETAILED,
            highlightNegativeStem = true,
            tempWorkDir = File(tempDir, "oai_work")
        ).getOrThrow()

        assertTrue("Must call OpenAI /v1/audio/transcriptions", hitWhisper.get())
        assertTrue("Whisper request must include language=tr", whisperHadTurkish.get())
        assertTrue(outcome.methodUsedLabel.contains("OpenAI Whisper"))
        assertEquals(1, outcome.parsedBook.questions.size)
        assertEquals(2, outcome.parsedBook.questions.first().correctOptionIndex)
    }

    @Test
    fun unsupportedProvidersAndMissingApiKey_returnClearTurkishGuidance() = runBlocking {
        val prefs = UserPreferencesRepository(context)
        val keyStore = EncryptedApiKeyStore(context)
        val mp3File = File(tempDir, "test.mp3").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val router = LlmRouter(context, mockClient { jsonResponse(500, "{}") }, json, keyStore, prefs)
        val track = listOf(LlmRouter.AudioTrackImportInput(mp3File, "test.mp3", "mp3"))

        // Missing API key
        prefs.setSelectedLlmProvider(LlmProviderType.GEMINI)
        keyStore.clearAll()
        val noKeyRes = router.parseAudioTracksInChunks(
            title = "Ses",
            sourceFormat = "MP3",
            tracks = track,
            mathStyle = MathSpeechStyle.DETAILED,
            highlightNegativeStem = true,
            tempWorkDir = tempDir
        )
        assertTrue(noKeyRes.isFailure)
        val noKeyErr = noKeyRes.exceptionOrNull() as LlmError
        assertTrue(noKeyErr.turkishMessage.contains("Gemini veya OpenAI API anahtarı"))

        // Claude / Grok / DeepSeek with keys present
        for (provider in listOf(LlmProviderType.CLAUDE, LlmProviderType.GROK, LlmProviderType.DEEPSEEK)) {
            prefs.setSelectedLlmProvider(provider)
            keyStore.saveApiKey(provider, "some-key")
            val res = router.parseAudioTracksInChunks(
                title = "Ses",
                sourceFormat = "MP3",
                tracks = track,
                mathStyle = MathSpeechStyle.DETAILED,
                highlightNegativeStem = true,
                tempWorkDir = tempDir
            )
            assertTrue("Expected failure for ${provider.name}", res.isFailure)
            val err = res.exceptionOrNull() as LlmError
            assertTrue("Expected Turkish guidance for ${provider.name}: ${err.turkishMessage}", err.turkishMessage.contains("Gemini veya OpenAI API anahtarı"))
        }
    }

    private fun createSyntheticMultiMp3Zip(): File {
        val zipFile = File(tempDir, "ekpss_sesli_kitap.zip")
        val dummyMp3 = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x00, 0x01, 0x02)
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            listOf(
                "Genel_Yetenek/10.mp3",
                "Genel_Yetenek/2.mp3",
                "Genel_Yetenek/1.mp3",
                "Genel_Kultur/1.mp3",
                "Cevap_Anahtari.mp3"
            ).forEach { name ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(dummyMp3)
                zos.closeEntry()
            }
        }
        return zipFile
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
