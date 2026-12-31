package com.engelsizhazirlik.app.ui.screens.result

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import com.engelsizhazirlik.app.domain.model.TargetExam
import com.engelsizhazirlik.app.ui.components.AccessibleButton
import com.engelsizhazirlik.app.ui.components.AccessibleOutlinedButton
import com.engelsizhazirlik.app.ui.components.AccessibleScreenScaffold
import com.engelsizhazirlik.app.ui.components.LiveAnnouncementBanner

@Composable
fun ResultRoute(
    attemptId: String,
    onOpenWrongReview: (String) -> Unit,
    onRetryAttempt: (String) -> Unit,
    onBackToLibrary: () -> Unit,
    viewModel: ResultViewModel = hiltViewModel()
) {
    LaunchedEffect(attemptId) {
        viewModel.loadResult(attemptId)
    }
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    ResultScreenContent(
        state = state,
        onOpenWrongReview = { onOpenWrongReview(attemptId) },
        onRetryTest = { viewModel.retryTest(onRetryAttempt) },
        onBackToLibrary = onBackToLibrary
    )
}

@Composable
fun ResultScreenContent(
    state: ResultUiState,
    onOpenWrongReview: () -> Unit,
    onRetryTest: () -> Unit,
    onBackToLibrary: () -> Unit
) {
    val attempt = state.attempt
    AccessibleScreenScaffold(
        title = stringResource(R.string.result_title),
        screenPaneTitle = stringResource(R.string.pane_result),
        onNavigateBack = onBackToLibrary
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (attempt != null) {
                Text(
                    text = attempt.title,
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() }
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.result_net_label, state.netFormatted),
                            style = MaterialTheme.typography.displaySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.semantics { heading() }
                        )
                        Text(
                            text = stringResource(R.string.result_correct_label, attempt.correctCount),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = stringResource(R.string.result_wrong_label, attempt.wrongCount),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = stringResource(R.string.result_blank_label, attempt.blankCount),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        val ruleText = when {
                            state.targetExam.wrongPerRight <= 0 ->
                                stringResource(R.string.result_rule_no_penalty, state.targetExam.displayName)
                            state.targetExam == TargetExam.LGS ->
                                stringResource(R.string.result_rule_lgs)
                            else ->
                                stringResource(R.string.result_rule_standard, state.targetExam.displayName)
                        }
                        Text(
                            text = ruleText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }

                if (!state.hasAnswerKey) {
                    LiveAnnouncementBanner(
                        message = stringResource(R.string.result_no_answer_key_notice),
                        isError = false
                    )
                } else if (state.wrongItems.isEmpty()) {
                    LiveAnnouncementBanner(message = stringResource(R.string.result_no_wrongs))
                } else {
                    AccessibleButton(
                        onClick = onOpenWrongReview,
                        onClickLabel = stringResource(R.string.result_go_wrongs_click),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("${stringResource(R.string.result_go_wrongs)} (${state.wrongItems.size})")
                    }
                }

                AccessibleOutlinedButton(
                    onClick = onRetryTest,
                    onClickLabel = stringResource(R.string.result_retry_click),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.result_retry_test))
                }

                AccessibleOutlinedButton(
                    onClick = onBackToLibrary,
                    onClickLabel = stringResource(R.string.result_back_library_click),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.result_back_library))
                }
            }
        }
    }
}
