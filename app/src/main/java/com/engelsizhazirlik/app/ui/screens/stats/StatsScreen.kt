package com.engelsizhazirlik.app.ui.screens.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.engelsizhazirlik.app.ui.components.AccessibleCard
import com.engelsizhazirlik.app.ui.components.AccessibleOutlinedButton
import com.engelsizhazirlik.app.ui.components.AccessibleScreenScaffold
import com.engelsizhazirlik.app.ui.components.LiveAnnouncementBanner
import com.engelsizhazirlik.app.ui.components.accessibleCollection
import com.engelsizhazirlik.app.ui.components.accessibleCollectionItem

@Composable
fun StatsRoute(
    onStartAttempt: (String) -> Unit,
    bottomBar: @Composable () -> Unit,
    viewModel: StatsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    StatsScreenContent(
        state = state,
        bottomBar = bottomBar,
        onStartWeakestTopic = { viewModel.startWeakestTopicTest(onStartAttempt) },
        onStartFavorites = { viewModel.startFavoritesTest(onStartAttempt) },
        onStartTopic = { sectionId -> viewModel.startTopicTest(sectionId, onStartAttempt) }
    )
}

@Composable
fun StatsScreenContent(
    state: StatsUiState,
    bottomBar: @Composable () -> Unit,
    onStartWeakestTopic: () -> Unit,
    onStartFavorites: () -> Unit,
    onStartTopic: (String) -> Unit = { _ -> onStartWeakestTopic() }
) {
    AccessibleScreenScaffold(
        title = stringResource(R.string.stats_title),
        screenPaneTitle = stringResource(R.string.pane_stats),
        bottomBar = bottomBar
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .accessibleCollection(state.topicStats.size),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.stats_overview_heading),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.semantics { heading() }
                        )
                        Text(stringResource(R.string.stats_total_attempts, state.completedAttempts))
                        Text(stringResource(R.string.stats_total_correct, state.totalCorrect))
                        Text(stringResource(R.string.stats_total_wrong, state.totalWrong))
                        Text(stringResource(R.string.stats_total_blank, state.totalBlank))
                    }
                }
            }

            if (!state.statusMessage.isNullOrBlank()) {
                item {
                    LiveAnnouncementBanner(message = state.statusMessage)
                }
            }

            if (state.weakestTopic != null) {
                item {
                    AccessibleButton(
                        onClick = onStartWeakestTopic,
                        onClickLabel = stringResource(R.string.stats_start_weakest_click),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.stats_start_weakest))
                    }
                }
            }

            if (state.favoriteCount > 0) {
                item {
                    AccessibleOutlinedButton(
                        onClick = onStartFavorites,
                        onClickLabel = stringResource(R.string.stats_start_favorites_click),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.stats_start_favorites))
                    }
                }
            }

            item {
                Text(
                    text = stringResource(R.string.stats_topics_heading),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() }
                )
            }

            if (state.topicStats.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.stats_empty),
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            } else {
                itemsIndexed(state.topicStats, key = { _, stat -> stat.sectionId }) { index, stat ->
                    val summary = stringResource(
                        R.string.stats_topic_row,
                        stat.topicTitle,
                        stat.successPercent,
                        stat.correctCount,
                        stat.wrongCount
                    )
                    AccessibleCard(
                        summaryDescription = summary,
                        onClickLabel = stringResource(R.string.stats_start_weakest_click),
                        onClick = { onStartTopic(stat.sectionId) },
                        modifier = Modifier.accessibleCollectionItem(index)
                    ) {
                        Text(
                            text = stat.topicTitle,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
