package com.engelsizhazirlik.app.ui.screens.library

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.engelsizhazirlik.app.R
import com.engelsizhazirlik.app.domain.model.BookType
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
fun LibraryRoute(
    onOpenBook: (String) -> Unit,
    onStartAttempt: (String) -> Unit,
    bottomBar: @Composable () -> Unit,
    viewModel: LibraryViewModel = hiltViewModel()
) {
    val state by viewModel.libraryState.collectAsStateWithLifecycle()

    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importDocumentUri(uri)
        }
    }

    LibraryScreenContent(
        state = state,
        bottomBar = bottomBar,
        onAddBookClick = {
            docPicker.launch(
                arrayOf(
                    "application/pdf",
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    "application/epub+zip",
                    "text/plain",
                    "application/json",
                    "application/zip",
                    "application/x-zip-compressed",
                    "audio/mpeg",
                    "audio/mp4",
                    "audio/wav",
                    "audio/x-wav",
                    "audio/ogg",
                    "audio/aac",
                    "audio/*"
                )
            )
        },
        onOpenBook = onOpenBook,
        onRenameBook = viewModel::renameBook,
        onDeleteBook = viewModel::deleteBook,
        onApplyAnswerKey = viewModel::applyAnswerKeyToBook,
        onCreateWrongMix = { bookId -> viewModel.createWrongMixAttempt(bookId, onStartAttempt) },
        onOpenFavorites = { viewModel.createFavoritesAttempt(onStartAttempt) },
        onDismissImportReport = viewModel::dismissImportReport
    )
}

