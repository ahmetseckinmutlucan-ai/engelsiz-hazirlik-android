package com.engelsizhazirlik.app.ui.screens.quiz

import android.content.Context
import android.os.SystemClock
import android.view.View
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.engelsizhazirlik.app.R
import com.engelsizhazirlik.app.audio.AccessibilitySoundEngine
import com.engelsizhazirlik.app.data.local.AnswerEntity
import com.engelsizhazirlik.app.data.local.AttemptDao
import com.engelsizhazirlik.app.data.local.AttemptEntity
import com.engelsizhazirlik.app.data.local.QuestionDao
import com.engelsizhazirlik.app.data.local.QuestionEntity
import com.engelsizhazirlik.app.data.preferences.UserPreferencesRepository
import com.engelsizhazirlik.app.data.remote.llm.LlmError
import com.engelsizhazirlik.app.data.remote.llm.LlmRouter
import com.engelsizhazirlik.app.domain.model.AttemptStatus
import com.engelsizhazirlik.app.domain.model.AutoAdvanceMode
import com.engelsizhazirlik.app.domain.model.QuestionOption
import com.engelsizhazirlik.app.domain.model.StudyMode
import com.engelsizhazirlik.app.domain.model.TargetExam
import com.engelsizhazirlik.app.domain.model.UserSettings
import com.engelsizhazirlik.app.domain.usecase.NetScoreCalculator
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

data class QuizUiState(
    val attempt: AttemptEntity? = null,
    val questions: List<QuestionEntity> = emptyList(),
    val answersByQuestionId: Map<String, AnswerEntity> = emptyMap(),
    val optionsByQuestionId: Map<String, List<QuestionOption>> = emptyMap(),
    val currentIndex: Int = 0,
    val remainingSeconds: Int = 0,
    val hasTimer: Boolean = false,
    val settings: UserSettings = UserSettings(),
    val hasAiKey: Boolean = false,
    val announcement: String? = null,
    val announcementIsAssertive: Boolean = false,
    val visualDescriptionLoading: Boolean = false,
    val focusTriggerCounter: Int = 0,
    val finishedAttemptId: String? = null
) {
    val currentQuestion: QuestionEntity? get() = questions.getOrNull(currentIndex)
    val currentOptions: List<QuestionOption>
        get() = currentQuestion?.let { optionsByQuestionId[it.id] }.orEmpty()
    val currentAnswer: AnswerEntity?
        get() = currentQuestion?.let { answersByQuestionId[it.id] }
    val blankIndices: List<Int>
        get() = questions.mapIndexedNotNull { idx, q ->
            if (answersByQuestionId[q.id]?.selectedOptionIndex == null) idx else null
        }
    val hasAnyAnswerKey: Boolean
        get() = questions.any { it.correctOptionIndex != null }

    fun buildMapItems(): List<QuestionMapItemUi> = questions.mapIndexed { idx, q ->
        val ans = answersByQuestionId[q.id]
        val opts = optionsByQuestionId[q.id].orEmpty()
        val label = ans?.selectedOptionIndex?.let { opts.getOrNull(it)?.label }
        QuestionMapItemUi(
            index = idx,
            questionNumber = idx + 1,
            selectedOptionLabel = label,
            isFlagged = ans?.isFlagged == true
        )
    }
}

