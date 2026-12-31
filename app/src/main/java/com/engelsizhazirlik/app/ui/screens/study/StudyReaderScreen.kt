package com.engelsizhazirlik.app.ui.screens.study

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.engelsizhazirlik.app.R
import com.engelsizhazirlik.app.audio.StudyTtsState
import com.engelsizhazirlik.app.data.local.SectionEntity
import com.engelsizhazirlik.app.ui.components.AccessibleButton
import com.engelsizhazirlik.app.ui.components.AccessibleOutlinedButton
import com.engelsizhazirlik.app.ui.components.AccessibleScreenScaffold
import com.engelsizhazirlik.app.ui.components.LiveAnnouncementBanner
import com.engelsizhazirlik.app.ui.components.SpokenText
import java.util.Locale

@Composable
fun StudyReaderRoute(
    sectionId: String,
    onNavigateBack: () -> Unit,
    viewModel: StudyReaderViewModel = hiltViewModel()
) {
    LaunchedEffect(sectionId) {
        viewModel.loadSection(sectionId)
    }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE ||
                event == androidx.lifecycle.Lifecycle.Event.ON_STOP
            ) {
                viewModel.onLifecyclePaused()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val section by viewModel.section.collectAsStateWithLifecycle()
    val ttsState by viewModel.ttsState.collectAsStateWithLifecycle()

    StudyReaderScreenContent(
        section = section,
        ttsState = ttsState,
        onNavigateBack = onNavigateBack,
        onPlayFromBeginning = viewModel::playFromBeginning,
        onPause = viewModel::pause,
        onResume = viewModel::resume,
        onStop = viewModel::stop,
        onDecreaseSpeed = { viewModel.adjustSpeed(-0.25f) },
        onIncreaseSpeed = { viewModel.adjustSpeed(0.25f) },
        onFocusChanged = viewModel::onAccessibilityFocusMoved
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudyReaderScreenContent(
    section: SectionEntity?,
    ttsState: StudyTtsState,
    onNavigateBack: () -> Unit,
    onPlayFromBeginning: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onDecreaseSpeed: () -> Unit,
    onIncreaseSpeed: () -> Unit,
    onFocusChanged: () -> Unit
) {
    val speedFormatted = String.format(Locale.forLanguageTag("tr-TR"), "%.2fx", ttsState.speechRate)

    AccessibleScreenScaffold(
        title = section?.title ?: stringResource(R.string.pane_study_reader),
        screenPaneTitle = stringResource(R.string.pane_study_reader),
        onNavigateBack = onNavigateBack
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.study_speed_label, speedFormatted),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() }
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        when {
                            ttsState.isPlaying -> {
                                AccessibleButton(
                                    onClick = onPause,
                                    onClickLabel = stringResource(R.string.study_pause)
                                ) { Text(stringResource(R.string.study_pause)) }
                            }
                            ttsState.isPaused -> {
                                AccessibleButton(
                                    onClick = onResume,
                                    onClickLabel = stringResource(R.string.study_resume)
                                ) { Text(stringResource(R.string.study_resume)) }
                            }
                            else -> {
                                AccessibleButton(
                                    onClick = onPlayFromBeginning,
                                    onClickLabel = stringResource(R.string.study_listen_all)
                                ) { Text(stringResource(R.string.study_listen_all)) }
                            }
                        }

                        if (ttsState.isPlaying || ttsState.isPaused) {
                            AccessibleOutlinedButton(
                                onClick = onStop,
                                onClickLabel = stringResource(R.string.study_stop)
                            ) { Text(stringResource(R.string.study_stop)) }
                        }

                        AccessibleOutlinedButton(
                            onClick = onDecreaseSpeed,
                            onClickLabel = stringResource(R.string.study_speed_decrease)
                        ) { Text("-0,25x") }

                        AccessibleOutlinedButton(
                            onClick = onIncreaseSpeed,
                            onClickLabel = stringResource(R.string.study_speed_increase)
                        ) { Text("+0,25x") }
                    }
                }
            }

            if (!ttsState.statusMessage.isNullOrBlank()) {
                LiveAnnouncementBanner(message = ttsState.statusMessage)
            }

            if (section != null) {
                val paragraphs = section.studyContentDisplay.split(Regex("""\n\n+"""))
                val spokenParagraphs = section.studyContentSpoken.split(Regex("""\n\n+"""))
                paragraphs.forEachIndexed { idx, para ->
                    val spokenPara = spokenParagraphs.getOrElse(idx) { para }
                    val looksLikeHeading = para.trim().length <= 70 && !para.trim().endsWith(".")
                    SpokenText(
                        displayText = para.trim(),
                        spokenText = spokenPara.trim(),
                        style = if (looksLikeHeading) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                        isHeading = looksLikeHeading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { if (it.hasFocus) onFocusChanged() }
                    )
                }
            }
        }
    }
}
