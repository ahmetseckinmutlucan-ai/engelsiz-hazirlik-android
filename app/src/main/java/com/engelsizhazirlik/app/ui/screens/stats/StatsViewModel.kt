package com.engelsizhazirlik.app.ui.screens.stats

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.engelsizhazirlik.app.R
import com.engelsizhazirlik.app.data.local.AttemptDao
import com.engelsizhazirlik.app.data.local.AttemptEntity
import com.engelsizhazirlik.app.data.local.QuestionDao
import com.engelsizhazirlik.app.data.local.SectionDao
import com.engelsizhazirlik.app.data.preferences.UserPreferencesRepository
import com.engelsizhazirlik.app.domain.model.AttemptStatus
import com.engelsizhazirlik.app.domain.model.TopicStat
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID
import javax.inject.Inject

data class StatsUiState(
    val completedAttempts: Int = 0,
    val totalCorrect: Int = 0,
    val totalWrong: Int = 0,
    val totalBlank: Int = 0,
    val favoriteCount: Int = 0,
    val topicStats: List<TopicStat> = emptyList(),
    val statusMessage: String? = null
) {
    val weakestTopic: TopicStat?
        get() = topicStats.filter { it.answeredCount > 0 }.minByOrNull { it.successPercent }
}

@HiltViewModel
class StatsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val attemptDao: AttemptDao,
    private val sectionDao: SectionDao,
    private val questionDao: QuestionDao,
    private val preferencesRepository: UserPreferencesRepository,
    private val json: Json
) : ViewModel() {

    private val _uiState = MutableStateFlow(StatsUiState())
    val uiState: StateFlow<StatsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                attemptDao.observeAllAttempts(),
                sectionDao.observeAllSections(),
                questionDao.observeFavoriteCount()
            ) { attempts, allSections, favCount ->
                val completed = attempts.filter { it.status == AttemptStatus.COMPLETED.name }
                val sections = allSections.associateBy { it.id }

                val groupedBySection = completed
                    .filter { !it.isCustomGenerated }
                    .groupBy { it.sectionId }
                    .map { (sectionId, list) ->
                        val sec = sections[sectionId]
                        TopicStat(
                            sectionId = sectionId,
                            bookId = list.first().bookId,
                            topicTitle = sec?.title ?: list.first().title,
                            correctCount = list.sumOf { it.correctCount },
                            wrongCount = list.sumOf { it.wrongCount },
                            blankCount = list.sumOf { it.blankCount }
                        )
                    }
                    .sortedBy { it.successPercent }

                StatsUiState(
                    completedAttempts = completed.size,
                    totalCorrect = completed.sumOf { it.correctCount },
                    totalWrong = completed.sumOf { it.wrongCount },
                    totalBlank = completed.sumOf { it.blankCount },
                    favoriteCount = favCount,
                    topicStats = groupedBySection
                )
            }
                .flowOn(Dispatchers.Default)
                .collect { state ->
                    _uiState.value = state
                }
        }
    }

    fun startWeakestTopicTest(onAttemptReady: (String) -> Unit) {
        val weakest = _uiState.value.weakestTopic ?: return
        startTopicTest(weakest.sectionId, onAttemptReady)
    }

    fun startTopicTest(sectionId: String, onAttemptReady: (String) -> Unit) {
        val topic = _uiState.value.topicStats.firstOrNull { it.sectionId == sectionId } ?: return
        viewModelScope.launch {
            val questions = questionDao.getQuestionsForSectionOnce(topic.sectionId)
            if (questions.isEmpty()) return@launch
            val settings = preferencesRepository.getSettingsOnce()
            val attempt = AttemptEntity(
                id = "att_${UUID.randomUUID()}",
                bookId = topic.bookId,
                sectionId = topic.sectionId,
                title = context.getString(R.string.stats_weakest_test_title, topic.topicTitle),
                isCustomGenerated = true,
                customQuestionIdsJson = json.encodeToString(questions.map { it.id }),
                status = AttemptStatus.IN_PROGRESS.name,
                totalQuestions = questions.size,
                targetExam = settings.targetExam.name,
                studyMode = settings.studyMode.name
            )
            attemptDao.insertAttempt(attempt)
            onAttemptReady(attempt.id)
        }
    }

    fun startFavoritesTest(onAttemptReady: (String) -> Unit) {
        viewModelScope.launch {
            val favs = questionDao.getFavoriteQuestionsOnce()
            if (favs.isEmpty()) {
                _uiState.value = _uiState.value.copy(
                    statusMessage = context.getString(R.string.library_favorites_empty)
                )
                return@launch
            }
            val settings = preferencesRepository.getSettingsOnce()
            val attempt = AttemptEntity(
                id = "att_${UUID.randomUUID()}",
                bookId = "custom",
                sectionId = "custom",
                title = context.getString(R.string.library_favorites_mix_title, favs.size),
                isCustomGenerated = true,
                customQuestionIdsJson = json.encodeToString(favs.map { it.id }),
                status = AttemptStatus.IN_PROGRESS.name,
                totalQuestions = favs.size,
                targetExam = settings.targetExam.name,
                studyMode = settings.studyMode.name
            )
            attemptDao.insertAttempt(attempt)
            onAttemptReady(attempt.id)
        }
    }
}
