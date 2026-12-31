package com.engelsizhazirlik.app.ui.screens.result

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.engelsizhazirlik.app.R
import com.engelsizhazirlik.app.data.local.AnswerEntity
import com.engelsizhazirlik.app.data.local.AttemptDao
import com.engelsizhazirlik.app.data.local.AttemptEntity
import com.engelsizhazirlik.app.data.local.QuestionDao
import com.engelsizhazirlik.app.data.local.QuestionEntity
import com.engelsizhazirlik.app.data.preferences.UserPreferencesRepository
import com.engelsizhazirlik.app.data.remote.llm.LlmError
import com.engelsizhazirlik.app.data.remote.llm.LlmRouter
import com.engelsizhazirlik.app.domain.model.AttemptStatus
import com.engelsizhazirlik.app.domain.model.QuestionOption
import com.engelsizhazirlik.app.domain.model.TargetExam
import com.engelsizhazirlik.app.domain.usecase.NetScoreCalculator
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.util.UUID
import javax.inject.Inject

data class WrongQuestionReviewItem(
    val question: QuestionEntity,
    val options: List<QuestionOption>,
    val userSelectedIndex: Int?,
    val displayNumber: Int
)

data class ResultUiState(
    val attempt: AttemptEntity? = null,
    val targetExam: TargetExam = TargetExam.EKPSS,
    val netFormatted: String = "0",
    val hasAnswerKey: Boolean = true,
    val wrongItems: List<WrongQuestionReviewItem> = emptyList(),
    val currentWrongIndex: Int = 0,
    val hasAiKey: Boolean = false,
    val aiLoading: Boolean = false,
    val aiExplanation: String? = null,
    val statusMessage: String? = null,
    val isError: Boolean = false
) {
    val currentWrongItem: WrongQuestionReviewItem? get() = wrongItems.getOrNull(currentWrongIndex)
}

