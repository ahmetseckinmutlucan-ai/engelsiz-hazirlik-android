package com.engelsizhazirlik.app

import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.engelsizhazirlik.app.audio.AccessibilitySoundEngine
import com.engelsizhazirlik.app.data.backup.JsonBackupManager
import com.engelsizhazirlik.app.data.local.AttemptEntity
import com.engelsizhazirlik.app.data.local.BookEntity
import com.engelsizhazirlik.app.data.local.EngelsizDatabase
import com.engelsizhazirlik.app.data.local.QuestionEntity
import com.engelsizhazirlik.app.data.local.SectionEntity
import com.engelsizhazirlik.app.data.preferences.UserPreferencesRepository
import com.engelsizhazirlik.app.data.remote.llm.GeminiLlmProvider
import com.engelsizhazirlik.app.data.remote.llm.LlmError
import com.engelsizhazirlik.app.data.remote.llm.LlmRouter
import com.engelsizhazirlik.app.data.remote.llm.OpenAiLlmProvider
import com.engelsizhazirlik.app.data.security.EncryptedApiKeyStore
import com.engelsizhazirlik.app.domain.model.AttemptStatus
import com.engelsizhazirlik.app.domain.model.QuestionOption
import com.engelsizhazirlik.app.domain.model.SectionType
import com.engelsizhazirlik.app.domain.model.TargetExam
import com.engelsizhazirlik.app.parser.CorruptDocumentException
import com.engelsizhazirlik.app.parser.DocxExtractor
import com.engelsizhazirlik.app.parser.EmptyDocumentException
import com.engelsizhazirlik.app.parser.EncryptedPdfException
import com.engelsizhazirlik.app.parser.EpubExtractor
import com.engelsizhazirlik.app.parser.MlKitBundledOcrFallback
import com.engelsizhazirlik.app.parser.PdfColumnExtractor
import com.engelsizhazirlik.app.parser.TxtExtractor
import com.engelsizhazirlik.app.parser.UriImportCopier
import com.engelsizhazirlik.app.ui.screens.library.LibraryViewModel
import com.engelsizhazirlik.app.ui.screens.quiz.QuizViewModel
import com.engelsizhazirlik.app.ui.screens.result.ResultViewModel
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.UnknownHostException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EdgeCaseResilienceTest {

    private lateinit var context: Context
    private lateinit var database: EngelsizDatabase
    private lateinit var tempDir: File
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        PDFBoxResourceLoader.init(context)
        database = Room.inMemoryDatabaseBuilder(context, EngelsizDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        tempDir = File(context.cacheDir, "edge_cases_${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        database.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun encryptedPdf_throwsEncryptedPdfExceptionWithTurkishMessage() = runTest(testDispatcher) {
        val encryptedFile = File(tempDir, "encrypted.pdf")
        PDDocument().use { doc ->
            doc.addPage(PDPage())
            val policy = StandardProtectionPolicy("ownerSecret", "userSecret", AccessPermission())
            policy.encryptionKeyLength = 128
            doc.protect(policy)
            doc.save(encryptedFile)
        }

        val extractor = PdfColumnExtractor(MlKitBundledOcrFallback())
        try {
            extractor.extractPages(encryptedFile, File(tempDir, "figs_enc"))
            fail("Expected EncryptedPdfException")
        } catch (e: EncryptedPdfException) {
            assertTrue("Message must be Turkish: ${e.turkishMessage}", e.turkishMessage.contains("şifreli"))
        }
    }

    @Test
    fun corruptAndEmptyFiles_throwTypedTurkishExceptionsWithoutCrashing() = runTest(testDispatcher) {
        val pdfExtractor = PdfColumnExtractor(MlKitBundledOcrFallback())
        val figs = File(tempDir, "figs_corrupt")

        val garbageBytes = "bu bir geçerli dosya değildir 12345".toByteArray(Charsets.UTF_8)
        val corruptPdf = File(tempDir, "bad.pdf").apply { writeBytes(garbageBytes) }
        val corruptDocx = File(tempDir, "bad.docx").apply { writeBytes(garbageBytes) }
        val corruptEpub = File(tempDir, "bad.epub").apply { writeBytes(garbageBytes) }

        assertThrowsType<CorruptDocumentException> { pdfExtractor.extractPages(corruptPdf, figs) }
        assertThrowsType<CorruptDocumentException> { DocxExtractor.extract(corruptDocx, figs) }
        assertThrowsType<CorruptDocumentException> { EpubExtractor.extract(corruptEpub, figs) }

        val emptyPdf = File(tempDir, "empty.pdf").apply { writeBytes(ByteArray(0)) }
        val emptyDocx = File(tempDir, "empty.docx").apply { writeBytes(ByteArray(0)) }
        val emptyEpub = File(tempDir, "empty.epub").apply { writeBytes(ByteArray(0)) }
        val emptyTxt = File(tempDir, "empty.txt").apply { writeBytes(ByteArray(0)) }
        val blankTxt = File(tempDir, "blank.txt").apply { writeText("   \n\t  ") }

        assertThrowsType<EmptyDocumentException> { pdfExtractor.extractPages(emptyPdf, figs) }
        assertThrowsType<EmptyDocumentException> { DocxExtractor.extract(emptyDocx, figs) }
        assertThrowsType<EmptyDocumentException> { EpubExtractor.extract(emptyEpub, figs) }
        assertThrowsType<EmptyDocumentException> { TxtExtractor.extract(emptyTxt) }
        assertThrowsType<EmptyDocumentException> { TxtExtractor.extract(blankTxt) }
    }

    @Test
    fun offlineAndUnauthorizedLlmCalls_returnCleanTurkishErrors() = runTest(testDispatcher) {
        val offlineClient = OkHttpClient.Builder()
            .addInterceptor { throw UnknownHostException("api.openai.com") }
            .build()
        val offlineProvider = OpenAiLlmProvider(offlineClient, json)

        val offlineExplain = offlineProvider.explainQuestionForBlindStudent(
            apiKey = "sk-test",
            questionText = "2 + 2 kaçtır?",
            optionsText = "A) 3\nB) 4",
            userAnswerLabel = "A",
            correctAnswerLabel = "B",
            targetExam = TargetExam.EKPSS
        )
        assertTrue(offlineExplain.exceptionOrNull() is LlmError.Offline)
        assertTrue((offlineExplain.exceptionOrNull() as LlmError).turkishMessage.contains("İnternet bağlantısı yok"))

        val offlineDescribe = offlineProvider.describeFigureForBlindStudent(
            apiKey = "sk-test",
            figureBytes = byteArrayOf(1, 2, 3),
            mimeType = "image/png",
            questionContext = "Grafik sorusu"
        )
        assertTrue(offlineDescribe.exceptionOrNull() is LlmError.Offline)

        val unauthorizedClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(401)
                    .message("Unauthorized")
                    .body("{}".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val unauthorizedProvider = GeminiLlmProvider(unauthorizedClient, json)

        val unauthExplain = unauthorizedProvider.explainQuestionForBlindStudent(
            apiKey = "invalid-key",
            questionText = "Soru metni",
            optionsText = "A) 1\nB) 2",
            userAnswerLabel = "A",
            correctAnswerLabel = "B",
            targetExam = TargetExam.YKS
        )
        assertTrue(unauthExplain.exceptionOrNull() is LlmError.Unauthorized)
        assertTrue((unauthExplain.exceptionOrNull() as LlmError).turkishMessage.contains("HTTP 401"))
    }

    @Test
    fun answerlessBook_completesSafelyAndRescoresWhenAnswerKeyAddedLater() = runTest(testDispatcher) {
        val bookId = "b_nokey"
        val secId = "s_nokey"
        val opts = listOf(QuestionOption("A", "1", "1"), QuestionOption("B", "2", "2"))
        database.transactionsDao().importParsedBookAtomically(
            book = BookEntity(id = bookId, title = "Anahtarsız Kitap", totalQuestions = 2, hasAnswerKey = false),
            sections = listOf(
                SectionEntity(id = secId, bookId = bookId, type = SectionType.TEST.name, title = "Test 1", questionCount = 2, hasAnswerKey = false)
            ),
            questions = listOf(
                QuestionEntity(id = "q1", bookId = bookId, sectionId = secId, questionNumber = 1, displayText = "Soru 1", spokenText = "Soru 1", optionsJson = json.encodeToString(opts), correctOptionIndex = null),
                QuestionEntity(id = "q2", bookId = bookId, sectionId = secId, questionNumber = 2, displayText = "Soru 2", spokenText = "Soru 2", optionsJson = json.encodeToString(opts), correctOptionIndex = null)
            )
        )
        val attId = "att_nokey"
        database.attemptDao().insertAttempt(
            AttemptEntity(
                id = attId,
                bookId = bookId,
                sectionId = secId,
                title = "Test 1",
                status = AttemptStatus.IN_PROGRESS.name,
                totalQuestions = 2,
                targetExam = TargetExam.EKPSS.name
            )
        )

        val prefs = UserPreferencesRepository(context)
        val keyStore = EncryptedApiKeyStore(context)
        val llmRouter = LlmRouter(context, OkHttpClient(), json, keyStore, prefs)
        val quizVm = QuizViewModel(context, database.attemptDao(), database.questionDao(), prefs, AccessibilitySoundEngine(), llmRouter, json)

        quizVm.loadAttempt(attId)
        awaitCondition { quizVm.uiState.value.attempt?.id == attId }
        quizVm.selectOption(0, null) // A
        quizVm.nextQuestion()
        quizVm.selectOption(0, null) // A
        quizVm.finishAttempt()
        awaitCondition { quizVm.uiState.value.finishedAttemptId == attId }

        val resultVm = ResultViewModel(context, database.attemptDao(), database.questionDao(), prefs, llmRouter, json)
        resultVm.loadResult(attId)
        awaitCondition { resultVm.uiState.value.attempt?.id == attId }

        assertFalse("Answerless test must report hasAnswerKey = false", resultVm.uiState.value.hasAnswerKey)
        assertEquals(0, resultVm.uiState.value.attempt?.correctCount)
        assertEquals(0, resultVm.uiState.value.attempt?.wrongCount)

        // Attach answer key retroactively: 1A 2B -> 1 correct, 1 wrong -> EKPSS net = 0.75
        val backupMgr = JsonBackupManager(context, database.bookDao(), database.sectionDao(), database.questionDao(), database.attemptDao(), json)
        val libVm = LibraryViewModel(
            context,
            database.bookDao(),
            database.sectionDao(),
            database.questionDao(),
            database.attemptDao(),
            prefs,
            UriImportCopier(context),
            backupMgr,
            json
        )
        assertTrue(libVm.applyAnswerKeyToBook(bookId, "1A 2B"))
        awaitCondition { database.bookDao().getBookById(bookId)?.hasAnswerKey == true }
        awaitCondition { (database.attemptDao().getAttemptById(attId)?.correctCount ?: 0) == 1 }

        resultVm.loadResult(attId, forceReload = true)
        awaitCondition { resultVm.uiState.value.hasAnswerKey }
        assertTrue(resultVm.uiState.value.hasAnswerKey)
        assertEquals(1, resultVm.uiState.value.attempt?.correctCount)
        assertEquals(1, resultVm.uiState.value.attempt?.wrongCount)
        assertEquals(0.75, resultVm.uiState.value.attempt?.netScore ?: 0.0, 0.001)
    }

    @Test
    fun quizViewModel_preservesTimerSelectedAnswerAndIndexAcrossRotation() = runTest(testDispatcher) {
        val bookId = "b_rot"
        val secId = "s_rot"
        val opts = listOf(QuestionOption("A", "1", "1"), QuestionOption("B", "2", "2"))
        database.transactionsDao().importParsedBookAtomically(
            book = BookEntity(id = bookId, title = "Döndürme Testi", totalQuestions = 2, hasAnswerKey = true),
            sections = listOf(SectionEntity(id = secId, bookId = bookId, type = SectionType.TEST.name, title = "Test 1", questionCount = 2, hasAnswerKey = true)),
            questions = listOf(
                QuestionEntity(id = "rq1", bookId = bookId, sectionId = secId, questionNumber = 1, displayText = "Soru 1", spokenText = "Soru 1", optionsJson = json.encodeToString(opts), correctOptionIndex = 0),
                QuestionEntity(id = "rq2", bookId = bookId, sectionId = secId, questionNumber = 2, displayText = "Soru 2", spokenText = "Soru 2", optionsJson = json.encodeToString(opts), correctOptionIndex = 1)
            )
        )
        val attId = "att_rot"
        database.attemptDao().insertAttempt(
            AttemptEntity(
                id = attId,
                bookId = bookId,
                sectionId = secId,
                title = "Test 1",
                status = AttemptStatus.IN_PROGRESS.name,
                totalQuestions = 2,
                timeLimitSeconds = 600,
                remainingSeconds = 600,
                targetExam = TargetExam.EKPSS.name
            )
        )

        val prefs = UserPreferencesRepository(context)
        val keyStore = EncryptedApiKeyStore(context)
        val llmRouter = LlmRouter(context, OkHttpClient(), json, keyStore, prefs)
        val quizVm = QuizViewModel(context, database.attemptDao(), database.questionDao(), prefs, AccessibilitySoundEngine(), llmRouter, json)
        try {
            quizVm.loadAttempt(attId)
            awaitCondition { quizVm.uiState.value.attempt?.id == attId }

            quizVm.selectOption(1, null)
            quizVm.goToQuestion(1)
            org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(1500L))
            advanceTimeBy(1500L)
            awaitCondition { quizVm.uiState.value.remainingSeconds < 600 }

            val remainingBeforeRotation = quizVm.uiState.value.remainingSeconds
            assertTrue("Timer should have counted down from 600, was $remainingBeforeRotation", remainingBeforeRotation < 600)

            // Simulate configuration change re-triggering LaunchedEffect(attemptId) -> loadAttempt(attId)
            quizVm.loadAttempt(attId)
            runCurrent()

            assertEquals(1, quizVm.uiState.value.currentIndex)
            assertEquals(1, quizVm.uiState.value.answersByQuestionId["rq1"]?.selectedOptionIndex)
            assertEquals(remainingBeforeRotation, quizVm.uiState.value.remainingSeconds)
        } finally {
            quizVm.viewModelScope.cancel()
        }
    }

    private suspend fun kotlinx.coroutines.test.TestScope.awaitCondition(
        maxAttempts: Int = 200,
        condition: suspend () -> Boolean
    ) {
        repeat(maxAttempts) {
            runCurrent()
            if (condition()) return
            Thread.sleep(15)
        }
        runCurrent()
        assertTrue("Timed out waiting for async ViewModel/Room condition", condition())
    }

    private suspend inline fun <reified T : Throwable> assertThrowsType(crossinline block: suspend () -> Unit) {
        try {
            block()
            fail("Expected ${T::class.java.simpleName} to be thrown")
        } catch (e: Throwable) {
            assertTrue("Expected ${T::class.java.simpleName}, got ${e::class.java.simpleName}: ${e.message}", e is T)
        }
    }
}
