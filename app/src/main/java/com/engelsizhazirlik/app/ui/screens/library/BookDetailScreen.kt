package com.engelsizhazirlik.app.ui.screens.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.engelsizhazirlik.app.R
import com.engelsizhazirlik.app.data.local.SectionEntity
import com.engelsizhazirlik.app.domain.model.AttemptStatus
import com.engelsizhazirlik.app.domain.model.SectionType
import com.engelsizhazirlik.app.domain.usecase.NetScoreCalculator
import com.engelsizhazirlik.app.ui.components.AccessibleButton
import com.engelsizhazirlik.app.ui.components.AccessibleCard
import com.engelsizhazirlik.app.ui.components.AccessibleOutlinedButton
import com.engelsizhazirlik.app.ui.components.AccessibleScreenScaffold
import com.engelsizhazirlik.app.ui.components.AccessibleTextButton
import com.engelsizhazirlik.app.ui.components.AccessibleTextField
import com.engelsizhazirlik.app.ui.components.CardActionItem
import com.engelsizhazirlik.app.ui.components.LiveAnnouncementBanner
import com.engelsizhazirlik.app.ui.components.accessibleCollection
import com.engelsizhazirlik.app.ui.components.accessibleCollectionItem

@Composable
fun BookDetailRoute(
    bookId: String,
    onNavigateBack: () -> Unit,
    onOpenStudyNote: (String) -> Unit,
    onStartAttempt: (String) -> Unit,
    viewModel: LibraryViewModel = hiltViewModel()
) {
    LaunchedEffect(bookId) {
        viewModel.selectBook(bookId)
    }
    val state by viewModel.bookDetailState.collectAsStateWithLifecycle()

    BookDetailScreenContent(
        state = state,
        onNavigateBack = onNavigateBack,
        onOpenStudyNote = onOpenStudyNote,
        onStartSectionAttempt = { section, minutes ->
            viewModel.startOrResumeSectionAttempt(bookId, section, minutes, onStartAttempt)
        },
        onRenameSection = viewModel::renameSection,
        onResetSection = viewModel::resetSection,
        onApplyAnswerKeyToSection = { secId, raw ->
            viewModel.applyAnswerKeyToSection(bookId, secId, raw)
        },
        onApplyAnswerKeyToBook = { raw ->
            viewModel.applyAnswerKeyToBook(bookId, raw)
        },
        onCreateWrongMix = { viewModel.createWrongMixAttempt(bookId, onStartAttempt) }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BookDetailScreenContent(
    state: BookDetailUiState,
    onNavigateBack: () -> Unit,
    onOpenStudyNote: (String) -> Unit,
    onStartSectionAttempt: (SectionEntity, Int?) -> Unit,
    onRenameSection: (String, String) -> Unit,
    onResetSection: (String) -> Unit,
    onApplyAnswerKeyToSection: (String, String) -> Boolean,
    onApplyAnswerKeyToBook: (String) -> Boolean,
    onCreateWrongMix: () -> Unit
) {
    var pendingTimerSectionId by rememberSaveable { mutableStateOf<String?>(null) }
    var sectionToRenameId by rememberSaveable { mutableStateOf<String?>(null) }
    var renameText by rememberSaveable { mutableStateOf("") }
    var renameError by rememberSaveable { mutableStateOf<String?>(null) }
    var sectionForAnswerKeyId by rememberSaveable { mutableStateOf<String?>(null) }
    var showBookAnswerKey by rememberSaveable { mutableStateOf(false) }
    var showTranscriptPicker by rememberSaveable { mutableStateOf(false) }

    val pendingTimerSection = state.sections.firstOrNull { it.id == pendingTimerSectionId }
    val sectionToRename = state.sections.firstOrNull { it.id == sectionToRenameId }
    val sectionForAnswerKey = state.sections.firstOrNull { it.id == sectionForAnswerKeyId }

    val book = state.book
    val subjects = remember(state.sections) {
        state.sections.map { it.subjectName }.filter { it.isNotBlank() }.distinct()
    }
    var selectedSubject by rememberSaveable { mutableStateOf<String?>(null) }

    // Hard guard: a section containing questions or >=2 numbered Q&A blocks is NEVER opened as StudyReaderScreen
    val filteredSections = remember(state.sections, selectedSubject) {
        val sorted = state.sections.sortedBy { it.orderIndex }
        if (selectedSubject == null) sorted else {
            sorted.filter {
                it.type == SectionType.UNIT.name ||
                    it.type == SectionType.TOPIC.name ||
                    it.subjectName == selectedSubject ||
                    it.subjectName.isBlank()
            }
        }
    }
    val hasHierarchyHeaders = remember(filteredSections) {
        filteredSections.any { it.type == SectionType.UNIT.name || it.type == SectionType.TOPIC.name }
    }
    fun isPlayableTestSection(sec: SectionEntity): Boolean {
        if (sec.type == SectionType.TEST.name || sec.type == SectionType.EXAM.name) return true
        if (sec.questionCount > 0) return true
        if (sec.type == SectionType.STUDY_NOTE.name &&
            com.engelsizhazirlik.app.parser.BookStructureParser.looksLikeQuestionBlock(sec.studyContentDisplay)
        ) return true
        return false
    }
    val studyNotes = remember(filteredSections) {
        filteredSections.filter { it.type == SectionType.STUDY_NOTE.name && !isPlayableTestSection(it) }
    }
    val testSections = remember(filteredSections) {
        filteredSections.filter { it.type != SectionType.EXAM.name && it.type != SectionType.UNIT.name && it.type != SectionType.TOPIC.name && isPlayableTestSection(it) }
    }
    val examSections = remember(filteredSections) {
        filteredSections.filter { it.type == SectionType.EXAM.name }
    }
    val audioTranscriptSections = remember(filteredSections) {
        filteredSections.filter { isPlayableTestSection(it) && it.studyContentDisplay.isNotBlank() }
    }
    val totalCount = studyNotes.size + testSections.size + examSections.size

    AccessibleScreenScaffold(
        title = book?.title ?: stringResource(R.string.pane_book_detail),
        screenPaneTitle = stringResource(R.string.pane_book_detail),
        onNavigateBack = onNavigateBack
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .accessibleCollection(totalCount),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!state.announcement.isNullOrBlank()) {
                item {
                    LiveAnnouncementBanner(
                        message = state.announcement,
                        isAssertive = state.isError,
                        isError = state.isError
                    )
                }
            }

            if (audioTranscriptSections.isNotEmpty()) {
                item {
                    AccessibleOutlinedButton(
                        onClick = {
                            if (audioTranscriptSections.size == 1) {
                                onOpenStudyNote(audioTranscriptSections.first().id)
                            } else {
                                showTranscriptPicker = true
                            }
                        },
                        onClickLabel = stringResource(R.string.book_detail_audio_transcripts_click),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.book_detail_audio_transcripts_button))
                    }
                }
            }

            if (book != null && !book.hasAnswerKey) {
                item {
                    LiveAnnouncementBanner(
                        message = stringResource(R.string.book_detail_no_answer_key_warning),
                        isAssertive = false,
                        isError = true
                    )
                }
                item {
                    AccessibleOutlinedButton(
                        onClick = { showBookAnswerKey = true },
                        onClickLabel = stringResource(R.string.action_add_answer_key),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.action_add_answer_key))
                    }
                }
            }

            if (subjects.size > 1) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.book_detail_subjects_heading),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.semantics { heading() }
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            subjects.forEach { subj ->
                                val isSel = selectedSubject == subj
                                if (isSel) {
                                    AccessibleButton(
                                        onClick = { selectedSubject = null },
                                        onClickLabel = stringResource(R.string.book_detail_clear_subject_filter_click, subj)
                                    ) { Text(subj) }
                                } else {
                                    AccessibleOutlinedButton(
                                        onClick = { selectedSubject = subj },
                                        onClickLabel = stringResource(R.string.book_detail_jump_subject_click, subj)
                                    ) { Text(subj) }
                                }
                            }
                        }
                    }
                }
            }

            if (hasHierarchyHeaders) {
                var runningItemIndex = 0
                filteredSections.forEach { section ->
                    when (section.type) {
                        SectionType.UNIT.name -> {
                            item(key = section.id) {
                                Text(
                                    text = section.title,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .padding(top = 8.dp)
                                        .semantics { heading() }
                                )
                            }
                        }
                        SectionType.TOPIC.name -> {
                            item(key = section.id) {
                                Text(
                                    text = section.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier
                                        .padding(top = 4.dp)
                                        .semantics { heading() }
                                )
                            }
                        }
                        else -> {
                            val idx = runningItemIndex++
                            if (isPlayableTestSection(section)) {
                                item(key = section.id) {
                                    SectionAttemptCard(
                                        section = section,
                                        rowIndex = idx,
                                        attempt = state.attemptsBySection[section.id],
                                        timeTrackingEnabled = state.timeTrackingEnabled,
                                        showSubjectBadge = subjects.size > 1 && section.subjectName.isNotBlank() && !section.title.equals(section.subjectName, ignoreCase = true),
                                        onOpenTimerPrompt = { pendingTimerSectionId = section.id },
                                        onStartDirect = { onStartSectionAttempt(section, null) },
                                        onRename = {
                                            sectionToRenameId = section.id
                                            renameText = section.title
                                            renameError = null
                                        },
                                        onReset = { onResetSection(section.id) },
                                        onAddAnswerKey = { sectionForAnswerKeyId = section.id },
                                        onCreateWrongMix = onCreateWrongMix,
                                        onReadTranscript = if (section.studyContentDisplay.isNotBlank()) {
                                            { onOpenStudyNote(section.id) }
                                        } else null
                                    )
                                }
                            } else {
                                item(key = section.id) {
                                    AccessibleCard(
                                        summaryDescription = stringResource(R.string.book_detail_study_item_label, section.title),
                                        onClickLabel = stringResource(R.string.book_detail_open_study_click, section.title),
                                        onClick = { onOpenStudyNote(section.id) },
                                        modifier = Modifier.accessibleCollectionItem(idx),
                                        secondaryActions = listOf(
                                            CardActionItem(stringResource(R.string.action_edit_title)) {
                                                sectionToRenameId = section.id
                                                renameText = section.title
                                                renameError = null
                                            }
                                        )
                                    ) {
                                        Text(
                                            text = section.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            modifier = Modifier.semantics { heading() }
                                        )
                                        Text(
                                            text = stringResource(R.string.book_detail_study_notes_heading),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                if (studyNotes.isNotEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.book_detail_study_notes_heading),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.semantics { heading() }
                        )
                    }
                    itemsIndexed(studyNotes, key = { _, s -> s.id }) { index, section ->
                        AccessibleCard(
                            summaryDescription = stringResource(R.string.book_detail_study_item_label, section.title),
                            onClickLabel = stringResource(R.string.book_detail_open_study_click, section.title),
                            onClick = { onOpenStudyNote(section.id) },
                            modifier = Modifier.accessibleCollectionItem(index),
                            secondaryActions = listOf(
                                CardActionItem(stringResource(R.string.action_edit_title)) {
                                    sectionToRenameId = section.id
                                    renameText = section.title
                                    renameError = null
                                }
                            )
                        ) {
                            Text(
                                text = section.title,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.semantics { heading() }
                            )
                            Text(
                                text = stringResource(R.string.book_detail_study_notes_heading),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                if (testSections.isNotEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.book_detail_tests_heading),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.semantics { heading() }
                        )
                    }
                    itemsIndexed(testSections, key = { _, s -> s.id }) { index, section ->
                        SectionAttemptCard(
                            section = section,
                            rowIndex = studyNotes.size + index,
                            attempt = state.attemptsBySection[section.id],
                            timeTrackingEnabled = state.timeTrackingEnabled,
                            showSubjectBadge = subjects.size > 1 && section.subjectName.isNotBlank() && !section.title.equals(section.subjectName, ignoreCase = true),
                            onOpenTimerPrompt = { pendingTimerSectionId = section.id },
                            onStartDirect = { onStartSectionAttempt(section, null) },
                            onRename = {
                                sectionToRenameId = section.id
                                renameText = section.title
                                renameError = null
                            },
                            onReset = { onResetSection(section.id) },
                            onAddAnswerKey = { sectionForAnswerKeyId = section.id },
                            onCreateWrongMix = onCreateWrongMix,
                            onReadTranscript = if (section.studyContentDisplay.isNotBlank()) {
                                { onOpenStudyNote(section.id) }
                            } else null
                        )
                    }
                }

                if (examSections.isNotEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.book_detail_exams_heading),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.semantics { heading() }
                        )
                    }
                    itemsIndexed(examSections, key = { _, s -> s.id }) { index, section ->
                        SectionAttemptCard(
                            section = section,
                            rowIndex = studyNotes.size + testSections.size + index,
                            attempt = state.attemptsBySection[section.id],
                            timeTrackingEnabled = state.timeTrackingEnabled,
                            showSubjectBadge = subjects.size > 1 && section.subjectName.isNotBlank() && !section.title.equals(section.subjectName, ignoreCase = true),
                            onOpenTimerPrompt = { pendingTimerSectionId = section.id },
                            onStartDirect = { onStartSectionAttempt(section, null) },
                            onRename = {
                                sectionToRenameId = section.id
                                renameText = section.title
                                renameError = null
                            },
                            onReset = { onResetSection(section.id) },
                            onAddAnswerKey = { sectionForAnswerKeyId = section.id },
                            onCreateWrongMix = onCreateWrongMix,
                            onReadTranscript = if (section.studyContentDisplay.isNotBlank()) {
                                { onOpenStudyNote(section.id) }
                            } else null
                        )
                    }
                }
            }
        }
    }

    pendingTimerSection?.let { section ->
        TimerPromptDialog(
            onDismiss = { pendingTimerSectionId = null },
            onStartWithMinutes = { minutes ->
                pendingTimerSectionId = null
                onStartSectionAttempt(section, minutes)
            }
        )
    }

    sectionToRename?.let { section ->
        val errMsg = stringResource(R.string.library_rename_error)
        val dialogTitle = stringResource(R.string.library_rename_dialog_title)
        AlertDialog(
            onDismissRequest = { sectionToRenameId = null },
            modifier = Modifier.semantics { paneTitle = dialogTitle },
            title = { Text(dialogTitle, modifier = Modifier.semantics { heading() }) },
            text = {
                AccessibleTextField(
                    value = renameText,
                    onValueChange = {
                        renameText = it
                        renameError = null
                    },
                    label = stringResource(R.string.library_rename_field_label),
                    errorText = renameError
                )
            },
            confirmButton = {
                AccessibleButton(
                    onClick = {
                        if (renameText.isBlank()) renameError = errMsg else {
                            onRenameSection(section.id, renameText)
                            sectionToRenameId = null
                        }
                    },
                    onClickLabel = stringResource(R.string.save_click_label)
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                AccessibleTextButton(
                    onClick = { sectionToRenameId = null },
                    onClickLabel = stringResource(R.string.cancel_click_label)
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    sectionForAnswerKey?.let { section ->
        AnswerKeyDialog(
            onDismiss = { sectionForAnswerKeyId = null },
            onSaveRawKey = { raw -> onApplyAnswerKeyToSection(section.id, raw) }
        )
    }

    if (showBookAnswerKey) {
        AnswerKeyDialog(
            onDismiss = { showBookAnswerKey = false },
            onSaveRawKey = onApplyAnswerKeyToBook
        )
    }

    if (showTranscriptPicker) {
        val pickerPane = stringResource(R.string.pane_audio_transcript_picker)
        AlertDialog(
            onDismissRequest = { showTranscriptPicker = false },
            modifier = Modifier.semantics { paneTitle = pickerPane },
            title = {
                Text(
                    text = stringResource(R.string.action_read_audio_transcript),
                    modifier = Modifier.semantics { heading() }
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    audioTranscriptSections.forEach { sec ->
                        AccessibleOutlinedButton(
                            onClick = {
                                showTranscriptPicker = false
                                onOpenStudyNote(sec.id)
                            },
                            onClickLabel = stringResource(R.string.book_detail_read_transcript_click, sec.title),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(sec.title)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                AccessibleTextButton(
                    onClick = { showTranscriptPicker = false },
                    onClickLabel = stringResource(R.string.close_click_label)
                ) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }
}

@Composable
private fun SectionAttemptCard(
    section: SectionEntity,
    rowIndex: Int,
    attempt: com.engelsizhazirlik.app.data.local.AttemptEntity?,
    timeTrackingEnabled: Boolean,
    showSubjectBadge: Boolean = false,
    onOpenTimerPrompt: () -> Unit,
    onStartDirect: () -> Unit,
    onRename: () -> Unit,
    onReset: () -> Unit,
    onAddAnswerKey: () -> Unit,
    onCreateWrongMix: () -> Unit,
    onReadTranscript: (() -> Unit)? = null
) {
    val summaryText = when {
        attempt == null -> stringResource(
            R.string.book_detail_section_status_new,
            section.title,
            section.questionCount
        )
        attempt.status == AttemptStatus.IN_PROGRESS.name -> stringResource(
            R.string.book_detail_section_status_in_progress,
            section.title,
            section.questionCount,
            attempt.currentQuestionIndex + 1
        )
        else -> stringResource(
            R.string.book_detail_section_status_completed,
            section.title,
            attempt.correctCount,
            attempt.wrongCount,
            attempt.blankCount,
            NetScoreCalculator.formatTurkishDecimal(attempt.netScore)
        )
    }

    val readTranscriptLabel = stringResource(R.string.action_read_audio_transcript)
    val secondaryActions = buildList {
        if (onReadTranscript != null) {
            add(CardActionItem(readTranscriptLabel, onReadTranscript))
        }
        add(CardActionItem(stringResource(R.string.action_edit_title), onRename))
        add(CardActionItem(stringResource(R.string.action_reset_test), onReset))
        add(CardActionItem(stringResource(R.string.action_add_answer_key), onAddAnswerKey))
        add(CardActionItem(stringResource(R.string.action_create_wrong_mix), onCreateWrongMix))
    }

    AccessibleCard(
        summaryDescription = summaryText,
        onClickLabel = stringResource(R.string.book_detail_start_test_click, section.title),
        onClick = {
            if (timeTrackingEnabled && attempt?.status != AttemptStatus.IN_PROGRESS.name) {
                onOpenTimerPrompt()
            } else {
                onStartDirect()
            }
        },
        modifier = Modifier.accessibleCollectionItem(rowIndex),
        secondaryActions = secondaryActions
    ) {
        if (showSubjectBadge) {
            Text(
                text = section.subjectName,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Text(
            text = section.title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            text = summaryText,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
