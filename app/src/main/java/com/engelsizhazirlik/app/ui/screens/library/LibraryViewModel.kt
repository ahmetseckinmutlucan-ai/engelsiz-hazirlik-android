package com.engelsizhazirlik.app.ui.screens.library

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.engelsizhazirlik.app.R
import com.engelsizhazirlik.app.data.backup.JsonBackupManager
import com.engelsizhazirlik.app.data.local.AttemptDao
import com.engelsizhazirlik.app.data.local.AttemptEntity
import com.engelsizhazirlik.app.data.local.BookDao
import com.engelsizhazirlik.app.data.local.BookEntity
import com.engelsizhazirlik.app.data.local.QuestionDao
import com.engelsizhazirlik.app.data.local.SectionDao
import com.engelsizhazirlik.app.data.local.SectionEntity
import com.engelsizhazirlik.app.data.preferences.UserPreferencesRepository
import com.engelsizhazirlik.app.domain.model.AttemptStatus
import com.engelsizhazirlik.app.domain.model.ImportSummaryReport
import com.engelsizhazirlik.app.domain.model.TargetExam
import com.engelsizhazirlik.app.domain.usecase.NetScoreCalculator
import com.engelsizhazirlik.app.parser.AnswerKeyParser
import com.engelsizhazirlik.app.parser.TurkishErrorMapper
import com.engelsizhazirlik.app.parser.UriImportCopier
import com.engelsizhazirlik.app.worker.BookImportWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import javax.inject.Inject

data class ImportProgressUi(
    val isRunning: Boolean = false,
    val percent: Int = 0,
    val currentPage: Int = 0,
    val customStatusText: String? = null
)

data class LibraryUiState(
    val books: List<BookEntity> = emptyList(),
    val favoriteCount: Int = 0,
    val wrongCount: Int = 0,
    val importProgress: ImportProgressUi = ImportProgressUi(),
    val importReport: ImportSummaryReport? = null,
    val announcement: String? = null,
    val isError: Boolean = false
)