@HiltViewModel
class ResultViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val attemptDao: AttemptDao,
    private val questionDao: QuestionDao,
    private val preferencesRepository: UserPreferencesRepository,
    private val llmRouter: LlmRouter,
    private val json: Json
) : ViewModel() {

    private val _uiState = MutableStateFlow(ResultUiState())
    val uiState: StateFlow<ResultUiState> = _uiState.asStateFlow()

    private var loadedAttemptId: String? = null

    fun loadResult(attemptId: String, forceReload: Boolean = false) {
        if (!forceReload && loadedAttemptId == attemptId && _uiState.value.attempt?.id == attemptId) {
            viewModelScope.launch {
                val hasKey = llmRouter.hasConfiguredKey()
                _uiState.value = _uiState.value.copy(hasAiKey = hasKey)
            }
            return
        }

        viewModelScope.launch {
            val attempt = attemptDao.getAttemptById(attemptId) ?: return@launch
            val exam = runCatching { TargetExam.valueOf(attempt.targetExam) }.getOrDefault(TargetExam.EKPSS)
            val hasKey = llmRouter.hasConfiguredKey()

            val questions = if (attempt.isCustomGenerated && !attempt.customQuestionIdsJson.isNullOrBlank()) {
                val ids = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    runCatching {
                        json.decodeFromString<List<String>>(attempt.customQuestionIdsJson)
                    }.getOrDefault(emptyList())
                }
                val map = questionDao.getQuestionsByIdsChunked(ids).associateBy { it.id }
                ids.mapNotNull { map[it] }
            } else {
                questionDao.getQuestionsForSectionOnce(attempt.sectionId)
            }

            val rawAnswers = attemptDao.getAnswersForAttemptOnce(attemptId)
            val (hasAnyAnswerKey, wrongAndBlankItems) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                val hasKey = questions.any { it.correctOptionIndex != null }
                val answers = rawAnswers.associateBy { it.questionId }
                val items = questions.mapIndexedNotNull { idx, q ->
                    val ans: AnswerEntity? = answers[q.id]
                    val sel = ans?.selectedOptionIndex
                    val isWrongOrBlank = q.correctOptionIndex != null && sel != q.correctOptionIndex
                    if (isWrongOrBlank) {
                        val opts = runCatching {
                            json.decodeFromString<List<QuestionOption>>(q.optionsJson)
                        }.getOrDefault(emptyList())
                        WrongQuestionReviewItem(
                            question = q,
                            options = opts,
                            userSelectedIndex = sel,
                            displayNumber = idx + 1
                        )
                    } else {
                        null
                    }
                }.sortedWith(compareBy<WrongQuestionReviewItem> { if (it.userSelectedIndex != null) 0 else 1 }.thenBy { it.displayNumber })
                hasKey to items
            }

            val net = NetScoreCalculator.calculate(
                correctCount = attempt.correctCount,
                wrongCount = attempt.wrongCount,
                blankCount = attempt.blankCount,
                targetExam = exam
            )

            loadedAttemptId = attemptId
            _uiState.value = ResultUiState(
                attempt = attempt,
                targetExam = exam,
                netFormatted = net.formatTurkish(),
                hasAnswerKey = hasAnyAnswerKey,
                wrongItems = wrongAndBlankItems,
                currentWrongIndex = 0,
                hasAiKey = hasKey,
                aiExplanation = wrongAndBlankItems.firstOrNull()?.question?.aiExplanationCache
            )
        }
    }

    fun nextWrong() {
        val s = _uiState.value
        if (s.currentWrongIndex < s.wrongItems.lastIndex) {
            val nextIdx = s.currentWrongIndex + 1
            _uiState.value = s.copy(
                currentWrongIndex = nextIdx,
                aiExplanation = s.wrongItems[nextIdx].question.aiExplanationCache,
                statusMessage = null,
                isError = false
            )
        }
    }

    fun prevWrong() {
        val s = _uiState.value
        if (s.currentWrongIndex > 0) {
            val prevIdx = s.currentWrongIndex - 1
            _uiState.value = s.copy(
                currentWrongIndex = prevIdx,
                aiExplanation = s.wrongItems[prevIdx].question.aiExplanationCache,
                statusMessage = null,
                isError = false
            )
        }
    }

    fun explainCurrentWrong() {
        val s = _uiState.value
        val item = s.currentWrongItem ?: return
        val existing = item.question.aiExplanationCache
        if (!existing.isNullOrBlank()) {
            _uiState.value = s.copy(aiExplanation = existing, statusMessage = null, isError = false)
            return
        }

        viewModelScope.launch {
            _uiState.value = s.copy(aiLoading = true, statusMessage = null, isError = false)
            val optionsText = item.options.joinToString("\n") { "${it.label}) ${it.spokenText}" }
            val userLabel = item.userSelectedIndex?.let { item.options.getOrNull(it)?.label }
            val correctLabel = item.question.correctOptionIndex?.let { item.options.getOrNull(it)?.label }
            val settings = preferencesRepository.getSettingsOnce()

            val result = llmRouter.explainQuestion(
                questionText = item.question.spokenText,
                optionsText = optionsText,
                userAnswerLabel = userLabel,
                correctAnswerLabel = correctLabel,
                targetExam = settings.targetExam
            )

            result.fold(
                onSuccess = { explanation ->
                    questionDao.cacheAiExplanation(item.question.id, explanation)
                    val updatedList = _uiState.value.wrongItems.map {
                        if (it.question.id == item.question.id) {
                            it.copy(question = it.question.copy(aiExplanationCache = explanation))
                        } else it
                    }
                    _uiState.value = _uiState.value.copy(
                        wrongItems = updatedList,
                        aiLoading = false,
                        aiExplanation = explanation,
                        statusMessage = context.getString(R.string.result_ai_explanation_ready),
                        isError = false
                    )
                },
                onFailure = { err ->
                    val msg = if (err is LlmError) {
                        err.turkishMessage
                    } else {
                        context.getString(R.string.ai_error_generic)
                    }
                    _uiState.value = _uiState.value.copy(
                        aiLoading = false,
                        statusMessage = msg,
                        isError = true
                    )
                }
            )
        }
    }

    fun retryTest(onAttemptReady: (String) -> Unit) {
        val old = _uiState.value.attempt ?: return
        viewModelScope.launch {
            val fresh = AttemptEntity(
                id = "att_${UUID.randomUUID()}",
                bookId = old.bookId,
                sectionId = old.sectionId,
                title = old.title,
                isCustomGenerated = old.isCustomGenerated,
                customQuestionIdsJson = old.customQuestionIdsJson,
                status = AttemptStatus.IN_PROGRESS.name,
                totalQuestions = old.totalQuestions,
                targetExam = old.targetExam,
                studyMode = old.studyMode,
                timeLimitSeconds = old.timeLimitSeconds,
                remainingSeconds = old.timeLimitSeconds
            )
            attemptDao.insertAttempt(fresh)
            onAttemptReady(fresh.id)
        }
    }
}