@Composable
fun LibraryScreenContent(
    state: LibraryUiState,
    bottomBar: @Composable () -> Unit,
    onAddBookClick: () -> Unit,
    onOpenBook: (String) -> Unit,
    onRenameBook: (String, String) -> Unit,
    onDeleteBook: (String) -> Unit,
    onApplyAnswerKey: (String, String) -> Boolean,
    onCreateWrongMix: (String?) -> Unit,
    onOpenFavorites: () -> Unit,
    onDismissImportReport: () -> Unit = {}
) {
    var bookToRenameId by rememberSaveable { mutableStateOf<String?>(null) }
    var renameText by rememberSaveable { mutableStateOf("") }
    var renameError by rememberSaveable { mutableStateOf<String?>(null) }
    var bookToDeleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var bookForAnswerKeyId by rememberSaveable { mutableStateOf<String?>(null) }

    val bookToRename = state.books.firstOrNull { it.id == bookToRenameId }
    val bookToDelete = state.books.firstOrNull { it.id == bookToDeleteId }
    val bookForAnswerKey = state.books.firstOrNull { it.id == bookForAnswerKeyId }

    AccessibleScreenScaffold(
        title = stringResource(R.string.library_title),
        screenPaneTitle = stringResource(R.string.pane_library),
        bottomBar = bottomBar
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .accessibleCollection(state.books.size),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                AccessibleButton(
                    onClick = onAddBookClick,
                    onClickLabel = stringResource(R.string.library_add_book_click),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                    Text(stringResource(R.string.library_add_book))
                }
            }

            if (state.importProgress.isRunning) {
                item {
                    val progressMsg = state.importProgress.customStatusText?.takeIf { it.isNotBlank() }
                        ?: stringResource(
                            R.string.library_import_progress_label,
                            state.importProgress.percent,
                            state.importProgress.currentPage
                        )
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { liveRegion = LiveRegionMode.Polite },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(progressMsg, style = MaterialTheme.typography.titleMedium)
                            LinearProgressIndicator(
                                progress = { (state.importProgress.percent / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics {
                                        progressBarRangeInfo = ProgressBarRangeInfo(
                                            current = state.importProgress.percent.toFloat(),
                                            range = 0f..100f
                                        )
                                    }
                            )
                        }
                    }
                }
            }

            if (!state.announcement.isNullOrBlank()) {
                item {
                    LiveAnnouncementBanner(
                        message = state.announcement,
                        isAssertive = state.isError,
                        isError = state.isError
                    )
                }
            }

            if (state.favoriteCount > 0) {
                item {
                    AccessibleOutlinedButton(
                        onClick = onOpenFavorites,
                        onClickLabel = stringResource(R.string.library_favorites_click),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.Bookmark, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                        Text(stringResource(R.string.library_favorites_shortcut, state.favoriteCount))
                    }
                }
            }

            if (state.wrongCount > 0) {
                item {
                    AccessibleOutlinedButton(
                        onClick = { onCreateWrongMix(null) },
                        onClickLabel = stringResource(R.string.library_wrong_pool_click),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                        Text(stringResource(R.string.library_wrong_pool_shortcut, state.wrongCount))
                    }
                }
            }

            if (state.books.isEmpty()) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.library_empty_title),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.semantics { heading() }
                            )
                            Text(
                                text = stringResource(R.string.library_empty_desc),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(state.books, key = { _, b -> b.id }) { index, book ->
                    val typeLabel = when (book.bookType) {
                        BookType.PRACTICE_EXAM.name -> stringResource(R.string.book_type_practice_exam)
                        BookType.HYBRID_STUDY_TEST.name -> stringResource(R.string.book_type_hybrid)
                        else -> stringResource(R.string.book_type_question_bank)
                    }
                    val summary = stringResource(
                        if (book.hasAnswerKey) R.string.library_book_summary_with_key
                        else R.string.library_book_summary_no_key,
                        book.title,
                        typeLabel,
                        book.totalQuestions
                    )
                    val renameLabel = stringResource(R.string.action_edit_title)
                    val addKeyLabel = stringResource(R.string.action_add_answer_key)
                    val mixWrongLabel = stringResource(R.string.action_create_wrong_mix)
                    val deleteLabel = stringResource(R.string.action_delete)

                    AccessibleCard(
                        summaryDescription = summary,
                        onClickLabel = stringResource(R.string.library_book_open_click, book.title),
                        onClick = { onOpenBook(book.id) },
                        modifier = Modifier.accessibleCollectionItem(index),
                        secondaryActions = listOf(
                            CardActionItem(renameLabel) {
                                bookToRenameId = book.id
                                renameText = book.title
                                renameError = null
                            },
                            CardActionItem(addKeyLabel) {
                                bookForAnswerKeyId = book.id
                            },
                            CardActionItem(mixWrongLabel) {
                                onCreateWrongMix(book.id)
                            },
                            CardActionItem(deleteLabel) {
                                bookToDeleteId = book.id
                            }
                        )
                    ) {
                        Text(
                            text = book.title,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.semantics { heading() }
                        )
                        Text(
                            text = stringResource(
                                R.string.library_book_meta_subtitle,
                                typeLabel,
                                book.totalQuestions,
                                book.sourceFormat
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (book.isSample) {
                            Text(
                                text = stringResource(R.string.library_sample_badge),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (!book.hasAnswerKey) {
                            Text(
                                text = stringResource(R.string.book_detail_no_answer_key_warning),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }

    bookToRename?.let { book ->
        val errMsg = stringResource(R.string.library_rename_error)
        val dialogTitle = stringResource(R.string.library_rename_dialog_title)
        AlertDialog(
            onDismissRequest = { bookToRenameId = null },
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
                        if (renameText.isBlank()) {
                            renameError = errMsg
                        } else {
                            onRenameBook(book.id, renameText)
                            bookToRenameId = null
                        }
                    },
                    onClickLabel = stringResource(R.string.save_click_label)
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                AccessibleTextButton(
                    onClick = { bookToRenameId = null },
                    onClickLabel = stringResource(R.string.cancel_click_label)
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    bookToDelete?.let { book ->
        val dialogTitle = stringResource(R.string.library_delete_book_title)
        AlertDialog(
            onDismissRequest = { bookToDeleteId = null },
            modifier = Modifier.semantics { paneTitle = dialogTitle },
            title = { Text(dialogTitle, modifier = Modifier.semantics { heading() }) },
            text = { Text(stringResource(R.string.library_delete_book_message, book.title)) },
            confirmButton = {
                AccessibleButton(
                    onClick = {
                        onDeleteBook(book.id)
                        bookToDeleteId = null
                    },
                    onClickLabel = stringResource(R.string.delete_click_label)
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                AccessibleTextButton(
                    onClick = { bookToDeleteId = null },
                    onClickLabel = stringResource(R.string.cancel_click_label)
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    bookForAnswerKey?.let { book ->
        AnswerKeyDialog(
            onDismiss = { bookForAnswerKeyId = null },
            onSaveRawKey = { raw -> onApplyAnswerKey(book.id, raw) }
        )
    }

    state.importReport?.let { report ->
        ImportReportDialog(
            report = report,
            onOpenBook = {
                onDismissImportReport()
                onOpenBook(report.bookId)
            },
            onDismiss = onDismissImportReport
        )
    }
}

@Composable
fun ImportReportDialog(
    report: com.engelsizhazirlik.app.domain.model.ImportSummaryReport,
    onOpenBook: () -> Unit,
    onDismiss: () -> Unit
) {
    val dialogPaneTitle = stringResource(R.string.pane_import_report)
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.semantics { paneTitle = dialogPaneTitle },
        title = {
            Text(
                text = stringResource(R.string.import_report_title),
                modifier = Modifier.semantics { heading() }
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = report.bookTitle,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    text = if (report.totalAudioFilesListened > 0) {
                        stringResource(
                            R.string.import_report_audio_summary_line,
                            report.totalAudioFilesListened,
                            report.methodUsed
                        )
                    } else {
                        stringResource(
                            R.string.import_report_summary_line,
                            report.totalPagesScanned,
                            report.methodUsed
                        )
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
                if (report.totalAudioFilesListened > 0 && report.totalPagesScanned > 0) {
                    Text(
                        text = stringResource(
                            R.string.import_report_summary_line,
                            report.totalPagesScanned,
                            report.methodUsed
                        ),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                if (report.ocrPagesCount > 0) {
                    Text(
                        text = stringResource(R.string.import_report_ocr_line, report.ocrPagesCount),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                if (!report.warningMessage.isNullOrBlank()) {
                    LiveAnnouncementBanner(
                        message = report.warningMessage,
                        isAssertive = true,
                        isError = true
                    )
                }
                Text(
                    text = stringResource(R.string.import_report_sections_heading),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .semantics { heading() }
                )
                report.sections.forEach { sec ->
                    val rowText = if (sec.type == com.engelsizhazirlik.app.domain.model.SectionType.STUDY_NOTE.name) {
                        stringResource(R.string.import_report_section_study_row, sec.title)
                    } else {
                        stringResource(R.string.import_report_section_question_row, sec.title, sec.questionCount)
                    }
                    Text(text = "• $rowText", style = MaterialTheme.typography.bodyMedium)
                }
                Text(
                    text = stringResource(R.string.import_report_total_questions, report.totalQuestions),
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = stringResource(R.string.import_report_key_line, report.answerKeyStatus),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        },
        confirmButton = {
            AccessibleButton(
                onClick = onOpenBook,
                onClickLabel = stringResource(R.string.import_report_open_book_click)
            ) {
                Text(stringResource(R.string.import_report_open_book))
            }
        },
        dismissButton = {
            AccessibleTextButton(
                onClick = onDismiss,
                onClickLabel = stringResource(R.string.close_click_label)
            ) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}
