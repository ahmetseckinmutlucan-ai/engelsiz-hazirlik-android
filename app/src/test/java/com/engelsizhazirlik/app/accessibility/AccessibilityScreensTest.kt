package com.engelsizhazirlik.app.accessibility

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.engelsizhazirlik.app.audio.StudyTtsState
import com.engelsizhazirlik.app.data.local.AnswerEntity
import com.engelsizhazirlik.app.data.local.AttemptEntity
import com.engelsizhazirlik.app.data.local.BookEntity
import com.engelsizhazirlik.app.data.local.QuestionEntity
import com.engelsizhazirlik.app.data.local.SectionEntity
import com.engelsizhazirlik.app.domain.model.AttemptStatus
import com.engelsizhazirlik.app.domain.model.AuthUser
import com.engelsizhazirlik.app.domain.model.BookType
import com.engelsizhazirlik.app.domain.model.QuestionOption
import com.engelsizhazirlik.app.domain.model.SectionType
import com.engelsizhazirlik.app.domain.model.TargetExam
import com.engelsizhazirlik.app.domain.model.TopicStat
import com.engelsizhazirlik.app.domain.model.UserSettings
import com.engelsizhazirlik.app.ui.screens.library.BookDetailScreenContent
import com.engelsizhazirlik.app.ui.screens.library.BookDetailUiState
import com.engelsizhazirlik.app.ui.screens.library.LibraryScreenContent
import com.engelsizhazirlik.app.ui.screens.library.LibraryUiState
import com.engelsizhazirlik.app.ui.screens.onboarding.OnboardingScreenContent
import com.engelsizhazirlik.app.ui.screens.onboarding.OnboardingUiState
import com.engelsizhazirlik.app.ui.screens.quiz.QuestionMapDialog
import com.engelsizhazirlik.app.ui.screens.quiz.QuestionMapItemUi
import com.engelsizhazirlik.app.ui.screens.quiz.QuizScreenContent
import com.engelsizhazirlik.app.ui.screens.quiz.QuizUiState
import com.engelsizhazirlik.app.ui.screens.result.ResultScreenContent
import com.engelsizhazirlik.app.ui.screens.result.ResultUiState
import com.engelsizhazirlik.app.ui.screens.result.WrongQuestionReviewItem
import com.engelsizhazirlik.app.ui.screens.result.WrongReviewScreenContent
import com.engelsizhazirlik.app.ui.screens.settings.SettingsScreenContent
import com.engelsizhazirlik.app.ui.screens.settings.SettingsUiState
import com.engelsizhazirlik.app.ui.screens.stats.StatsScreenContent
import com.engelsizhazirlik.app.ui.screens.stats.StatsUiState
import com.engelsizhazirlik.app.ui.screens.study.StudyReaderScreenContent
import com.engelsizhazirlik.app.ui.theme.EngelsizHazirlikTheme
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class AccessibilityScreensTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val json = Json { encodeDefaults = true }

    @Test
    fun onboardingScreenPassesAccessibilityAuditAndErrorSemantics() {
        composeRule.setContent {
            EngelsizHazirlikTheme {
                OnboardingScreenContent(
                    state = OnboardingUiState(
                        showEmailDialog = false,
                        emailError = null
                    ),
                    isCloudAvailable = false,
                    onContinueAsGuest = {},
                    onGoogleSignIn = {},
                    onAppleSignIn = {},
                    onOpenEmailDialog = {},
                    onDismissEmailDialog = {},
                    onEmailChange = {},
                    onPasswordChange = {},
                    onSubmitSignIn = {},
                    onSubmitRegister = {}
                )
            }
        }
        auditEntireTree(composeRule, expectedPaneTitle = "Hoş geldiniz ve giriş ekranı", expectHeading = true)
    }

    @Test
    fun onboardingEmailDialogExposesFormErrorSemantics() {
        composeRule.setContent {
            EngelsizHazirlikTheme {
                OnboardingScreenContent(
                    state = OnboardingUiState(
                        showEmailDialog = true,
                        emailInput = "gecersiz",
                        emailError = "Lütfen geçerli bir e-posta adresi girin."
                    ),
                    isCloudAvailable = false,
                    onContinueAsGuest = {},
                    onGoogleSignIn = {},
                    onAppleSignIn = {},
                    onOpenEmailDialog = {},
                    onDismissEmailDialog = {},
                    onEmailChange = {},
                    onPasswordChange = {},
                    onSubmitSignIn = {},
                    onSubmitRegister = {}
                )
            }
        }
        val nodes = collectAllNodes(composeRule)
        assertTrue(
            "Expected SemanticsProperties.Error on invalid email field",
            nodes.any { it.config.getOrNull(SemanticsProperties.Error)?.contains("e-posta") == true }
        )
    }

    @Test
    fun libraryScreenPassesAuditWithCollectionInfoAndCustomActions() {
        val sampleBook = BookEntity(
            id = "b1",
            title = "Örnek Tanıtım Testi",
            bookType = BookType.HYBRID_STUDY_TEST.name,
            totalQuestions = 5,
            hasAnswerKey = true,
            isSample = true
        )
        composeRule.setContent {
            EngelsizHazirlikTheme {
                LibraryScreenContent(
                    state = LibraryUiState(books = listOf(sampleBook), favoriteCount = 2, wrongCount = 1),
                    bottomBar = {},
                    onAddBookClick = {},
                    onOpenBook = {},
                    onRenameBook = { _, _ -> },
                    onDeleteBook = {},
                    onApplyAnswerKey = { _, _ -> true },
                    onCreateWrongMix = {},
                    onOpenFavorites = {}
                )
            }
        }
        auditEntireTree(composeRule, expectedPaneTitle = "Kitaplığım ekranı", expectHeading = true)
        val nodes = collectAllNodes(composeRule)
        assertTrue("Expected collectionInfo on library list", nodes.any { it.config.getOrNull(SemanticsProperties.CollectionInfo) != null })
        assertTrue("Expected collectionItemInfo on book card", nodes.any { it.config.getOrNull(SemanticsProperties.CollectionItemInfo) != null })
        assertTrue("Expected customActions on book card", nodes.any { !it.config.getOrNull(SemanticsActions.CustomActions).isNullOrEmpty() })
    }

    @Test
    fun bookDetailAndStudyReaderPassAccessibilityAudit() {
        val book = BookEntity(id = "b1", title = "Matematik Soru Bankası", totalQuestions = 20, hasAnswerKey = false)
        val studySec = SectionEntity(
            id = "s_study",
            bookId = "b1",
            type = SectionType.STUDY_NOTE.name,
            title = "Üslü Sayılar Özeti",
            studyContentDisplay = "Konu Özeti\n\nBir x² ifadesi x kare olarak okunur.",
            studyContentSpoken = "Konu Özeti\n\nBir x kare ifadesi x kare olarak okunur."
        )
        val testSec = SectionEntity(
            id = "s_test",
            bookId = "b1",
            type = SectionType.TEST.name,
            title = "Test 1",
            questionCount = 20,
            hasAnswerKey = false
        )
        composeRule.setContent {
            EngelsizHazirlikTheme {
                BookDetailScreenContent(
                    state = BookDetailUiState(book = book, sections = listOf(studySec, testSec)),
                    onNavigateBack = {},
                    onOpenStudyNote = {},
                    onStartSectionAttempt = { _, _ -> },
                    onRenameSection = { _, _ -> },
                    onResetSection = {},
                    onApplyAnswerKeyToSection = { _, _ -> true },
                    onApplyAnswerKeyToBook = { true },
                    onCreateWrongMix = {}
                )
            }
        }
        auditEntireTree(composeRule, expectedPaneTitle = "Kitap içeriği ekranı", expectHeading = true)
    }

    @Test
    fun studyReaderScreenPassesAccessibilityAudit() {
        val studySec = SectionEntity(
            id = "s_study",
            bookId = "b1",
            type = SectionType.STUDY_NOTE.name,
            title = "Kısa Konu Özeti",
            studyContentDisplay = "Başlık\n\nİkinci paragraf burada yer alır.",
            studyContentSpoken = "Başlık\n\nİkinci paragraf burada yer alır."
        )
        composeRule.setContent {
            EngelsizHazirlikTheme {
                StudyReaderScreenContent(
                    section = studySec,
                    ttsState = StudyTtsState(isReady = true),
                    onNavigateBack = {},
                    onPlayFromBeginning = {},
                    onPause = {},
                    onResume = {},
                    onStop = {},
                    onDecreaseSpeed = {},
                    onIncreaseSpeed = {},
                    onFocusChanged = {}
                )
            }
        }
        auditEntireTree(composeRule, expectedPaneTitle = "Konu anlatımı okuyucusu", expectHeading = true)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun quizScreenPassesFullSemanticsSilentTimerCustomActionsAndKeyboardShortcuts() {
        val options = listOf(
            QuestionOption("A", "x = 1", "x eşittir 1"),
            QuestionOption("B", "x = 2", "x eşittir 2"),
            QuestionOption("C", "x = 3", "x eşittir 3"),
            QuestionOption("D", "x = 4", "x eşittir 4")
        )
        val q = QuestionEntity(
            id = "q1",
            bookId = "b1",
            sectionId = "t1",
            questionNumber = 1,
            displayText = "P(x) = x² - 4x + 3 polinomunda x = 2 için sonuç kaçtır?",
            spokenText = "P x eşittir x kare eksi 4 x artı 3 polinomunda x eşittir 2 için sonuç kaçtır?",
            sharedPassageText = "1. ve 2. soruları buna göre cevaplayınız.",
            sharedPassageSpoken = "1. ve 2. soruları buna göre cevaplayınız.",
            questionStemOnlySpoken = "x eşittir 2 için sonuç kaçtır?",
            optionsJson = json.encodeToString(options),
            correctOptionIndex = 2
        )
        val state = QuizUiState(
            attempt = AttemptEntity(
                id = "a1",
                bookId = "b1",
                sectionId = "t1",
                title = "Tanıtım Testi",
                totalQuestions = 2,
                timeLimitSeconds = 1200,
                remainingSeconds = 1122
            ),
            questions = listOf(q, q.copy(id = "q2", questionNumber = 2)),
            answersByQuestionId = emptyMap(),
            optionsByQuestionId = mapOf("q1" to options, "q2" to options),
            currentIndex = 0,
            remainingSeconds = 1122,
            hasTimer = true,
            settings = UserSettings()
        )

        var selectedByKey = -1
        var movedNext = false
        var toggledFlag = false

        composeRule.setContent {
            EngelsizHazirlikTheme {
                QuizScreenContent(
                    state = state,
                    onSelectOption = { selectedByKey = it },
                    onPrevQuestion = {},
                    onNextQuestion = { movedNext = true },
                    onJumpToQuestion = {},
                    onJumpToFirstBlank = {},
                    onToggleFlag = { toggledFlag = true },
                    onToggleFavorite = {},
                    onSaveNote = {},
                    onDescribeFigure = {},
                    onAnnounce = {},
                    onFinishAttempt = {},
                    onConfirmExit = {}
                )
            }
        }

        auditEntireTree(composeRule, expectedPaneTitle = "Test çözme ekranı", expectHeading = true)

        val nodes = collectAllNodes(composeRule)

        // 1. Countdown timer MUST NOT use liveRegion!
        val timerNode = nodes.firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.Text)
                ?.any { it.text.contains("Kalan süre:") } == true
        }
        assertNotNull("Expected countdown timer node", timerNode)
        assertNull(
            "Countdown timer must NEVER have LiveRegion!",
            timerNode?.config?.getOrNull(SemanticsProperties.LiveRegion)
        )

        // 2. SpokenText uses SemanticsProperties.Text (NOT contentDescription)
        val questionSpokenNode = nodes.firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.Text)
                ?.any { it.text.contains("x kare") } == true
        }
        assertNotNull("Expected spokenText in SemanticsProperties.Text", questionSpokenNode)
        assertNull(
            "spokenText must NOT replace text with contentDescription",
            questionSpokenNode?.config?.getOrNull(SemanticsProperties.ContentDescription)
        )

        // 3. Verify all 8 TalkBack custom actions exist
        val allActions = nodes.flatMap { it.config.getOrNull(SemanticsActions.CustomActions).orEmpty() }
            .map { it.label }
            .toSet()
        listOf(
            "Sonraki Soru",
            "Önceki Soru",
            "Soruyu Tekrar Oku",
            "Soru Köküne Atla",
            "Ortak Metni Oku",
            "Soruya Git",
            "Sonra Bak İşaretle",
            "Kalan Süreyi Oku"
        ).forEach { expected ->
            assertTrue("Missing customAction '$expected' in $allActions", expected in allActions)
        }

        // 4. Verify option buttons are >= 56.dp tall and follow top-to-bottom traversal order
        val density = composeRule.density
        val optionNodes = nodes
            .filter { it.config.getOrNull(SemanticsProperties.Role) == Role.RadioButton }
            .sortedBy { it.boundsInRoot.top }
        assertEquals("Expected 4 options", 4, optionNodes.size)
        optionNodes.forEach { opt ->
            val heightDp = with(density) { opt.size.height.toDp() }
            assertTrue("Option height must be >= 56.dp, was $heightDp", heightDp >= 55.5.dp)
        }
        assertTrue(
            "Question spoken text should appear strictly above Option A",
            questionSpokenNode!!.boundsInRoot.top < optionNodes.first().boundsInRoot.top
        )
        val questionTraversal = questionSpokenNode.config.getOrNull(SemanticsProperties.TraversalIndex)
        val optionTraversals = optionNodes.map { it.config.getOrNull(SemanticsProperties.TraversalIndex) }
        assertNotNull("Expected TraversalIndex on question text", questionTraversal)
        assertTrue("Expected TraversalIndex on all options", optionTraversals.all { it != null })
        assertTrue(
            "Expected question TraversalIndex < Option A TraversalIndex",
            questionTraversal!! < optionTraversals.first()!!
        )
        for (i in 0 until optionNodes.lastIndex) {
            assertTrue(
                "Options should follow strictly increasing top position",
                optionNodes[i].boundsInRoot.top < optionNodes[i + 1].boundsInRoot.top
            )
            assertTrue(
                "Options should follow strictly increasing TraversalIndex",
                optionTraversals[i]!! < optionTraversals[i + 1]!!
            )
        }

        // 5. Hardware keyboard / Braille shortcuts
        composeRule.onRoot().performKeyInput {
            pressKey(Key.C)
            pressKey(Key.DirectionRight)
            pressKey(Key.F)
        }
        assertEquals("Key.C should select option index 2", 2, selectedByKey)
        assertTrue("Right arrow should advance question", movedNext)
        assertTrue("Key.F should toggle flag", toggledFlag)
    }

    @Test
    fun questionMapDialogPassesAccessibilityAudit() {
        composeRule.setContent {
            EngelsizHazirlikTheme {
                QuestionMapDialog(
                    items = listOf(
                        QuestionMapItemUi(0, 1, null, false),
                        QuestionMapItemUi(1, 2, "C", false),
                        QuestionMapItemUi(2, 3, null, true)
                    ),
                    onSelectQuestion = {},
                    onDismiss = {}
                )
            }
        }
        auditEntireTree(composeRule, expectedPaneTitle = "Soruya git soru haritası penceresi", expectHeading = true)
    }

    @Test
    fun resultAndWrongReviewScreensPassAccessibilityAudit() {
        val options = listOf(QuestionOption("A", "1", "1"), QuestionOption("B", "2", "2"))
        val q = QuestionEntity(
            id = "q1",
            bookId = "b1",
            sectionId = "t1",
            questionNumber = 1,
            displayText = "Örnek soru?",
            spokenText = "Örnek soru?",
            optionsJson = json.encodeToString(options),
            correctOptionIndex = 1
        )
        val resultState = ResultUiState(
            attempt = AttemptEntity(
                id = "a1",
                bookId = "b1",
                sectionId = "t1",
                title = "Deneme 1",
                status = AttemptStatus.COMPLETED.name,
                correctCount = 16,
                wrongCount = 3,
                blankCount = 1,
                netScore = 15.25
            ),
            targetExam = TargetExam.EKPSS,
            netFormatted = "15,25",
            wrongItems = listOf(WrongQuestionReviewItem(q, options, 0, 1)),
            hasAiKey = true
        )

        composeRule.setContent {
            EngelsizHazirlikTheme {
                ResultScreenContent(
                    state = resultState,
                    onOpenWrongReview = {},
                    onRetryTest = {},
                    onBackToLibrary = {}
                )
            }
        }
        auditEntireTree(composeRule, expectedPaneTitle = "Test sonucu ekranı", expectHeading = true)
    }

    @Test
    fun resultScreenWithoutAnswerKeyShowsTurkishNotice() {
        val resultState = ResultUiState(
            attempt = AttemptEntity(
                id = "a_nokey",
                bookId = "b_nokey",
                sectionId = "t_nokey",
                title = "Anahtarsız Test",
                status = AttemptStatus.COMPLETED.name,
                correctCount = 0,
                wrongCount = 0,
                blankCount = 0,
                netScore = 0.0
            ),
            targetExam = TargetExam.EKPSS,
            netFormatted = "0",
            hasAnswerKey = false,
            wrongItems = emptyList()
        )
        composeRule.setContent {
            EngelsizHazirlikTheme {
                ResultScreenContent(
                    state = resultState,
                    onOpenWrongReview = {},
                    onRetryTest = {},
                    onBackToLibrary = {}
                )
            }
        }
        auditEntireTree(composeRule, expectedPaneTitle = "Test sonucu ekranı", expectHeading = true)
        composeRule.onNodeWithText("cevap anahtarı bulunmadığı", substring = true).assertIsDisplayed()
    }

    @Test
    fun wrongReviewScreenPassesAccessibilityAudit() {
        val options = listOf(QuestionOption("A", "1", "1"), QuestionOption("B", "2", "2"))
        val q = QuestionEntity(
            id = "q1",
            bookId = "b1",
            sectionId = "t1",
            questionNumber = 1,
            displayText = "Örnek yanlış soru?",
            spokenText = "Örnek yanlış soru?",
            optionsJson = json.encodeToString(options),
            correctOptionIndex = 1
        )
        val resultState = ResultUiState(
            attempt = AttemptEntity(
                id = "a1",
                bookId = "b1",
                sectionId = "t1",
                title = "Deneme 1",
                status = AttemptStatus.COMPLETED.name,
                correctCount = 1,
                wrongCount = 1,
                blankCount = 0,
                netScore = 0.75
            ),
            targetExam = TargetExam.EKPSS,
            netFormatted = "0,75",
            wrongItems = listOf(WrongQuestionReviewItem(q, options, 0, 1)),
            hasAiKey = true
        )

        composeRule.setContent {
            EngelsizHazirlikTheme {
                WrongReviewScreenContent(
                    state = resultState,
                    onNavigateBack = {},
                    onPrevWrong = {},
                    onNextWrong = {},
                    onExplain = {}
                )
            }
        }
        auditEntireTree(composeRule, expectedPaneTitle = "Yanlış soruları inceleme ekranı", expectHeading = true)
    }

    @Test
    fun statsScreenPassesAccessibilityAudit() {
        composeRule.setContent {
            EngelsizHazirlikTheme {
                StatsScreenContent(
                    state = StatsUiState(
                        completedAttempts = 2,
                        totalCorrect = 20,
                        totalWrong = 4,
                        totalBlank = 1,
                        favoriteCount = 3,
                        topicStats = listOf(
                            TopicStat("s1", "b1", "Üslü İfadeler", 8, 2, 0)
                        )
                    ),
                    bottomBar = {},
                    onStartWeakestTopic = {},
                    onStartFavorites = {}
                )
            }
        }
        auditEntireTree(composeRule, expectedPaneTitle = "İstatistiklerim ve zayıf konular ekranı", expectHeading = true)
    }

    @Test
    fun settingsScreenPassesSingleFocusSwitchRowAndErrorAudit() {
        composeRule.setContent {
            EngelsizHazirlikTheme {
                SettingsScreenContent(
                    state = SettingsUiState(
                        settings = UserSettings(timeTrackingEnabled = true),
                        user = AuthUser("local_guest", null, "Yerel Misafir", true),
                        apiKeyError = "Lütfen geçerli bir API anahtarı girin."
                    ),
                    bottomBar = {},
                    onSelectExam = {},
                    onSelectStudyMode = {},
                    onSelectAutoAdvance = {},
                    onToggleTimeTracking = {},
                    onSelectTheme = {},
                    onChangeFontScale = {},
                    onToggleCwSound = {},
                    onToggleGong = {},
                    onToggleClickSound = {},
                    onToggleHaptic = {},
                    onSelectMathStyle = {},
                    onToggleNegativeHighlight = {},
                    onSelectProvider = {},
                    onApiKeyChanged = {},
                    onSaveApiKey = {},
                    onTestApiKey = {},
                    onClearApiKey = {},
                    onOpenSignIn = {},
                    onSignOut = {},
                    onSyncNow = {},
                    onExportBackup = {},
                    onImportBackup = {},
                    onDeleteAccountConfirmed = {}
                )
            }
        }
        auditEntireTree(composeRule, expectedPaneTitle = "Ayarlar ekranı", expectHeading = true)

        val nodes = collectAllNodes(composeRule)
        val switchNodes = nodes.filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Switch }
        assertTrue("Expected at least one single-focus Switch row visible", switchNodes.isNotEmpty())
        switchNodes.forEach { sw ->
            val stateDesc = sw.config.getOrNull(SemanticsProperties.StateDescription)
            assertTrue("Switch row must declare Açık/Kapalı stateDescription", stateDesc == "Açık" || stateDesc == "Kapalı")
            // Ensure inner Switch has zero redundant focusable Role.Switch children
            assertTrue(
                "AccessibleSwitchRow must not expose inner focusable Switch node",
                sw.children.none { it.config.getOrNull(SemanticsProperties.Role) == Role.Switch }
            )
        }

        // Scroll down to AI API key & Account sections and audit them too
        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(14)
        auditEntireTree(composeRule, expectedPaneTitle = "Ayarlar ekranı", expectHeading = true)
        val bottomNodes = collectAllNodes(composeRule)
        assertTrue(
            "Expected SemanticsProperties.Error on API key field",
            bottomNodes.any { it.config.getOrNull(SemanticsProperties.Error)?.contains("API anahtarı") == true }
        )
    }

    @Test
    fun quizScreen_displaysStrictlyOneActiveQuestionAtATimeAndNavigatesPrevNext() {
        val opts = listOf(
            QuestionOption("A", "Seçenek A", "Seçenek A"),
            QuestionOption("B", "Seçenek B", "Seçenek B"),
            QuestionOption("C", "Seçenek C", "Seçenek C"),
            QuestionOption("D", "Seçenek D", "Seçenek D")
        )
        val q1 = QuestionEntity(
            id = "q_single_1",
            bookId = "b1",
            sectionId = "s1",
            questionNumber = 1,
            displayText = "BİRİNCİ_BENZERSİZ_SORU_METNİ",
            spokenText = "BİRİNCİ_BENZERSİZ_SORU_METNİ",
            optionsJson = json.encodeToString(opts),
            correctOptionIndex = 0
        )
        val q2 = q1.copy(
            id = "q_single_2",
            questionNumber = 2,
            displayText = "İKİNCİ_BENZERSİZ_SORU_METNİ",
            spokenText = "İKİNCİ_BENZERSİZ_SORU_METNİ"
        )
        val q3 = q1.copy(
            id = "q_single_3",
            questionNumber = 3,
            displayText = "ÜÇÜNCÜ_BENZERSİZ_SORU_METNİ",
            spokenText = "ÜÇÜNCÜ_BENZERSİZ_SORU_METNİ"
        )
        val indexState = androidx.compose.runtime.mutableIntStateOf(0)
        composeRule.setContent {
            EngelsizHazirlikTheme {
                QuizScreenContent(
                    state = QuizUiState(
                        attempt = AttemptEntity(
                            id = "a_single",
                            bookId = "b1",
                            sectionId = "s1",
                            title = "Genel Yetenek",
                            totalQuestions = 3
                        ),
                        questions = listOf(q1, q2, q3),
                        answersByQuestionId = emptyMap(),
                        optionsByQuestionId = mapOf(q1.id to opts, q2.id to opts, q3.id to opts),
                        currentIndex = indexState.intValue
                    ),
                    onSelectOption = {},
                    onPrevQuestion = { if (indexState.intValue > 0) indexState.intValue-- },
                    onNextQuestion = { if (indexState.intValue < 2) indexState.intValue++ },
                    onJumpToQuestion = { indexState.intValue = it },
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

        // At Soru 1 / 3 -> ONLY Q1 is visible in the entire semantics tree
        composeRule.onAllNodesWithText("BİRİNCİ_BENZERSİZ_SORU_METNİ", substring = true).fetchSemanticsNodes().let {
            assertEquals("Only Q1 must be visible at index 0", 1, it.size)
        }
        assertEquals(0, composeRule.onAllNodesWithText("İKİNCİ_BENZERSİZ_SORU_METNİ", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("ÜÇÜNCÜ_BENZERSİZ_SORU_METNİ", substring = true).fetchSemanticsNodes().size)

        // Tap "Sonraki Soru" -> ONLY Q2 is visible
        composeRule.onNodeWithText("Sonraki Soru").assertIsDisplayed()
        composeRule.onNode(hasText("Sonraki Soru")).fetchSemanticsNode().let { node ->
            node.config[SemanticsActions.OnClick].action?.invoke()
        }
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithText("BİRİNCİ_BENZERSİZ_SORU_METNİ", substring = true).fetchSemanticsNodes().size)
        assertEquals(1, composeRule.onAllNodesWithText("İKİNCİ_BENZERSİZ_SORU_METNİ", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("ÜÇÜNCÜ_BENZERSİZ_SORU_METNİ", substring = true).fetchSemanticsNodes().size)

        // Tap "Önceki Soru" -> ONLY Q1 is visible again
        composeRule.onNode(hasText("Önceki Soru")).fetchSemanticsNode().let { node ->
            node.config[SemanticsActions.OnClick].action?.invoke()
        }
        composeRule.waitForIdle()
        assertEquals(1, composeRule.onAllNodesWithText("BİRİNCİ_BENZERSİZ_SORU_METNİ", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("İKİNCİ_BENZERSİZ_SORU_METNİ", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun importReportDialogPassesAccessibilityAudit() {
        composeRule.setContent {
            EngelsizHazirlikTheme {
                com.engelsizhazirlik.app.ui.screens.library.ImportReportDialog(
                    report = com.engelsizhazirlik.app.domain.model.ImportSummaryReport(
                        bookId = "b_rep",
                        bookTitle = "EKPSS 2026 Deneme",
                        totalPagesScanned = 12,
                        ocrPagesCount = 3,
                        methodUsed = "Google Gemini (gemini-3.8-flash • Multimodal PDF)",
                        sections = listOf(
                            com.engelsizhazirlik.app.domain.model.ImportSectionSummary("Genel Yetenek", SectionType.EXAM.name, 30),
                            com.engelsizhazirlik.app.domain.model.ImportSectionSummary("Genel Kültür", SectionType.EXAM.name, 30)
                        ),
                        totalQuestions = 60,
                        answerKeyStatus = "Tümü eşleşti (60 soru)",
                        warningMessage = null
                    ),
                    onOpenBook = {},
                    onDismiss = {}
                )
            }
        }
        auditEntireTree(composeRule, expectedPaneTitle = "Kitap ayrıştırma özet raporu penceresi", expectHeading = true)
    }

    private fun collectAllNodes(rule: ComposeContentTestRule): List<SemanticsNode> {
        val result = mutableListOf<SemanticsNode>()
        fun walk(node: SemanticsNode) {
            result.add(node)
            node.children.forEach { walk(it) }
        }
        rule.onAllNodes(isRoot(), useUnmergedTree = false)
            .fetchSemanticsNodes(atLeastOneRootRequired = true)
            .forEach { walk(it) }
        return result
    }

    private fun auditEntireTree(
        rule: ComposeContentTestRule,
        expectedPaneTitle: String,
        expectHeading: Boolean
    ) {
        val density: Density = rule.density
        val nodes = collectAllNodes(rule)

        // 1. Pane title
        assertTrue(
            "Expected paneTitle '$expectedPaneTitle'",
            nodes.any { it.config.getOrNull(SemanticsProperties.PaneTitle) == expectedPaneTitle }
        )

        // 2. Heading present
        if (expectHeading) {
            assertTrue(
                "Expected at least one heading() node",
                nodes.any { it.config.contains(SemanticsProperties.Heading) }
            )
        }

        // 3. No empty string contentDescription anywhere
        val unmergedNodes = mutableListOf<SemanticsNode>()
        fun walkUnmerged(n: SemanticsNode) {
            unmergedNodes.add(n)
            n.children.forEach { walkUnmerged(it) }
        }
        rule.onAllNodes(isRoot(), useUnmergedTree = true)
            .fetchSemanticsNodes(atLeastOneRootRequired = true)
            .forEach { walkUnmerged(it) }
        unmergedNodes.forEach { node ->
            val cd = node.config.getOrNull(SemanticsProperties.ContentDescription)
            if (cd != null) {
                assertFalse("Empty contentDescription is forbidden on node ${node.id}", cd.any { it.isEmpty() })
            }
        }

        // 4. Every interactive node >= 48dp × 48dp AND clickable nodes have non-blank onClickLabel
        nodes.forEach { node ->
            val onClickAction = node.config.getOrNull(SemanticsActions.OnClick)
            val isToggleable = node.config.contains(SemanticsProperties.ToggleableState)
            val isSelectable = node.config.contains(SemanticsProperties.Selected)
            if (onClickAction != null || isToggleable || isSelectable) {
                val widthDp = with(density) { node.size.width.toDp() }
                val heightDp = with(density) { node.size.height.toDp() }
                assertTrue(
                    "Interactive node width < 48dp ($widthDp × $heightDp) label=${onClickAction?.label}",
                    widthDp >= 47.5.dp
                )
                assertTrue(
                    "Interactive node height < 48dp ($widthDp × $heightDp) label=${onClickAction?.label}",
                    heightDp >= 47.5.dp
                )
            }
            if (onClickAction != null) {
                val isTextField = node.config.contains(SemanticsProperties.EditableText)
                if (!isTextField) {
                    assertTrue(
                        "Clickable node missing non-blank Turkish onClickLabel (text=${node.config.getOrNull(SemanticsProperties.Text)})",
                        !onClickAction.label.isNullOrBlank()
                    )
                }
            }
        }
    }
}
