package com.engelsizhazirlik.app.ui.screens.quiz

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.engelsizhazirlik.app.R
import com.engelsizhazirlik.app.accessibility.QuizKeyboardShortcutHandler
import com.engelsizhazirlik.app.accessibility.traversalOrder
import com.engelsizhazirlik.app.domain.model.StudyMode
import com.engelsizhazirlik.app.ui.components.AccessibleButton
import com.engelsizhazirlik.app.ui.components.AccessibleOutlinedButton
import com.engelsizhazirlik.app.ui.components.AccessibleScreenScaffold
import com.engelsizhazirlik.app.ui.components.AccessibleTextButton
import com.engelsizhazirlik.app.ui.components.AccessibleTextField
import com.engelsizhazirlik.app.ui.components.LiveAnnouncementBanner
import com.engelsizhazirlik.app.ui.components.OptionVisualFeedback
import com.engelsizhazirlik.app.ui.components.SpokenText
import java.io.File

@Composable
fun QuizRoute(
    attemptId: String,
    onExitToLibrary: () -> Unit,
    onOpenResult: (String) -> Unit,
    viewModel: QuizViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val view = LocalView.current

    LaunchedEffect(attemptId) {
        viewModel.loadAttempt(attemptId)
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                viewModel.syncTimerWithWallClock()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(state.finishedAttemptId) {
        val finished = state.finishedAttemptId
        if (finished != null) {
            viewModel.onFinishedNavigationConsumed()
            onOpenResult(finished)
        }
    }

    QuizScreenContent(
        state = state,
        onSelectOption = { idx -> viewModel.selectOption(idx, view) },
        onPrevQuestion = viewModel::prevQuestion,
        onNextQuestion = viewModel::nextQuestion,
        onJumpToQuestion = viewModel::goToQuestion,
        onJumpToFirstBlank = viewModel::jumpToFirstBlank,
        onToggleFlag = viewModel::toggleFlag,
        onToggleFavorite = viewModel::toggleFavorite,
        onSaveNote = viewModel::saveNote,
        onDescribeFigure = viewModel::describeCurrentFigure,
        onAnnounce = viewModel::announceText,
        onFinishAttempt = viewModel::finishAttempt,
        onConfirmExit = onExitToLibrary
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuizScreenContent(
    state: QuizUiState,
    onSelectOption: (Int) -> Unit,
    onPrevQuestion: () -> Unit,
    onNextQuestion: () -> Unit,
    onJumpToQuestion: (Int) -> Unit,
    onJumpToFirstBlank: () -> Unit,
    onToggleFlag: () -> Unit,
    onToggleFavorite: () -> Unit,
    onSaveNote: (String) -> Unit,
    onDescribeFigure: () -> Unit,
    onAnnounce: (String) -> Unit,
    onFinishAttempt: () -> Unit,
    onConfirmExit: () -> Unit
) {
    var showMapDialog by rememberSaveable { mutableStateOf(false) }
    var showExitDialog by rememberSaveable { mutableStateOf(false) }
    var showSharedPassageDialog by rememberSaveable { mutableStateOf(false) }
    var showNoteDialog by rememberSaveable { mutableStateOf(false) }
    var noteDraft by rememberSaveable { mutableStateOf("") }

    val questionHeadingFocusRequester = remember { FocusRequester() }
    val scrollState = rememberScrollState()

    val question = state.currentQuestion
    val options = state.currentOptions
    val answer = state.currentAnswer
    val totalCount = state.questions.size
    val isLastQuestion = totalCount > 0 && state.currentIndex == totalCount - 1
    val blankCount = state.blankIndices.size

    BackHandler { showExitDialog = true }

    val currentOnSelectOption by rememberUpdatedState(onSelectOption)
    val currentOnPrevQuestion by rememberUpdatedState(onPrevQuestion)
    val currentOnNextQuestion by rememberUpdatedState(onNextQuestion)
    val currentOnToggleFlag by rememberUpdatedState(onToggleFlag)
    val currentShowNoteDialog by rememberUpdatedState(showNoteDialog)

    val hostView = LocalView.current
    androidx.compose.runtime.DisposableEffect(hostView) {
        val prevFocusable = hostView.isFocusable
        val prevFocusableInTouch = hostView.isFocusableInTouchMode
        hostView.isFocusable = true
        hostView.isFocusableInTouchMode = true
        hostView.requestFocus()
        hostView.setOnKeyListener { _, _, event ->
            QuizKeyboardShortcutHandler.handleKeyEvent(
                nativeKeyEvent = event,
                ignoreShortcuts = currentShowNoteDialog,
                onSelectOption = currentOnSelectOption,
                onPrevQuestion = currentOnPrevQuestion,
                onNextQuestion = currentOnNextQuestion,
                onToggleFlag = currentOnToggleFlag,
                onOpenQuestionMap = { showMapDialog = true }
            )
        }
        onDispose {
            hostView.setOnKeyListener(null)
            hostView.isFocusable = prevFocusable
            hostView.isFocusableInTouchMode = prevFocusableInTouch
        }
    }

    val remainingMinutes = state.remainingSeconds / 60
    val remainingSecs = state.remainingSeconds % 60
    val timerText = if (state.hasTimer) {
        if (state.remainingSeconds == 0) stringResource(R.string.quiz_remaining_time_zero)
        else stringResource(R.string.quiz_remaining_time, remainingMinutes, remainingSecs)
    } else {
        stringResource(R.string.custom_no_timer)
    }

    val customNextLabel = stringResource(R.string.custom_next_question)
    val customPrevLabel = stringResource(R.string.custom_prev_question)
    val customRepeatLabel = stringResource(R.string.custom_repeat_question)
    val customStemLabel = stringResource(R.string.custom_jump_stem)
    val customSharedLabel = stringResource(R.string.custom_read_shared)
    val customMapLabel = stringResource(R.string.custom_goto_map)
    val customFlagLabel = stringResource(R.string.custom_toggle_flag)
    val customTimeLabel = stringResource(R.string.custom_read_time)

    val customActionList = buildList {
        add(CustomAccessibilityAction(customNextLabel) { onNextQuestion(); true })
        add(CustomAccessibilityAction(customPrevLabel) { onPrevQuestion(); true })
        add(CustomAccessibilityAction(customRepeatLabel) {
            question?.let { onAnnounce(it.spokenText) }
            true
        })
        add(CustomAccessibilityAction(customStemLabel) {
            question?.let { onAnnounce(it.questionStemOnlySpoken.ifBlank { it.spokenText }) }
            true
        })
        if (!question?.sharedPassageText.isNullOrBlank()) {
            add(CustomAccessibilityAction(customSharedLabel) {
                showSharedPassageDialog = true
                true
            })
        }
        add(CustomAccessibilityAction(customMapLabel) {
            showMapDialog = true
            true
        })
        add(CustomAccessibilityAction(customFlagLabel) {
            onToggleFlag()
            true
        })
        add(CustomAccessibilityAction(customTimeLabel) {
            onAnnounce(timerText)
            true
        })
    }

    val progressTitle = stringResource(R.string.quiz_progress, state.currentIndex + 1, totalCount.coerceAtLeast(1))

    AccessibleScreenScaffold(
        title = progressTitle,
        screenPaneTitle = stringResource(R.string.pane_quiz),
        onNavigateBack = { showExitDialog = true },
        topBarActions = {
            AccessibleTextButton(
                onClick = { showMapDialog = true },
                onClickLabel = stringResource(R.string.quiz_goto_map_click)
            ) {
                Text(stringResource(R.string.quiz_goto_map))
            }
            if (state.hasTimer) {
                // CRITICAL: Intentionally NO liveRegion so countdown ticks never interrupt reading!
                Text(
                    text = timerText,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(end = 12.dp)
                )
            }
        },
        bottomBar = {
            androidx.compose.material3.Surface(
                tonalElevation = 3.dp,
                shadowElevation = 4.dp,
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isLastQuestion && blankCount > 0) {
                        AccessibleOutlinedButton(
                            onClick = onJumpToFirstBlank,
                            onClickLabel = stringResource(R.string.quiz_blank_return_click),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.quiz_blank_return_button, blankCount))
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AccessibleOutlinedButton(
                            onClick = onPrevQuestion,
                            onClickLabel = stringResource(R.string.custom_prev_question),
                            enabled = state.currentIndex > 0,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.quiz_prev))
                        }
                        AccessibleOutlinedButton(
                            onClick = onToggleFlag,
                            onClickLabel = stringResource(
                                if (answer?.isFlagged == true) R.string.quiz_unflag_click else R.string.quiz_flag_click
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                stringResource(
                                    if (answer?.isFlagged == true) R.string.quiz_flagged else R.string.quiz_flag
                                )
                            )
                        }
                        AccessibleButton(
                            onClick = if (isLastQuestion) onFinishAttempt else onNextQuestion,
                            onClickLabel = stringResource(
                                if (isLastQuestion) R.string.quiz_finish else R.string.custom_next_question
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(if (isLastQuestion) R.string.quiz_finish else R.string.quiz_next))
                        }
                    }
                }
            }
        },
        modifier = Modifier
            .onPreviewKeyEvent { keyEvent ->
                QuizKeyboardShortcutHandler.handleKeyEvent(
                    nativeKeyEvent = keyEvent.nativeKeyEvent,
                    ignoreShortcuts = showNoteDialog,
                    onSelectOption = onSelectOption,
                    onPrevQuestion = onPrevQuestion,
                    onNextQuestion = onNextQuestion,
                    onToggleFlag = onToggleFlag,
                    onOpenQuestionMap = { showMapDialog = true }
                )
            }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .semantics {
                    isTraversalGroup = true
                    customActions = customActionList
                }
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!state.hasAnyAnswerKey && state.questions.isNotEmpty()) {
                LiveAnnouncementBanner(
                    message = stringResource(R.string.quiz_no_key_notice),
                    isAssertive = false
                )
            }

            if (!state.announcement.isNullOrBlank()) {
                LiveAnnouncementBanner(
                    message = state.announcement,
                    isAssertive = state.announcementIsAssertive
                )
            }

            if (question != null) {
                Text(
                    text = progressTitle,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .traversalOrder(1f)
                        .focusRequester(questionHeadingFocusRequester)
                        .focusable()
                        .semantics { heading() }
                )

                LaunchedEffect(question.id, state.focusTriggerCounter) {
                    if (state.focusTriggerCounter > 0) {
                        scrollState.scrollTo(0)
                    }
                    withFrameNanos { }
                    runCatching { questionHeadingFocusRequester.requestFocus() }
                }

                FlowRow(
                    modifier = Modifier.traversalOrder(2f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!question.sharedPassageText.isNullOrBlank()) {
                        AccessibleOutlinedButton(
                            onClick = { showSharedPassageDialog = true },
                            onClickLabel = stringResource(R.string.quiz_read_shared_passage_click)
                        ) {
                            Text(stringResource(R.string.quiz_read_shared_passage))
                        }
                    }

                    if (question.displayText.length >= 120) {
                        AccessibleOutlinedButton(
                            onClick = { onAnnounce(question.questionStemOnlySpoken.ifBlank { question.spokenText }) },
                            onClickLabel = stringResource(R.string.quiz_jump_to_stem_click)
                        ) {
                            Text(stringResource(R.string.quiz_jump_to_stem))
                        }
                    }

                    AccessibleOutlinedButton(
                        onClick = onToggleFavorite,
                        onClickLabel = stringResource(
                            if (question.isFavorite) R.string.quiz_favorite_remove_click
                            else R.string.quiz_favorite_add_click
                        )
                    ) {
                        Text(
                            if (question.isFavorite) "★ ${stringResource(R.string.quiz_favorite)}"
                            else stringResource(R.string.quiz_favorite)
                        )
                    }

                    AccessibleOutlinedButton(
                        onClick = {
                            noteDraft = question.userNote
                            showNoteDialog = true
                        },
                        onClickLabel = stringResource(R.string.quiz_note_click)
                    ) {
                        Text(stringResource(R.string.quiz_note_button))
                    }
                }

                if (question.hasVisualFigure) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.quiz_visual_warning),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            val figPath = question.croppedFigurePath
                            if (!figPath.isNullOrBlank() && File(figPath).exists()) {
                                val bitmap = remember(figPath) { decodeSampledBitmap(figPath, maxDimensionPx = 1600) }
                                if (bitmap != null) {
                                    Image(
                                        bitmap = bitmap.asImageBitmap(),
                                        contentDescription = stringResource(R.string.quiz_figure_preview_desc),
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 220.dp)
                                    )
                                }
                            }
                            if (state.hasAiKey && !figPath.isNullOrBlank()) {
                                AccessibleButton(
                                    onClick = onDescribeFigure,
                                    onClickLabel = stringResource(R.string.quiz_describe_figure_click),
                                    enabled = !state.visualDescriptionLoading
                                ) {
                                    Text(
                                        if (state.visualDescriptionLoading) stringResource(R.string.ai_loading)
                                        else stringResource(R.string.quiz_describe_figure)
                                    )
                                }
                            }
                            if (!question.visualDescriptionCache.isNullOrBlank()) {
                                Text(
                                    text = question.visualDescriptionCache,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                        }
                    }
                }

                // SpokenText preserves TalkBack/Jieshuo character/word/sentence granularity
                SpokenText(
                    displayText = question.displayText,
                    spokenText = question.spokenText,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier
                        .fillMaxWidth()
                        .traversalOrder(3f)
                )

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    options.forEachIndexed { idx, option ->
                        val isSelected = answer?.selectedOptionIndex == idx
                        val feedback = if (state.settings.studyMode == StudyMode.INSTANT_CHECK &&
                            isSelected && question.correctOptionIndex != null
                        ) {
                            if (idx == question.correctOptionIndex) OptionVisualFeedback.CORRECT
                            else OptionVisualFeedback.WRONG
                        } else {
                            OptionVisualFeedback.NONE
                        }
                        com.engelsizhazirlik.app.ui.components.AccessibleOptionButton(
                            label = option.label,
                            displayText = option.displayText,
                            spokenText = option.spokenText,
                            isSelected = isSelected,
                            feedback = feedback,
                            onClick = { onSelectOption(idx) },
                            modifier = Modifier.traversalOrder(4f + idx)
                        )
                    }
                }
            }
        }
    }

    if (showMapDialog) {
        val mapItems = remember(state.questions, state.answersByQuestionId, state.optionsByQuestionId) {
            state.buildMapItems()
        }
        QuestionMapDialog(
            items = mapItems,
            onSelectQuestion = onJumpToQuestion,
            onDismiss = { showMapDialog = false }
        )
    }

    val sharedPassageForDialog = question?.sharedPassageText
    if (showSharedPassageDialog && !sharedPassageForDialog.isNullOrBlank()) {
        val passageTitle = stringResource(R.string.quiz_shared_passage_title)
        AlertDialog(
            onDismissRequest = { showSharedPassageDialog = false },
            modifier = Modifier.semantics { paneTitle = passageTitle },
            title = { Text(passageTitle, modifier = Modifier.semantics { heading() }) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    SpokenText(
                        displayText = sharedPassageForDialog,
                        spokenText = question?.sharedPassageSpoken ?: sharedPassageForDialog,
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            },
            confirmButton = {
                AccessibleTextButton(
                    onClick = { showSharedPassageDialog = false },
                    onClickLabel = stringResource(R.string.close_click_label)
                ) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }

    if (showNoteDialog && question != null) {
        val noteTitle = stringResource(R.string.quiz_note_dialog_title)
        AlertDialog(
            onDismissRequest = { showNoteDialog = false },
            modifier = Modifier.semantics { paneTitle = noteTitle },
            title = { Text(noteTitle, modifier = Modifier.semantics { heading() }) },
            text = {
                AccessibleTextField(
                    value = noteDraft,
                    onValueChange = { noteDraft = it },
                    label = stringResource(R.string.quiz_note_field_label),
                    singleLine = false,
                    minLines = 3,
                    enableVoiceDictation = true
                )
            },
            confirmButton = {
                AccessibleButton(
                    onClick = {
                        onSaveNote(noteDraft)
                        showNoteDialog = false
                    },
                    onClickLabel = stringResource(R.string.save_click_label)
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                AccessibleTextButton(
                    onClick = { showNoteDialog = false },
                    onClickLabel = stringResource(R.string.cancel_click_label)
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showExitDialog) {
        val exitTitle = stringResource(R.string.quiz_exit_title)
        AlertDialog(
            onDismissRequest = { showExitDialog = false },
            modifier = Modifier.semantics { paneTitle = exitTitle },
            title = { Text(exitTitle, modifier = Modifier.semantics { heading() }) },
            text = { Text(stringResource(R.string.quiz_exit_message)) },
            confirmButton = {
                AccessibleButton(
                    onClick = {
                        showExitDialog = false
                        onConfirmExit()
                    },
                    onClickLabel = stringResource(R.string.quiz_exit_confirm)
                ) {
                    Text(stringResource(R.string.quiz_exit_confirm))
                }
            },
            dismissButton = {
                AccessibleOutlinedButton(
                    onClick = { showExitDialog = false },
                    onClickLabel = stringResource(R.string.quiz_exit_stay)
                ) {
                    Text(stringResource(R.string.quiz_exit_stay))
                }
            }
        )
    }
}

private fun decodeSampledBitmap(path: String, maxDimensionPx: Int): android.graphics.Bitmap? {
    return runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sampleSize = 1
        while ((bounds.outWidth / sampleSize) > maxDimensionPx ||
            (bounds.outHeight / sampleSize) > maxDimensionPx
        ) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
        }
        BitmapFactory.decodeFile(path, opts)
    }.getOrNull()
}
