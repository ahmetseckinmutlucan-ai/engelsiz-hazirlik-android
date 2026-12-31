package com.engelsizhazirlik.app.ui.screens.result

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.engelsizhazirlik.app.R
import com.engelsizhazirlik.app.ui.components.AccessibleButton
import com.engelsizhazirlik.app.ui.components.AccessibleOutlinedButton
import com.engelsizhazirlik.app.ui.components.AccessibleScreenScaffold
import com.engelsizhazirlik.app.ui.components.LiveAnnouncementBanner
import com.engelsizhazirlik.app.ui.components.SpokenText

@Composable
fun WrongReviewRoute(
    attemptId: String,
    onNavigateBack: () -> Unit,
    viewModel: ResultViewModel = hiltViewModel()
) {
    LaunchedEffect(attemptId) {
        viewModel.loadResult(attemptId)
    }
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    WrongReviewScreenContent(
        state = state,
        onNavigateBack = onNavigateBack,
        onPrevWrong = viewModel::prevWrong,
        onNextWrong = viewModel::nextWrong,
        onExplain = viewModel::explainCurrentWrong
    )
}

@Composable
fun WrongReviewScreenContent(
    state: ResultUiState,
    onNavigateBack: () -> Unit,
    onPrevWrong: () -> Unit,
    onNextWrong: () -> Unit,
    onExplain: () -> Unit
) {
    val item = state.currentWrongItem

    AccessibleScreenScaffold(
        title = stringResource(R.string.result_go_wrongs),
        screenPaneTitle = stringResource(R.string.pane_wrong_review),
        onNavigateBack = onNavigateBack,
        bottomBar = {
            if (state.wrongItems.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AccessibleOutlinedButton(
                        onClick = onPrevWrong,
                        onClickLabel = stringResource(R.string.wrong_review_prev),
                        enabled = state.currentWrongIndex > 0,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.wrong_review_prev))
                    }
                    AccessibleButton(
                        onClick = onNextWrong,
                        onClickLabel = stringResource(R.string.wrong_review_next),
                        enabled = state.currentWrongIndex < state.wrongItems.lastIndex,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.wrong_review_next))
                    }
                }
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (item == null) {
                LiveAnnouncementBanner(message = stringResource(R.string.result_no_wrongs))
            } else {
                Text(
                    text = stringResource(
                        R.string.wrong_review_progress,
                        state.currentWrongIndex + 1,
                        state.wrongItems.size,
                        item.displayNumber
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() }
                )

                SpokenText(
                    displayText = item.question.displayText,
                    spokenText = item.question.spokenText,
                    style = MaterialTheme.typography.bodyLarge
                )

                val userOpt = item.userSelectedIndex?.let { item.options.getOrNull(it) }
                val correctOpt = item.question.correctOptionIndex?.let { item.options.getOrNull(it) }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Text(
                        text = if (userOpt != null) {
                            stringResource(R.string.wrong_review_user_answer, "${userOpt.label}) ${userOpt.spokenText}")
                        } else {
                            stringResource(R.string.wrong_review_user_blank)
                        },
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(14.dp)
                    )
                }

                if (correctOpt != null) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                    ) {
                        Text(
                            text = stringResource(
                                R.string.wrong_review_correct_answer,
                                "${correctOpt.label}) ${correctOpt.spokenText}"
                            ),
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }

                if (!state.statusMessage.isNullOrBlank()) {
                    LiveAnnouncementBanner(
                        message = state.statusMessage,
                        isAssertive = state.isError,
                        isError = state.isError
                    )
                }

                if (state.hasAiKey) {
                    AccessibleButton(
                        onClick = onExplain,
                        onClickLabel = stringResource(R.string.ai_explain_click),
                        enabled = !state.aiLoading,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            if (state.aiLoading) stringResource(R.string.ai_loading)
                            else stringResource(R.string.ai_explain_button)
                        )
                    }
                }

                if (!state.aiExplanation.isNullOrBlank()) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.ai_explain_heading),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.semantics { heading() }
                            )
                            Text(
                                text = state.aiExplanation,
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                    }
                }
            }
        }
    }
}