data class BookDetailUiState(
    val book: BookEntity? = null,
    val sections: List<SectionEntity> = emptyList(),
    val attemptsBySection: Map<String, AttemptEntity> = emptyMap(),
    val timeTrackingEnabled: Boolean = false,
    val announcement: String? = null,
    val isError: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LibraryViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val bookDao: BookDao,
    private val sectionDao: SectionDao,
    private val questionDao: QuestionDao,
    private val attemptDao: AttemptDao,
    private val preferencesRepository: UserPreferencesRepository,
    private val uriImportCopier: UriImportCopier,
    private val backupManager: JsonBackupManager,
    private val json: Json
) : ViewModel() {

    private val workManager by lazy { WorkManager.getInstance(context) }

    private val _importProgress = MutableStateFlow(ImportProgressUi())
    private val _importReport = MutableStateFlow<ImportSummaryReport?>(null)
    private val _announcement = MutableStateFlow<Pair<String?, Boolean>>(null to false)
    private var lastHandledSucceededWorkId: UUID? = null

    val libraryState: StateFlow<LibraryUiState> = combine(
        bookDao.observeAllBooks(),
        questionDao.observeFavoriteCount(),
        attemptDao.observeWrongQuestionIds(),
        _importProgress,
        combine(_announcement, _importReport) { ann, rep -> ann to rep }
    ) { books, favCount, wrongIds, importProgress, (annPair, report) ->
        LibraryUiState(
            books = books,
            favoriteCount = favCount,
            wrongCount = wrongIds.size,
            importProgress = importProgress,
            importReport = report,
            announcement = annPair.first,
            isError = annPair.second
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LibraryUiState())

    private val _activeBookId = MutableStateFlow<String?>(null)
    private val _detailAnnouncement = MutableStateFlow<Pair<String?, Boolean>>(null to false)

    val bookDetailState: StateFlow<BookDetailUiState> = _activeBookId.flatMapLatest { activeBookId ->
        if (activeBookId == null) {
            flowOf(BookDetailUiState())
        } else {
            combine(
                bookDao.observeBookById(activeBookId),
                sectionDao.observeSectionsForBook(activeBookId),
                attemptDao.observeAttemptsForBook(activeBookId),
                preferencesRepository.settingsFlow,
                _detailAnnouncement
            ) { book, sections, attempts, settings, (msg, isErr) ->
                val latestMap = attempts
                    .filter { !it.isCustomGenerated }
                    .groupBy { it.sectionId }
                    .mapValues { (_, list) -> list.maxByOrNull { it.updatedAt }!! }
                BookDetailUiState(
                    book = book,
                    sections = sections,
                    attemptsBySection = latestMap,
                    timeTrackingEnabled = settings.timeTrackingEnabled,
                    announcement = msg,
                    isError = isErr
                )
            }
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), BookDetailUiState())

    init {
        observeWorkManager()
    }

    fun selectBook(bookId: String) {
        _activeBookId.value = bookId
        _detailAnnouncement.value = null to false
    }

    fun clearAnnouncement() {
        _announcement.value = null to false
        _detailAnnouncement.value = null to false
    }

    fun importDocumentUri(uri: Uri) {
        viewModelScope.launch {
            val copyResult = uriImportCopier.copyToPrivateStorage(uri)
            copyResult.fold(
                onSuccess = { copied ->
                    if (copied.extension == "json") {
                        val restored = backupManager.importFromUri(Uri.fromFile(copied.file))
                        runCatching { copied.file.delete() }
                        restored.fold(
                            onSuccess = { count ->
                                _announcement.value = context.getString(R.string.settings_backup_imported, count) to false
                            },
                            onFailure = {
                                _announcement.value = context.getString(R.string.library_backup_read_error) to true
                            }
                        )
                        return@launch
                    }

                    val request = OneTimeWorkRequestBuilder<BookImportWorker>()
                        .setInputData(
                            workDataOf(
                                BookImportWorker.KEY_FILE_PATH to copied.file.absolutePath,
                                BookImportWorker.KEY_DISPLAY_NAME to copied.displayName,
                                BookImportWorker.KEY_EXTENSION to copied.extension
                            )
                        )
                        .build()

                    workManager.enqueueUniqueWork(
                        BookImportWorker.WORK_NAME,
                        ExistingWorkPolicy.APPEND_OR_REPLACE,
                        request
                    )
                    _announcement.value = context.getString(R.string.library_import_started) to false
                },
                onFailure = { err ->
                    _announcement.value = TurkishErrorMapper.toTurkishMessage(context, err) to true
                }
            )
        }
    }

    fun renameBook(bookId: String, newTitle: String) {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            bookDao.renameBook(bookId, trimmed)
            _announcement.value = context.getString(R.string.library_book_renamed) to false
        }
    }

    fun deleteBook(bookId: String) {
        viewModelScope.launch {
            bookDao.deleteBookById(bookId)
            _announcement.value = context.getString(R.string.library_book_deleted) to false
        }
    }

    fun renameSection(sectionId: String, newTitle: String) {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            sectionDao.renameSection(sectionId, trimmed)
            _detailAnnouncement.value = context.getString(R.string.library_section_renamed) to false
        }
    }

    fun resetSection(sectionId: String) {
        viewModelScope.launch {
            attemptDao.resetAttemptsForSection(sectionId)
            _detailAnnouncement.value = context.getString(R.string.book_detail_reset_done) to false
        }
    }

    fun applyAnswerKeyToBook(bookId: String, rawKey: String): Boolean {
        val parsed = AnswerKeyParser.parse(rawKey)
        if (parsed.globalAnswers.isEmpty()) return false
        viewModelScope.launch {
            val questions = questionDao.getQuestionsForBookOnce(bookId)
            var matched = 0
            questions.forEach { q ->
                val answer = parsed.globalAnswers[q.questionNumber]
                if (answer != null) {
                    questionDao.updateCorrectOption(q.id, answer)
                    matched++
                }
            }
            if (matched > 0) {
                bookDao.updateHasAnswerKey(bookId, true)
                sectionDao.getSectionsForBookOnce(bookId).forEach { sec ->
                    sectionDao.updateSectionAnswerKey(sec.id, true)
                }
                rescoreExistingAttemptsForBook(bookId)
            }
            val msg = context.getString(R.string.answer_key_saved, matched)
            _announcement.value = msg to false
            _detailAnnouncement.value = msg to false
        }
        return true
    }

    fun applyAnswerKeyToSection(bookId: String, sectionId: String, rawKey: String): Boolean {
        val parsed = AnswerKeyParser.parse(rawKey)
        if (parsed.globalAnswers.isEmpty()) return false
        viewModelScope.launch {
            val questions = questionDao.getQuestionsForSectionOnce(sectionId)
            var matched = 0
            questions.forEach { q ->
                val answer = parsed.globalAnswers[q.questionNumber]
                if (answer != null) {
                    questionDao.updateCorrectOption(q.id, answer)
                    matched++
                }
            }
            if (matched > 0) {
                sectionDao.updateSectionAnswerKey(sectionId, true)
                bookDao.updateHasAnswerKey(bookId, true)
                rescoreExistingAttemptsForBook(bookId, sectionIdFilter = sectionId)
            }
            _detailAnnouncement.value = context.getString(R.string.answer_key_saved, matched) to false
        }
        return true
    }

    /**
     * Retroactively updates AnswerEntity.isCorrect and completed AttemptEntity scores
     * when a user attaches an answer key after already solving a test.
     */
    internal suspend fun rescoreExistingAttemptsForBook(bookId: String, sectionIdFilter: String? = null) {
        val allBookQuestions = questionDao.getQuestionsForBookOnce(bookId)
        val questionsById = allBookQuestions.associateBy { it.id }
        val attempts = attemptDao.getAllAttemptsOnce().filter { att ->
            att.bookId == bookId && (sectionIdFilter == null || att.sectionId == sectionIdFilter)
        }

        for (attempt in attempts) {
            val attemptQuestions = if (attempt.isCustomGenerated && !attempt.customQuestionIdsJson.isNullOrBlank()) {
                val ids = runCatching {
                    json.decodeFromString<List<String>>(attempt.customQuestionIdsJson)
                }.getOrDefault(emptyList())
                ids.mapNotNull { questionsById[it] }
            } else {
                allBookQuestions.filter { it.sectionId == attempt.sectionId }
            }
            val existingAnswers = attemptDao.getAnswersForAttemptOnce(attempt.id)
            val updatedAnswers = existingAnswers.map { ans ->
                val correctOpt = questionsById[ans.questionId]?.correctOptionIndex
                val isCorrect = if (ans.selectedOptionIndex != null && correctOpt != null) {
                    ans.selectedOptionIndex == correctOpt
                } else {
                    null
                }
                ans.copy(isCorrect = isCorrect)
            }
            if (updatedAnswers.isNotEmpty()) {
                attemptDao.insertAnswers(updatedAnswers)
            }
            if (attempt.status == AttemptStatus.COMPLETED.name) {
                val ansByQ = updatedAnswers.associateBy { it.questionId }
                var correct = 0
                var wrong = 0
                var blank = 0
                for (q in attemptQuestions) {
                    val sel = ansByQ[q.id]?.selectedOptionIndex
                    when {
                        sel == null -> blank++
                        q.correctOptionIndex == null -> Unit
                        sel == q.correctOptionIndex -> correct++
                        else -> wrong++
                    }
                }
                val exam = runCatching { TargetExam.valueOf(attempt.targetExam) }.getOrDefault(TargetExam.EKPSS)
                val netResult = NetScoreCalculator.calculate(correct, wrong, blank, exam)
                attemptDao.updateAttempt(
                    attempt.copy(
                        correctCount = correct,
                        wrongCount = wrong,
                        blankCount = blank,
                        netScore = netResult.netScore,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    fun startOrResumeSectionAttempt(
        bookId: String,
        section: SectionEntity,
        timeLimitMinutes: Int?,
        onAttemptReady: (String) -> Unit
    ) {
        viewModelScope.launch {
            val existing = attemptDao.getLatestAttemptForSection(section.id)
            if (existing != null && existing.status == AttemptStatus.IN_PROGRESS.name) {
                onAttemptReady(existing.id)
                return@launch
            }

            val questions = questionDao.getQuestionsForSectionOnce(section.id)
            if (questions.isEmpty()) {
                _detailAnnouncement.value = context.getString(R.string.library_section_empty_questions) to true
                return@launch
            }
            val settings = preferencesRepository.getSettingsOnce()
            val limitSeconds = ((timeLimitMinutes ?: 0).coerceAtLeast(0)) * 60
            val attempt = AttemptEntity(
                id = "att_${UUID.randomUUID()}",
                bookId = bookId,
                sectionId = section.id,
                title = section.title,
                isCustomGenerated = false,
                status = AttemptStatus.IN_PROGRESS.name,
                currentQuestionIndex = 0,
                totalQuestions = questions.size,
                targetExam = settings.targetExam.name,
                studyMode = settings.studyMode.name,
                timeLimitSeconds = limitSeconds,
                remainingSeconds = limitSeconds
            )
            attemptDao.insertAttempt(attempt)
            onAttemptReady(attempt.id)
        }
    }

    fun createWrongMixAttempt(bookId: String?, onAttemptReady: (String) -> Unit) {
        viewModelScope.launch {
            val ids = if (bookId != null) {
                attemptDao.getWrongQuestionIdsForBook(bookId)
            } else {
                attemptDao.getWrongQuestionIdsOnce()
            }
            if (ids.isEmpty()) {
                val msg = context.getString(R.string.book_detail_wrong_empty)
                _announcement.value = msg to false
                _detailAnnouncement.value = msg to false
                return@launch
            }
            createCustomAttempt(
                title = context.getString(R.string.library_wrong_mix_title, ids.size),
                questionIds = ids,
                onAttemptReady = onAttemptReady
            )
        }
    }

    fun createFavoritesAttempt(onAttemptReady: (String) -> Unit) {
        viewModelScope.launch {
            val favs = questionDao.getFavoriteQuestionsOnce()
            if (favs.isEmpty()) {
                _announcement.value = context.getString(R.string.library_favorites_empty) to false
                return@launch
            }
            createCustomAttempt(
                title = context.getString(R.string.library_favorites_mix_title, favs.size),
                questionIds = favs.map { it.id },
                onAttemptReady = onAttemptReady
            )
        }
    }

    private suspend fun createCustomAttempt(
        title: String,
        questionIds: List<String>,
        onAttemptReady: (String) -> Unit
    ) {
        val settings = preferencesRepository.getSettingsOnce()
        val attempt = AttemptEntity(
            id = "att_${UUID.randomUUID()}",
            bookId = "custom",
            sectionId = "custom",
            title = title,
            isCustomGenerated = true,
            customQuestionIdsJson = json.encodeToString(questionIds),
            status = AttemptStatus.IN_PROGRESS.name,
            totalQuestions = questionIds.size,
            targetExam = settings.targetExam.name,
            studyMode = settings.studyMode.name
        )
        attemptDao.insertAttempt(attempt)
        onAttemptReady(attempt.id)
    }

    fun dismissImportReport() {
        _importReport.value = null
    }

    private fun observeWorkManager() {
        viewModelScope.launch {
            workManager.getWorkInfosForUniqueWorkFlow(BookImportWorker.WORK_NAME)
                .collect { infos ->
                    val latest = infos.lastOrNull() ?: return@collect
                    when (latest.state) {
                        WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING -> {
                            _importProgress.value = ImportProgressUi(
                                isRunning = true,
                                percent = latest.progress.getInt(BookImportWorker.PROGRESS_PERCENT, 0),
                                currentPage = latest.progress.getInt(BookImportWorker.PROGRESS_PAGE, 0),
                                customStatusText = latest.progress.getString(BookImportWorker.PROGRESS_STATUS_TEXT)
                                    ?.takeIf { it.isNotBlank() }
                            )
                        }
                        WorkInfo.State.SUCCEEDED -> {
                            _importProgress.value = ImportProgressUi(isRunning = false)
                            val title = latest.outputData.getString(BookImportWorker.OUTPUT_BOOK_TITLE)
                                ?: context.getString(R.string.import_default_book_title)
                            val warning = latest.outputData.getString(BookImportWorker.OUTPUT_WARNING)
                                ?.takeIf { it.isNotBlank() }
                            val reportPath = latest.outputData.getString(BookImportWorker.OUTPUT_REPORT_PATH)
                            if (lastHandledSucceededWorkId != latest.id) {
                                lastHandledSucceededWorkId = latest.id
                                _announcement.value = if (warning != null) {
                                    "${context.getString(R.string.library_import_completed, title)} $warning" to true
                                } else {
                                    context.getString(R.string.library_import_completed, title) to false
                                }
                                if (!reportPath.isNullOrBlank()) {
                                    val reportFile = File(reportPath)
                                    val parsedReport = if (reportFile.exists()) {
                                        runCatching {
                                            json.decodeFromString<ImportSummaryReport>(reportFile.readText())
                                        }.getOrNull()
                                    } else null
                                    if (parsedReport != null) {
                                        _importReport.value = parsedReport
                                    }
                                }
                            }
                        }
                        WorkInfo.State.FAILED -> {
                            _importProgress.value = ImportProgressUi(isRunning = false)
                            val err = latest.outputData.getString(BookImportWorker.OUTPUT_ERROR)
                                ?: context.getString(R.string.import_error_unexpected)
                            _announcement.value = context.getString(R.string.library_import_failed, err) to true
                        }
                        else -> {
                            _importProgress.value = ImportProgressUi(isRunning = false)
                        }
                    }
                }
        }
    }
}