@HiltViewModel
class QuizViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val attemptDao: AttemptDao,
    private val questionDao: QuestionDao,
    private val preferencesRepository: UserPreferencesRepository,
    private val soundEngine: AccessibilitySoundEngine,
    private val llmRouter: LlmRouter,
    private val json: Json
) : ViewModel() {

    private val _uiState = MutableStateFlow(QuizUiState())
    val uiState: StateFlow<QuizUiState> = _uiState.asStateFlow()

    internal var elapsedRealtimeMsProvider: () -> Long = { SystemClock.elapsedRealtime() }

    private var timerJob: Job? = null
    private var autoAdvanceJob: Job? = null
    private var loadedAttemptId: String? = null
    private var timerDeadlineElapsedMs: Long = 0L
    private val fiveMinGongLock = AtomicBoolean(false)

    fun loadAttempt(attemptId: String, forceReload: Boolean = false) {
        if (!forceReload && loadedAttemptId == attemptId && _uiState.value.attempt?.id == attemptId) {
            syncTimerWithWallClock()
            viewModelScope.launch {
                val hasKey = llmRouter.hasConfiguredKey()
                _uiState.value = _uiState.value.copy(hasAiKey = hasKey)
            }
            return
        }

        viewModelScope.launch {
            val attempt = attemptDao.getAttemptById(attemptId) ?: return@launch
            val settings = preferencesRepository.getSettingsOnce()
            val hasKey = llmRouter.hasConfiguredKey()

            val questions = if (attempt.isCustomGenerated && !attempt.customQuestionIdsJson.isNullOrBlank()) {
                val ids = withContext(Dispatchers.Default) {
                    runCatching {
                        json.decodeFromString<List<String>>(attempt.customQuestionIdsJson)
                    }.getOrDefault(emptyList())
                }
                val fetched = questionDao.getQuestionsByIdsChunked(ids).associateBy { it.id }
                ids.mapNotNull { fetched[it] }
            } else {
                questionDao.getQuestionsForSectionOnce(attempt.sectionId)
            }

            val rawAnswers = attemptDao.getAnswersForAttemptOnce(attemptId)
            val (optionsMap, answersMap) = withContext(Dispatchers.Default) {
                val opts = questions.associate { q ->
                    val list = runCatching {
                        json.decodeFromString<List<QuestionOption>>(q.optionsJson)
                    }.getOrDefault(emptyList())
                    q.id to list
                }
                val ans = rawAnswers.associateBy { it.questionId }
                opts to ans
            }

            loadedAttemptId = attemptId
            fiveMinGongLock.set(attempt.fiveMinWarningPlayed)
            _uiState.value = QuizUiState(
                attempt = attempt,
                questions = questions,
                answersByQuestionId = answersMap,
                optionsByQuestionId = optionsMap,
                currentIndex = attempt.currentQuestionIndex.coerceIn(0, (questions.size - 1).coerceAtLeast(0)),
                remainingSeconds = attempt.remainingSeconds,
                hasTimer = attempt.timeLimitSeconds > 0,
                settings = settings,
                hasAiKey = hasKey
            )

            if (attempt.timeLimitSeconds > 0 &&
                attempt.remainingSeconds > 0 &&
                attempt.status == AttemptStatus.IN_PROGRESS.name
            ) {
                startTimer(attempt)
            } else {
                timerDeadlineElapsedMs = 0L
            }
        }
    }

    private fun startTimer(initialAttempt: AttemptEntity) {
        timerJob?.cancel()
        fiveMinGongLock.set(initialAttempt.fiveMinWarningPlayed)
        timerDeadlineElapsedMs = elapsedRealtimeMsProvider() + (initialAttempt.remainingSeconds.coerceAtLeast(0) * 1000L)
        timerJob = viewModelScope.launch {
            while (true) {
                val remainingMs = (timerDeadlineElapsedMs - elapsedRealtimeMsProvider()).coerceAtLeast(0L)
                val sleepMs = (remainingMs % 1000L).let {
                    if (it == 0L) 500L else it.coerceIn(100L, 1000L)
                }
                delay(sleepMs)
                if (!applyWallClockTick()) break
            }
        }
    }

    /**
     * Immediately recomputes remaining time from monotonic elapsedRealtime() so screen-off
     * or brief background pauses never cause timer drift. Triggers the 5-minute gong at most once.
     */
    fun syncTimerWithWallClock() {
        val current = _uiState.value
        val att = current.attempt ?: return
        if (att.timeLimitSeconds <= 0 || timerDeadlineElapsedMs <= 0L) return
        if (att.status != AttemptStatus.IN_PROGRESS.name) return
        viewModelScope.launch {
            applyWallClockTick()
        }
    }

    private suspend fun applyWallClockTick(): Boolean {
        val current = _uiState.value
        val att = current.attempt ?: return false
        if (att.status != AttemptStatus.IN_PROGRESS.name || timerDeadlineElapsedMs <= 0L) return false

        val remainingMs = (timerDeadlineElapsedMs - elapsedRealtimeMsProvider()).coerceAtLeast(0L)
        val nextRemaining = ((remainingMs + 999L) / 1000L).toInt()
        val warningJustFired = nextRemaining in 1..300 && fiveMinGongLock.compareAndSet(false, true)
        val warningPlayed = fiveMinGongLock.get()

        if (warningJustFired) {
            soundEngine.playFiveMinuteGong(current.settings.gongSoundEnabled)
        }

        if (nextRemaining != current.remainingSeconds || warningJustFired) {
            attemptDao.updateTimer(att.id, nextRemaining, warningPlayed)
            _uiState.value = _uiState.value.copy(
                attempt = att.copy(remainingSeconds = nextRemaining, fiveMinWarningPlayed = warningPlayed),
                remainingSeconds = nextRemaining,
                announcement = if (warningJustFired) {
                    context.getString(R.string.quiz_five_min_warning)
                } else {
                    _uiState.value.announcement
                },
                announcementIsAssertive = warningJustFired || _uiState.value.announcementIsAssertive
            )
        }

        if (nextRemaining == 0) {
            finishAttempt()
            return false
        }
        return true
    }

    fun selectOption(optionIndex: Int, view: View?) {
        val state = _uiState.value
        val attempt = state.attempt ?: return
        val question = state.currentQuestion ?: return
        val options = state.currentOptions
        if (optionIndex !in options.indices) return

        val existing = state.answersByQuestionId[question.id]
        val isCorrect = question.correctOptionIndex?.let { it == optionIndex }
        val updatedAnswer = AnswerEntity(
            attemptId = attempt.id,
            questionId = question.id,
            questionOrder = state.currentIndex,
            selectedOptionIndex = optionIndex,
            isFlagged = existing?.isFlagged ?: false,
            isCorrect = isCorrect,
            updatedAt = System.currentTimeMillis()
        )

        viewModelScope.launch {
            attemptDao.upsertAnswer(updatedAnswer)
        }

        val announcementMsg: String?
        val isAssertive: Boolean
        if (state.settings.studyMode == StudyMode.INSTANT_CHECK && question.correctOptionIndex != null) {
            if (isCorrect == true) {
                soundEngine.playCorrectChime(state.settings.correctWrongSoundEnabled)
                soundEngine.triggerHaptic(view, state.settings.hapticEnabled, isWarning = false)
                announcementMsg = context.getString(R.string.quiz_instant_correct)
                isAssertive = false
            } else {
                soundEngine.playWrongAlert(state.settings.correctWrongSoundEnabled)
                soundEngine.triggerHaptic(view, state.settings.hapticEnabled, isWarning = true)
                val correctLabel = options.getOrNull(question.correctOptionIndex)?.label ?: ""
                announcementMsg = context.getString(R.string.quiz_instant_wrong, correctLabel)
                isAssertive = true
            }
        } else {
            soundEngine.playOptionClick(state.settings.optionClickSoundEnabled)
            soundEngine.triggerHaptic(view, state.settings.hapticEnabled, isWarning = false)
            announcementMsg = context.getString(R.string.quiz_option_selected_announcement, options[optionIndex].label)
            isAssertive = false
        }

        val newMap = state.answersByQuestionId.toMutableMap()
        newMap[question.id] = updatedAnswer
        _uiState.value = state.copy(
            answersByQuestionId = newMap,
            announcement = announcementMsg,
            announcementIsAssertive = isAssertive
        )

        if (state.settings.autoAdvanceMode == AutoAdvanceMode.AUTO_NEXT_QUESTION &&
            state.currentIndex < state.questions.lastIndex
        ) {
            autoAdvanceJob?.cancel()
            autoAdvanceJob = viewModelScope.launch {
                delay(650L)
                goToQuestion(state.currentIndex + 1)
            }
        }
    }

    fun toggleFlag() {
        val state = _uiState.value
        val attempt = state.attempt ?: return
        val question = state.currentQuestion ?: return
        val existing = state.answersByQuestionId[question.id]
        val nextFlag = !(existing?.isFlagged ?: false)
        val updated = (existing ?: AnswerEntity(
            attemptId = attempt.id,
            questionId = question.id,
            questionOrder = state.currentIndex
        )).copy(isFlagged = nextFlag, updatedAt = System.currentTimeMillis())

        viewModelScope.launch { attemptDao.upsertAnswer(updated) }
        val newMap = state.answersByQuestionId.toMutableMap().apply { put(question.id, updated) }
        _uiState.value = state.copy(
            answersByQuestionId = newMap,
            announcement = context.getString(
                if (nextFlag) R.string.quiz_flag_added_announcement
                else R.string.quiz_flag_removed_announcement
            ),
            announcementIsAssertive = false
        )
    }

    fun toggleFavorite() {
        val state = _uiState.value
        val question = state.currentQuestion ?: return
        val nextFav = !question.isFavorite
        viewModelScope.launch { questionDao.setFavorite(question.id, nextFav) }
        val updatedQuestions = state.questions.map {
            if (it.id == question.id) it.copy(isFavorite = nextFav) else it
        }
        _uiState.value = state.copy(
            questions = updatedQuestions,
            announcement = context.getString(
                if (nextFav) R.string.quiz_fav_added_announcement
                else R.string.quiz_fav_removed_announcement
            )
        )
    }

    fun saveNote(noteText: String) {
        val state = _uiState.value
        val question = state.currentQuestion ?: return
        val trimmed = noteText.trim()
        viewModelScope.launch { questionDao.updateUserNote(question.id, trimmed) }
        val updatedQuestions = state.questions.map {
            if (it.id == question.id) it.copy(userNote = trimmed) else it
        }
        _uiState.value = state.copy(
            questions = updatedQuestions,
            announcement = context.getString(R.string.quiz_note_saved)
        )
    }

    fun goToQuestion(index: Int) {
        autoAdvanceJob?.cancel()
        val state = _uiState.value
        val attempt = state.attempt ?: return
        val clamped = index.coerceIn(0, (state.questions.size - 1).coerceAtLeast(0))
        viewModelScope.launch { attemptDao.updateCurrentIndex(attempt.id, clamped) }
        _uiState.value = state.copy(
            currentIndex = clamped,
            focusTriggerCounter = state.focusTriggerCounter + 1,
            announcement = context.getString(R.string.quiz_progress, clamped + 1, state.questions.size),
            announcementIsAssertive = false
        )
    }

    fun nextQuestion() {
        val s = _uiState.value
        if (s.currentIndex < s.questions.lastIndex) {
            goToQuestion(s.currentIndex + 1)
        }
    }

    fun prevQuestion() {
        val s = _uiState.value
        if (s.currentIndex > 0) {
            goToQuestion(s.currentIndex - 1)
        }
    }

    fun jumpToFirstBlank() {
        val firstBlank = _uiState.value.blankIndices.firstOrNull() ?: return
        goToQuestion(firstBlank)
    }

    fun announceText(message: String) {
        _uiState.value = _uiState.value.copy(
            announcement = message,
            announcementIsAssertive = false
        )
    }

    fun describeCurrentFigure() {
        val state = _uiState.value
        val question = state.currentQuestion ?: return
        val path = question.croppedFigurePath
        if (path.isNullOrBlank()) {
            announceText(context.getString(R.string.quiz_figure_missing))
            return
        }
        if (!question.visualDescriptionCache.isNullOrBlank()) {
            announceText(question.visualDescriptionCache)
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(visualDescriptionLoading = true)
            val result = llmRouter.describeFigure(path, question.spokenText)
            result.fold(
                onSuccess = { desc ->
                    questionDao.cacheVisualDescription(question.id, desc)
                    val updated = _uiState.value.questions.map {
                        if (it.id == question.id) it.copy(visualDescriptionCache = desc) else it
                    }
                    _uiState.value = _uiState.value.copy(
                        questions = updated,
                        visualDescriptionLoading = false,
                        announcement = desc
                    )
                },
                onFailure = { err ->
                    val msg = if (err is LlmError) {
                        err.turkishMessage
                    } else {
                        context.getString(R.string.quiz_figure_desc_failed)
                    }
                    _uiState.value = _uiState.value.copy(
                        visualDescriptionLoading = false,
                        announcement = msg,
                        announcementIsAssertive = true
                    )
                }
            )
        }
    }

    fun finishAttempt() {
        timerJob?.cancel()
        autoAdvanceJob?.cancel()
        timerDeadlineElapsedMs = 0L
        val state = _uiState.value
        val attempt = state.attempt ?: return

        viewModelScope.launch {
            var correct = 0
            var wrong = 0
            var blank = 0
            for (q in state.questions) {
                val ans = state.answersByQuestionId[q.id]
                val sel = ans?.selectedOptionIndex
                when {
                    sel == null -> blank++
                    q.correctOptionIndex == null -> Unit
                    sel == q.correctOptionIndex -> correct++
                    else -> wrong++
                }
            }
            val exam = runCatching { TargetExam.valueOf(attempt.targetExam) }.getOrDefault(TargetExam.EKPSS)
            val netResult = NetScoreCalculator.calculate(correct, wrong, blank, exam)
            val completed = attempt.copy(
                status = AttemptStatus.COMPLETED.name,
                correctCount = correct,
                wrongCount = wrong,
                blankCount = blank,
                netScore = netResult.netScore,
                remainingSeconds = state.remainingSeconds,
                fiveMinWarningPlayed = fiveMinGongLock.get(),
                completedAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
            attemptDao.updateAttempt(completed)
            _uiState.value = _uiState.value.copy(
                attempt = completed,
                finishedAttemptId = completed.id
            )
        }
    }

    fun onFinishedNavigationConsumed() {
        _uiState.value = _uiState.value.copy(finishedAttemptId = null)
    }

    override fun onCleared() {
        timerJob?.cancel()
        autoAdvanceJob?.cancel()
        soundEngine.stopAll()
        super.onCleared()
    }
}
