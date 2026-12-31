package com.engelsizhazirlik.app

import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.engelsizhazirlik.app.audio.AccessibilitySoundEngine
import com.engelsizhazirlik.app.audio.StudyTtsPlayer
import com.engelsizhazirlik.app.data.local.AttemptEntity
import com.engelsizhazirlik.app.data.local.BookEntity
import com.engelsizhazirlik.app.data.local.EngelsizDatabase
import com.engelsizhazirlik.app.data.local.EngelsizDatabaseMigrations
import com.engelsizhazirlik.app.data.local.QuestionEntity
import com.engelsizhazirlik.app.data.local.SectionEntity
import com.engelsizhazirlik.app.data.preferences.UserPreferencesRepository
import com.engelsizhazirlik.app.data.remote.llm.LlmRouter
import com.engelsizhazirlik.app.data.security.EncryptedApiKeyStore
import com.engelsizhazirlik.app.domain.model.AttemptStatus
import com.engelsizhazirlik.app.domain.model.QuestionOption
import com.engelsizhazirlik.app.domain.model.SectionType
import com.engelsizhazirlik.app.domain.model.TargetExam
import com.engelsizhazirlik.app.parser.BookStructureParser
import com.engelsizhazirlik.app.parser.FigureBounds
import com.engelsizhazirlik.app.parser.MlKitBundledOcrFallback
import com.engelsizhazirlik.app.parser.PdfColumnExtractor
import com.engelsizhazirlik.app.ui.screens.quiz.QuizViewModel
import com.engelsizhazirlik.app.ui.screens.study.StudyReaderViewModel
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeepArchitectureAuditTest {

    private lateinit var context: Context
    private lateinit var tempDir: File
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        PDFBoxResourceLoader.init(context)
        tempDir = File(context.cacheDir, "deep_audit_${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        tempDir.deleteRecursively()
    }

    @Test
    fun multiPagePdf_mergesPageBreakSplitQuestionAndLinksTwoColumnSharedPassage() = runBlocking {
        val fontFile = File("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf")
        assertTrue("Expected DejaVuSans.ttf on host VM", fontFile.exists())

        val pdfFile = File(tempDir, "multipage_split_exam.pdf")
        PDDocument().use { doc ->
            val font = PDType0Font.load(doc, fontFile)

            fun addText(cs: PDPageContentStream, x: Float, y: Float, size: Float, text: String) {
                cs.beginText()
                cs.setFont(font, size)
                cs.newLineAtOffset(x, y)
                cs.showText(text)
                cs.endText()
            }

            // Page 1: repeating header, Q1 complete, Q2 stem at bottom (split across page break!)
            val p1 = PDPage(PDRectangle.A4)
            doc.addPage(p1)
            PDPageContentStream(doc, p1).use { cs ->
                addText(cs, 210f, 815f, 10f, "ENGELSİZ YAYINLARI")
                addText(cs, 42f, 785f, 11f, "TÜRKÇE")
                addText(cs, 42f, 760f, 11f, "TEST 1")
                addText(cs, 42f, 725f, 10.5f, "1. Kitap okumanın düşünce yapısına katkısı nedir?")
                addText(cs, 42f, 705f, 10.5f, "A) Azalır")
                addText(cs, 42f, 687f, 10.5f, "B) Derinlik kazandırır")
                addText(cs, 42f, 669f, 10.5f, "C) Değişmez")
                addText(cs, 42f, 651f, 10.5f, "D) Yavaşlatır")
                addText(cs, 42f, 633f, 10.5f, "E) Etkilemez")

                // Split question 2 stem at the very bottom of page 1
                addText(cs, 42f, 130f, 10.5f, "2. Aşağıdaki cümlelerin hangisinde yazım yanlışı vardır?")
                addText(cs, 270f, 45f, 9.5f, "Sayfa 1")
            }

            // Page 2: repeating header + subject label, Q2 options A-E at top, left-col shared passage, right-col Q3 & Q4
            val p2 = PDPage(PDRectangle.A4)
            doc.addPage(p2)
            PDPageContentStream(doc, p2).use { cs ->
                addText(cs, 210f, 815f, 10f, "ENGELSİZ YAYINLARI")
                addText(cs, 42f, 785f, 11f, "TÜRKÇE")
                // Options for split Q2 at top of page 2
                addText(cs, 42f, 755f, 10.5f, "A) Her gün erken uyanırım.")
                addText(cs, 42f, 738f, 10.5f, "B) Yarın okula gideceğim.")
                addText(cs, 42f, 721f, 10.5f, "C) Kitabı masaya bıraktım.")
                addText(cs, 42f, 704f, 10.5f, "D) Herkez salona vaktinde geldi.")
                addText(cs, 42f, 687f, 10.5f, "E) Bahçedeki çiçekler açtı.")

                // Left column shared passage for Q3 and Q4 (with inflected Turkish "metne")
                addText(cs, 42f, 620f, 10f, "3. ve 4. soruları aşağıdaki metne göre")
                addText(cs, 42f, 603f, 10f, "cevaplayınız.")
                addText(cs, 42f, 583f, 10f, "Erişilebilir eğitim teknolojileri, görme")
                addText(cs, 42f, 566f, 10f, "engelli öğrencilerin bilgiye bağımsız ve")
                addText(cs, 42f, 549f, 10f, "eşit koşullarda ulaşmasını sağlar.")

                // Right column: Q3 and Q4
                addText(cs, 320f, 620f, 10f, "3. Parçanın ana düşüncesi nedir?")
                addText(cs, 320f, 603f, 10f, "A) Bağımsız ve eşit erişim")
                addText(cs, 320f, 586f, 10f, "B) Basılı kitap maliyeti")
                addText(cs, 320f, 569f, 10f, "C) Sınav sürelerinin kısalığı")
                addText(cs, 320f, 552f, 10f, "D) Renk seçimi")
                addText(cs, 320f, 535f, 10f, "E) Donanım ağırlığı")

                addText(cs, 320f, 495f, 10f, "4. Parçada neyden söz edilmiştir?")
                addText(cs, 320f, 478f, 10f, "A) Spor salonlarından")
                addText(cs, 320f, 461f, 10f, "B) Tarım araçlarından")
                addText(cs, 320f, 444f, 10f, "C) Trafik kurallarından")
                addText(cs, 320f, 427f, 10f, "D) Müzik aletlerinden")
                addText(cs, 320f, 410f, 10f, "E) Erişilebilir teknolojilerden")

                addText(cs, 270f, 45f, 9.5f, "Sayfa 2")
            }

            // Page 3: repeating header & answer key
            val p3 = PDPage(PDRectangle.A4)
            doc.addPage(p3)
            PDPageContentStream(doc, p3).use { cs ->
                addText(cs, 210f, 815f, 10f, "ENGELSİZ YAYINLARI")
                addText(cs, 200f, 740f, 11f, "CEVAP ANAHTARI: 1-B 2-D 3-A 4-E")
                addText(cs, 270f, 45f, 9.5f, "Sayfa 3")
            }

            doc.save(pdfFile)
        }

        val extractor = PdfColumnExtractor(MlKitBundledOcrFallback())
        val pages = extractor.extractPages(pdfFile, File(tempDir, "mp_figs"))
        val parsed = BookStructureParser.parse("Çok Sayfalı Sınav", "pdf", pages)

        val db = Room.inMemoryDatabaseBuilder(context, EngelsizDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            db.transactionsDao().importParsedBookAtomically(parsed.book, parsed.sections, parsed.questions)
            val saved = db.questionDao().getQuestionsForBookOnce(parsed.book.id).sortedBy { it.questionNumber }

            assertEquals("Expected 4 questions without splitting Q2 across pages", 4, saved.size)

            val q1 = saved[0]
            val q2 = saved[1]
            val q3 = saved[2]
            val q4 = saved[3]

            // Repeating header & "Sayfa X" must not leak into questions or options
            saved.forEach { q ->
                assertFalse("Header leaked into Q${q.questionNumber}", q.displayText.contains("ENGELSİZ YAYINLARI"))
                assertFalse("Page number leaked into Q${q.questionNumber}", q.displayText.contains("Sayfa "))
                assertFalse("Page number leaked into Q${q.questionNumber} options", q.optionsJson.contains("Sayfa "))
            }

            // Q2 merged across page break with all 5 options intact
            val q2Opts = json.decodeFromString<List<QuestionOption>>(q2.optionsJson)
            assertEquals("Split Q2 must retain all 5 options A-E", 5, q2Opts.size)
            assertTrue("Q2 option D preserved: ${q2Opts[3].displayText}", q2Opts[3].displayText.contains("Herkez"))
            assertEquals(1, q1.correctOptionIndex) // B
            assertEquals(3, q2.correctOptionIndex) // D
            assertEquals(0, q3.correctOptionIndex) // A
            assertEquals(4, q4.correctOptionIndex) // E

            // Shared passage linked strictly to Q3 and Q4
            assertNull("Q1 must not have shared passage", q1.sharedPassageText)
            assertNull("Q2 must not have shared passage", q2.sharedPassageText)
            assertNotNull("Q3 must link to shared passage from column 1", q3.sharedPassageText)
            assertNotNull("Q4 must link to shared passage from column 1", q4.sharedPassageText)
            assertTrue(q3.sharedPassageText!!.contains("Erişilebilir eğitim teknolojileri"))
            assertTrue(q4.sharedPassageText!!.contains("Erişilebilir eğitim teknolojileri"))
        } finally {
            db.close()
        }
    }

    @Test
    fun largePdfMemoryGuards_capOversizedDpiAndSkipFullPageScanFigureDuplication() {
        // Poster-sized scanned page (2400pt x 3400pt) would blow RAM at 220 DPI
        val safeDpi = PdfColumnExtractor.computeSafeRenderDpi(2400f, 3400f, 220f)
        val projectedPixels = (2400.0 / 72.0) * safeDpi * (3400.0 / 72.0) * safeDpi
        assertTrue("Safe DPI ($safeDpi) must keep bitmap under MAX_BITMAP_PIXELS, got $projectedPixels", projectedPixels <= PdfColumnExtractor.MAX_BITMAP_PIXELS * 1.05)
        assertTrue("Oversized page must reduce DPI below 220", safeDpi < 220f)

        // Standard A4 stays at crisp 220 DPI
        val a4Dpi = PdfColumnExtractor.computeSafeRenderDpi(595f, 842f, 220f)
        assertEquals(220f, a4Dpi, 0.1f)

        // Full-page scan background image MUST be skipped as a question figure
        val fullScanBounds = FigureBounds(x = 0f, y = 0f, width = 590f, height = 835f)
        assertFalse(
            "Full-page scan background must not be treated as a cropped question figure",
            PdfColumnExtractor.isEmbeddedSubPageFigure(fullScanBounds, 595f, 842f)
        )

        // Actual diagram figure inside page MUST be kept
        val diagramBounds = FigureBounds(x = 50f, y = 200f, width = 220f, height = 160f)
        assertTrue(
            "Sub-page diagram should be kept for cropping",
            PdfColumnExtractor.isEmbeddedSubPageFigure(diagramBounds, 595f, 842f)
        )
    }

    @Test
    fun wallClockTimer_accountsForBackgroundSleepAndFiresFiveMinuteGongOnlyOnce() = runTest(testDispatcher) {
        val db = Room.inMemoryDatabaseBuilder(context, EngelsizDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val bookId = "b_wc"
            val secId = "s_wc"
            val attId = "att_wc"
            val opts = listOf(QuestionOption("A", "1", "1"), QuestionOption("B", "2", "2"))
            db.transactionsDao().importParsedBookAtomically(
                book = BookEntity(id = bookId, title = "Sayaç Testi", totalQuestions = 1, hasAnswerKey = true),
                sections = listOf(SectionEntity(id = secId, bookId = bookId, type = SectionType.TEST.name, title = "Test 1", questionCount = 1, hasAnswerKey = true)),
                questions = listOf(
                    QuestionEntity(id = "wq1", bookId = bookId, sectionId = secId, questionNumber = 1, displayText = "Soru 1", spokenText = "Soru 1", optionsJson = json.encodeToString(opts), correctOptionIndex = 0)
                )
            )
            db.attemptDao().insertAttempt(
                AttemptEntity(
                    id = attId,
                    bookId = bookId,
                    sectionId = secId,
                    title = "Test 1",
                    status = AttemptStatus.IN_PROGRESS.name,
                    totalQuestions = 1,
                    timeLimitSeconds = 310,
                    remainingSeconds = 310,
                    fiveMinWarningPlayed = false,
                    targetExam = TargetExam.EKPSS.name
                )
            )

            var fakeElapsedMs = 10_000L
            val prefs = UserPreferencesRepository(context)
            val keyStore = EncryptedApiKeyStore(context)
            val llmRouter = LlmRouter(context, OkHttpClient(), json, keyStore, prefs)
            val soundEngine = AccessibilitySoundEngine(context)
            val quizVm = QuizViewModel(
                context = context,
                attemptDao = db.attemptDao(),
                questionDao = db.questionDao(),
                preferencesRepository = prefs,
                soundEngine = soundEngine,
                llmRouter = llmRouter,
                json = json
            ).apply {
                elapsedRealtimeMsProvider = { fakeElapsedMs }
            }

            try {
                quizVm.loadAttempt(attId)
                awaitCondition { quizVm.uiState.value.attempt?.id == attId }

                // Simulate 35 seconds spent with screen off / app in background
                fakeElapsedMs += 35_000L
                quizVm.syncTimerWithWallClock()
                awaitCondition { quizVm.uiState.value.remainingSeconds == 275 }

                assertEquals("Wall-clock sync must drop remaining from 310 to 275", 275, quizVm.uiState.value.remainingSeconds)
                assertTrue("5-minute gong flag must be persisted", quizVm.uiState.value.attempt?.fiveMinWarningPlayed == true)
                assertEquals("5-minute warning announcement expected", context.getString(R.string.quiz_five_min_warning), quizVm.uiState.value.announcement)

                // Clear announcement and jump forward another 20s -> gong MUST NOT trigger a second time
                quizVm.announceText("Özel mesaj")
                fakeElapsedMs += 20_000L
                quizVm.syncTimerWithWallClock()
                awaitCondition { quizVm.uiState.value.remainingSeconds == 255 }
                assertEquals("5-minute warning must only fire once", "Özel mesaj", quizVm.uiState.value.announcement)

                val savedAttempt = db.attemptDao().getAttemptById(attId)
                assertTrue("DB must retain fiveMinWarningPlayed = true", savedAttempt?.fiveMinWarningPlayed == true)
                assertEquals(255, savedAttempt?.remainingSeconds)
            } finally {
                quizVm.viewModelScope.cancel()
                soundEngine.stopAll()
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun databaseMigration1To2_preservesExistingDataAndChunkedQueryHandlesOver1000Questions() = runBlocking {
        val dbName = "migration_test_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        // 1. Create a real v1 SQLite database using pre-migration schema (without new composite indexes)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `books` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `bookType` TEXT NOT NULL, `sourceFormat` TEXT NOT NULL, `totalPages` INTEGER NOT NULL, `totalQuestions` INTEGER NOT NULL, `hasAnswerKey` INTEGER NOT NULL, `isSample` INTEGER NOT NULL, `averageConfidence` REAL NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `sections` (`id` TEXT NOT NULL, `bookId` TEXT NOT NULL, `parentSectionId` TEXT, `type` TEXT NOT NULL, `subjectName` TEXT NOT NULL, `title` TEXT NOT NULL, `orderIndex` INTEGER NOT NULL, `studyContentDisplay` TEXT NOT NULL, `studyContentSpoken` TEXT NOT NULL, `hasAnswerKey` INTEGER NOT NULL, `questionCount` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sections_bookId` ON `sections` (`bookId`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sections_parentSectionId` ON `sections` (`parentSectionId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `questions` (`id` TEXT NOT NULL, `bookId` TEXT NOT NULL, `sectionId` TEXT NOT NULL, `questionNumber` INTEGER NOT NULL, `displayText` TEXT NOT NULL, `spokenText` TEXT NOT NULL, `sharedPassageText` TEXT, `sharedPassageSpoken` TEXT, `questionStemOnlySpoken` TEXT NOT NULL, `optionsJson` TEXT NOT NULL, `correctOptionIndex` INTEGER, `hasVisualFigure` INTEGER NOT NULL, `croppedFigurePath` TEXT, `visualDescriptionCache` TEXT, `aiExplanationCache` TEXT, `isNegativeStem` INTEGER NOT NULL, `isFavorite` INTEGER NOT NULL, `userNote` TEXT NOT NULL, `parseConfidence` REAL NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`sectionId`) REFERENCES `sections`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_questions_bookId` ON `questions` (`bookId`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_questions_sectionId` ON `questions` (`sectionId`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_questions_isFavorite` ON `questions` (`isFavorite`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `attempts` (`id` TEXT NOT NULL, `bookId` TEXT NOT NULL, `sectionId` TEXT NOT NULL, `title` TEXT NOT NULL, `isCustomGenerated` INTEGER NOT NULL, `customQuestionIdsJson` TEXT, `status` TEXT NOT NULL, `currentQuestionIndex` INTEGER NOT NULL, `totalQuestions` INTEGER NOT NULL, `correctCount` INTEGER NOT NULL, `wrongCount` INTEGER NOT NULL, `blankCount` INTEGER NOT NULL, `netScore` REAL NOT NULL, `targetExam` TEXT NOT NULL, `studyMode` TEXT NOT NULL, `timeLimitSeconds` INTEGER NOT NULL, `remainingSeconds` INTEGER NOT NULL, `fiveMinWarningPlayed` INTEGER NOT NULL, `startedAt` INTEGER NOT NULL, `completedAt` INTEGER, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_attempts_bookId` ON `attempts` (`bookId`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_attempts_sectionId` ON `attempts` (`sectionId`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_attempts_status` ON `attempts` (`status`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `answers` (`attemptId` TEXT NOT NULL, `questionId` TEXT NOT NULL, `questionOrder` INTEGER NOT NULL, `selectedOptionIndex` INTEGER, `isFlagged` INTEGER NOT NULL, `isCorrect` INTEGER, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`attemptId`, `questionId`), FOREIGN KEY(`attemptId`) REFERENCES `attempts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_answers_attemptId` ON `answers` (`attemptId`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_answers_questionId` ON `answers` (`questionId`)")

                        // Seed user data that MUST survive migration to v2
                        db.execSQL("INSERT INTO books VALUES ('b1','Eski Kitap','QUESTION_BANK','PDF',10,1,1,0,1.0,100,200)")
                        db.execSQL("INSERT INTO sections VALUES ('s1','b1',NULL,'TEST','Türkçe','Test 1',0,'','',1,1)")
                        db.execSQL("INSERT INTO questions VALUES ('q1','b1','s1',1,'Korunan soru','Korunan soru',NULL,NULL,'Korunan soru','[]',0,0,NULL,NULL,NULL,0,1,'önemli not',1.0)")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )
        helper.writableDatabase.close()
        helper.close()

        // 2. Open with Room v2 + explicit non-destructive MIGRATION_1_2
        val migratedDb = Room.databaseBuilder(context, EngelsizDatabase::class.java, dbName)
            .addMigrations(*EngelsizDatabaseMigrations.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val preservedBook = migratedDb.bookDao().getBookById("b1")
            assertNotNull("Migration 1->2 must preserve existing books", preservedBook)
            assertEquals("Eski Kitap", preservedBook?.title)
            val preservedQ = migratedDb.questionDao().getQuestionById("q1")
            assertEquals("önemli not", preservedQ?.userNote)

            // Verify new composite indexes exist in sqlite_master
            val cursor = migratedDb.openHelper.readableDatabase.query("SELECT name FROM sqlite_master WHERE type='index'")
            val indexNames = mutableSetOf<String>()
            cursor.use {
                while (it.moveToNext()) indexNames.add(it.getString(0))
            }
            assertTrue(indexNames.contains("index_books_isSample_updatedAt"))
            assertTrue(indexNames.contains("index_sections_bookId_orderIndex"))
            assertTrue(indexNames.contains("index_questions_sectionId_questionNumber"))
            assertTrue(indexNames.contains("index_questions_bookId_questionNumber"))
            assertTrue(indexNames.contains("index_attempts_updatedAt"))
            assertTrue(indexNames.contains("index_attempts_sectionId_isCustomGenerated_updatedAt"))
            assertTrue(indexNames.contains("index_answers_attemptId_questionOrder"))
            assertTrue(indexNames.contains("index_answers_isCorrect_questionId"))

            // 3. Insert 1,050 questions and verify chunked query bypasses SQLite 999 bind limit
            val bulkQuestions = (2..1051).map { num ->
                QuestionEntity(
                    id = "bulk_q_$num",
                    bookId = "b1",
                    sectionId = "s1",
                    questionNumber = num,
                    displayText = "Soru $num",
                    spokenText = "Soru $num",
                    optionsJson = "[]"
                )
            }
            migratedDb.questionDao().insertQuestions(bulkQuestions)
            val allIds = bulkQuestions.map { it.id }
            val fetched = migratedDb.questionDao().getQuestionsByIdsChunked(allIds)
            assertEquals("Chunked query must safely return all 1,050 questions", 1050, fetched.size)
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun audioAndTtsLifecycle_releaseResourcesOnPauseStopAndClear() {
        val soundEngine = AccessibilitySoundEngine(context)
        soundEngine.playOptionClick(true)
        soundEngine.playCorrectChime(true)
        soundEngine.playWrongAlert(true)
        soundEngine.playFiveMinuteGong(true)
        soundEngine.stopAll()

        val ttsPlayer = StudyTtsPlayer(context)
        val db = Room.inMemoryDatabaseBuilder(context, EngelsizDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val prefs = UserPreferencesRepository(context)
            val vm = StudyReaderViewModel(db.sectionDao(), prefs, ttsPlayer)
            vm.onLifecyclePaused()
            vm.onAccessibilityFocusMoved()
            vm.stop()
            ttsPlayer.shutdown()
            assertFalse(ttsPlayer.state.value.isPlaying)
            assertFalse(ttsPlayer.state.value.isPaused)
            assertEquals(0, ttsPlayer.state.value.currentChunkIndex)
        } finally {
            db.close()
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
        assertTrue("Timed out waiting for async condition", condition())
    }
}
