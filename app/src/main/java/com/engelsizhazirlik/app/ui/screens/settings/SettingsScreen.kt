package com.engelsizhazirlik.app.ui.screens.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.engelsizhazirlik.app.R
import com.engelsizhazirlik.app.domain.model.AppThemeMode
import com.engelsizhazirlik.app.domain.model.AutoAdvanceMode
import com.engelsizhazirlik.app.domain.model.LlmProviderType
import com.engelsizhazirlik.app.domain.model.MathSpeechStyle
import com.engelsizhazirlik.app.domain.model.StudyMode
import com.engelsizhazirlik.app.domain.model.TargetExam
import com.engelsizhazirlik.app.ui.components.AccessibleButton
import com.engelsizhazirlik.app.ui.components.AccessibleOutlinedButton
import com.engelsizhazirlik.app.ui.components.AccessibleScreenScaffold
import com.engelsizhazirlik.app.ui.components.AccessibleSwitchRow
import com.engelsizhazirlik.app.ui.components.AccessibleTextButton
import com.engelsizhazirlik.app.ui.components.AccessibleTextField
import com.engelsizhazirlik.app.ui.components.LiveAnnouncementBanner

@Composable
fun SettingsRoute(
    onOpenOnboarding: () -> Unit,
    bottomBar: @Composable () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(state.accountDeletedNavigateOnboarding) {
        if (state.accountDeletedNavigateOnboarding) {
            viewModel.consumeAccountDeletedNav()
            onOpenOnboarding()
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) viewModel.exportBackup(uri)
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importBackup(uri)
    }

    SettingsScreenContent(
        state = state,
        bottomBar = bottomBar,
        onSelectExam = viewModel::setTargetExam,
        onSelectStudyMode = viewModel::setStudyMode,
        onSelectAutoAdvance = viewModel::setAutoAdvanceMode,
        onToggleTimeTracking = viewModel::setTimeTracking,
        onSelectTheme = viewModel::setThemeMode,
        onChangeFontScale = viewModel::setFontScale,
        onToggleCwSound = viewModel::setCorrectWrongSound,
        onToggleGong = viewModel::setGongSound,
        onToggleClickSound = viewModel::setOptionClickSound,
        onToggleHaptic = viewModel::setHaptic,
        onSelectMathStyle = viewModel::setMathSpeechStyle,
        onToggleNegativeHighlight = viewModel::setNegativeStemHighlight,
        onSelectProvider = viewModel::selectProvider,
        onApiKeyChanged = viewModel::onApiKeyDraftChanged,
        onSaveApiKey = viewModel::saveApiKey,
        onTestApiKey = viewModel::testAiConnection,
        onClearApiKey = viewModel::clearApiKey,
        onSelectModel = viewModel::selectModelForCurrentProvider,
        onCustomModelChanged = viewModel::onCustomModelDraftChanged,
        onApplyCustomModel = viewModel::applyCustomModel,
        onOpenSignIn = onOpenOnboarding,
        onSignOut = viewModel::signOut,
        onSyncNow = viewModel::syncNow,
        onExportBackup = { exportLauncher.launch("engelsiz_hazirlik_yedek.json") },
        onImportBackup = { importLauncher.launch(arrayOf("application/json", "*/*")) },
        onDeleteAccountConfirmed = viewModel::deleteAccountPermanently
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreenContent(
    state: SettingsUiState,
    bottomBar: @Composable () -> Unit,
    onSelectExam: (TargetExam) -> Unit,
    onSelectStudyMode: (StudyMode) -> Unit,
    onSelectAutoAdvance: (AutoAdvanceMode) -> Unit,
    onToggleTimeTracking: (Boolean) -> Unit,
    onSelectTheme: (AppThemeMode) -> Unit,
    onChangeFontScale: (Int) -> Unit,
    onToggleCwSound: (Boolean) -> Unit,
    onToggleGong: (Boolean) -> Unit,
    onToggleClickSound: (Boolean) -> Unit,
    onToggleHaptic: (Boolean) -> Unit,
    onSelectMathStyle: (MathSpeechStyle) -> Unit,
    onToggleNegativeHighlight: (Boolean) -> Unit,
    onSelectProvider: (LlmProviderType) -> Unit,
    onApiKeyChanged: (String) -> Unit,
    onSaveApiKey: () -> Unit,
    onTestApiKey: () -> Unit,
    onClearApiKey: () -> Unit,
    onOpenSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onSyncNow: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onDeleteAccountConfirmed: () -> Unit,
    onSelectModel: (String) -> Unit = {},
    onCustomModelChanged: (String) -> Unit = {},
    onApplyCustomModel: () -> Unit = {}
) {
    var showDeleteConfirm by rememberSaveable { mutableStateOf(false) }
    val s = state.settings

    AccessibleScreenScaffold(
        title = stringResource(R.string.settings_title),
        screenPaneTitle = stringResource(R.string.pane_settings),
        bottomBar = bottomBar
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!state.statusMessage.isNullOrBlank()) {
                item {
                    LiveAnnouncementBanner(
                        message = state.statusMessage,
                        isAssertive = state.isError,
                        isError = state.isError
                    )
                }
            }

            // 1. Hedef Sınavım
            item {
                SectionHeader(
                    title = stringResource(R.string.settings_section_exam),
                    description = stringResource(R.string.settings_section_exam_desc)
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TargetExam.entries.forEach { exam ->
                        val label = when (exam) {
                            TargetExam.EKPSS -> stringResource(R.string.exam_ekpss)
                            TargetExam.YKS -> stringResource(R.string.exam_yks)
                            TargetExam.LGS -> stringResource(R.string.exam_lgs)
                            TargetExam.KPSS -> stringResource(R.string.exam_kpss)
                            TargetExam.ALES -> stringResource(R.string.exam_ales)
                            TargetExam.DGS -> stringResource(R.string.exam_dgs)
                            TargetExam.YDS -> stringResource(R.string.exam_yds)
                            TargetExam.OTHER -> stringResource(R.string.exam_other)
                        }
                        SelectableChipButton(
                            label = label,
                            selected = s.targetExam == exam,
                            onClick = { onSelectExam(exam) },
                            onClickLabel = stringResource(R.string.settings_select_exam_click, label)
                        )
                    }
                }
            }

            item { HorizontalDivider() }

            // 2. Çalışma Modu
            item {
                SectionHeader(title = stringResource(R.string.settings_section_study_mode))
                OptionChoiceColumn(
                    firstLabel = stringResource(R.string.settings_mode_exam),
                    firstDesc = stringResource(R.string.settings_mode_exam_desc),
                    firstSelected = s.studyMode == StudyMode.EXAM,
                    onFirstClick = { onSelectStudyMode(StudyMode.EXAM) },
                    secondLabel = stringResource(R.string.settings_mode_instant),
                    secondDesc = stringResource(R.string.settings_mode_instant_desc),
                    secondSelected = s.studyMode == StudyMode.INSTANT_CHECK,
                    onSecondClick = { onSelectStudyMode(StudyMode.INSTANT_CHECK) }
                )
            }

            item { HorizontalDivider() }

            // 3. Şık Seçimi Sonrası Geçiş
            item {
                SectionHeader(title = stringResource(R.string.settings_section_advance))
                OptionChoiceColumn(
                    firstLabel = stringResource(R.string.settings_advance_stay),
                    firstDesc = stringResource(R.string.settings_advance_stay_desc),
                    firstSelected = s.autoAdvanceMode == AutoAdvanceMode.STAY_ON_QUESTION,
                    onFirstClick = { onSelectAutoAdvance(AutoAdvanceMode.STAY_ON_QUESTION) },
                    secondLabel = stringResource(R.string.settings_advance_auto),
                    secondDesc = stringResource(R.string.settings_advance_auto_desc),
                    secondSelected = s.autoAdvanceMode == AutoAdvanceMode.AUTO_NEXT_QUESTION,
                    onSecondClick = { onSelectAutoAdvance(AutoAdvanceMode.AUTO_NEXT_QUESTION) }
                )
            }

            item { HorizontalDivider() }

            // 4. Süre Takibi
            item {
                SectionHeader(title = stringResource(R.string.settings_section_timer))
                AccessibleSwitchRow(
                    title = stringResource(R.string.settings_timer_toggle),
                    description = stringResource(R.string.settings_timer_desc),
                    checked = s.timeTrackingEnabled,
                    onCheckedChange = onToggleTimeTracking
                )
            }

            item { HorizontalDivider() }

            // 5. Görünüm ve Az Gören Ayarları
            item {
                SectionHeader(title = stringResource(R.string.settings_section_appearance))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppThemeMode.entries.forEach { mode ->
                            val label = when (mode) {
                                AppThemeMode.SYSTEM_DEFAULT -> stringResource(R.string.settings_theme_system)
                                AppThemeMode.HIGH_CONTRAST_LIGHT -> stringResource(R.string.settings_theme_hc_light)
                                AppThemeMode.HIGH_CONTRAST_DARK -> stringResource(R.string.settings_theme_hc_dark)
                                AppThemeMode.HIGH_CONTRAST_YELLOW_BLACK -> stringResource(R.string.settings_theme_yellow_black)
                            }
                            SelectableChipButton(
                                label = label,
                                selected = s.themeMode == mode,
                                onClick = { onSelectTheme(mode) },
                                onClickLabel = stringResource(R.string.settings_select_theme_click, label)
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.settings_font_scale_label, s.fontScalePercent),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AccessibleOutlinedButton(
                            onClick = { onChangeFontScale((s.fontScalePercent - 15).coerceAtLeast(85)) },
                            onClickLabel = stringResource(R.string.settings_font_decrease)
                        ) { Text(stringResource(R.string.settings_font_decrease)) }

                        AccessibleOutlinedButton(
                            onClick = { onChangeFontScale(100) },
                            onClickLabel = stringResource(R.string.settings_font_reset)
                        ) { Text(stringResource(R.string.settings_font_reset)) }

                        AccessibleOutlinedButton(
                            onClick = { onChangeFontScale((s.fontScalePercent + 15).coerceAtMost(200)) },
                            onClickLabel = stringResource(R.string.settings_font_increase)
                        ) { Text(stringResource(R.string.settings_font_increase)) }
                    }
                }
            }

            item { HorizontalDivider() }

            // 6. Ses Efektleri ve Titreşim
            item {
                SectionHeader(title = stringResource(R.string.settings_section_audio))
                AccessibleSwitchRow(
                    title = stringResource(R.string.settings_sound_cw),
                    description = stringResource(R.string.settings_sound_cw_desc),
                    checked = s.correctWrongSoundEnabled,
                    onCheckedChange = onToggleCwSound
                )
                AccessibleSwitchRow(
                    title = stringResource(R.string.settings_sound_gong),
                    description = stringResource(R.string.settings_sound_gong_desc),
                    checked = s.gongSoundEnabled,
                    onCheckedChange = onToggleGong
                )
                AccessibleSwitchRow(
                    title = stringResource(R.string.settings_sound_click),
                    description = stringResource(R.string.settings_sound_click_desc),
                    checked = s.optionClickSoundEnabled,
                    onCheckedChange = onToggleClickSound
                )
                AccessibleSwitchRow(
                    title = stringResource(R.string.settings_haptic),
                    description = stringResource(R.string.settings_haptic_desc),
                    checked = s.hapticEnabled,
                    onCheckedChange = onToggleHaptic
                )
            }

            item { HorizontalDivider() }

            // 7. Matematik ve Sınav Okuma Ayarları
            item {
                SectionHeader(title = stringResource(R.string.settings_section_speech))
                OptionChoiceColumn(
                    firstLabel = stringResource(R.string.settings_math_concise),
                    firstDesc = stringResource(R.string.settings_math_concise_desc),
                    firstSelected = s.mathSpeechStyle == MathSpeechStyle.CONCISE,
                    onFirstClick = { onSelectMathStyle(MathSpeechStyle.CONCISE) },
                    secondLabel = stringResource(R.string.settings_math_detailed),
                    secondDesc = stringResource(R.string.settings_math_detailed_desc),
                    secondSelected = s.mathSpeechStyle == MathSpeechStyle.DETAILED,
                    onSecondClick = { onSelectMathStyle(MathSpeechStyle.DETAILED) }
                )
                AccessibleSwitchRow(
                    title = stringResource(R.string.settings_negative_stem),
                    description = stringResource(R.string.settings_negative_stem_desc),
                    checked = s.negativeStemHighlightEnabled,
                    onCheckedChange = onToggleNegativeHighlight
                )
            }

            item { HorizontalDivider() }

            // 8. Yapay Zeka (API Anahtarı) Ayarları
            item {
                SectionHeader(
                    title = stringResource(R.string.settings_section_ai),
                    description = stringResource(R.string.settings_ai_info)
                )
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LlmProviderType.entries.forEach { provider ->
                            SelectableChipButton(
                                label = provider.displayName,
                                selected = s.selectedLlmProvider == provider,
                                onClick = { onSelectProvider(provider) },
                                onClickLabel = stringResource(R.string.settings_select_provider_click, provider.displayName)
                            )
                        }
                    }

                    AccessibleTextField(
                        value = state.apiKeyDraft,
                        onValueChange = onApiKeyChanged,
                        label = stringResource(R.string.settings_ai_key_label, s.selectedLlmProvider.displayName),
                        errorText = state.apiKeyError,
                        visualTransformation = PasswordVisualTransformation()
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AccessibleButton(
                            onClick = onSaveApiKey,
                            onClickLabel = stringResource(R.string.save_click_label)
                        ) { Text(stringResource(R.string.action_save)) }

                        AccessibleOutlinedButton(
                            onClick = onTestApiKey,
                            onClickLabel = stringResource(R.string.settings_ai_test_click),
                            enabled = !state.aiTestRunning
                        ) {
                            Text(
                                if (state.aiTestRunning) stringResource(R.string.ai_loading)
                                else stringResource(R.string.settings_ai_test_connection)
                            )
                        }

                        if (state.hasSavedKeyForProvider) {
                            AccessibleTextButton(
                                onClick = onClearApiKey,
                                onClickLabel = stringResource(R.string.settings_ai_clear_click)
                            ) { Text(stringResource(R.string.settings_ai_clear_key)) }
                        }
                    }

                    Text(
                        text = stringResource(R.string.settings_ai_active_model, state.activeModel),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Text(
                        text = stringResource(R.string.settings_ai_models_heading),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.semantics { heading() }
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        state.availableModels.forEach { modelId ->
                            SelectableChipButton(
                                label = modelId,
                                selected = state.activeModel == modelId,
                                onClick = { onSelectModel(modelId) },
                                onClickLabel = stringResource(R.string.settings_ai_select_model_click, modelId)
                            )
                        }
                    }

                    AccessibleTextField(
                        value = state.customModelDraft,
                        onValueChange = onCustomModelChanged,
                        label = stringResource(R.string.settings_ai_custom_model_label),
                        errorText = state.customModelError
                    )

                    AccessibleOutlinedButton(
                        onClick = onApplyCustomModel,
                        onClickLabel = stringResource(R.string.settings_ai_apply_model_click)
                    ) {
                        Text(stringResource(R.string.settings_ai_apply_model))
                    }
                }
            }

            item { HorizontalDivider() }

            // 9. Hesap, Yedekleme ve Bulut Eşitleme
            item {
                SectionHeader(
                    title = stringResource(R.string.settings_section_account),
                    description = if (state.user.isGuest) {
                        stringResource(R.string.auth_signed_in_guest)
                    } else {
                        stringResource(R.string.auth_signed_in_as, state.user.email ?: state.user.displayName)
                    }
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.user.isGuest) {
                        AccessibleOutlinedButton(
                            onClick = onOpenSignIn,
                            onClickLabel = stringResource(R.string.auth_email_click),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(stringResource(R.string.auth_email_sign_in)) }
                    } else {
                        AccessibleOutlinedButton(
                            onClick = onSignOut,
                            onClickLabel = stringResource(R.string.auth_sign_out_click),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(stringResource(R.string.auth_sign_out)) }
                    }

                    AccessibleOutlinedButton(
                        onClick = onSyncNow,
                        onClickLabel = stringResource(R.string.settings_sync_click),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.settings_sync_now)) }

                    AccessibleOutlinedButton(
                        onClick = onExportBackup,
                        onClickLabel = stringResource(R.string.settings_export_click),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.settings_export_backup)) }

                    AccessibleOutlinedButton(
                        onClick = onImportBackup,
                        onClickLabel = stringResource(R.string.settings_import_click),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.settings_import_backup)) }

                    AccessibleButton(
                        onClick = { showDeleteConfirm = true },
                        onClickLabel = stringResource(R.string.auth_delete_account_click),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.auth_delete_account))
                    }
                }
            }
        }
    }

    if (showDeleteConfirm) {
        val dialogTitle = stringResource(R.string.auth_delete_confirm_title)
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            modifier = Modifier.semantics { paneTitle = dialogTitle },
            title = { Text(dialogTitle, modifier = Modifier.semantics { heading() }) },
            text = { Text(stringResource(R.string.auth_delete_confirm_message)) },
            confirmButton = {
                AccessibleButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDeleteAccountConfirmed()
                    },
                    onClickLabel = stringResource(R.string.auth_delete_account_click)
                ) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
            dismissButton = {
                AccessibleTextButton(
                    onClick = { showDeleteConfirm = false },
                    onClickLabel = stringResource(R.string.cancel_click_label)
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun SectionHeader(
    title: String,
    description: String? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() }
        )
        if (!description.isNullOrBlank()) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SelectableChipButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    onClickLabel: String
) {
    if (selected) {
        AccessibleButton(onClick = onClick, onClickLabel = onClickLabel) {
            Text("✓ $label")
        }
    } else {
        AccessibleOutlinedButton(onClick = onClick, onClickLabel = onClickLabel) {
            Text(label)
        }
    }
}

@Composable
private fun OptionChoiceColumn(
    firstLabel: String,
    firstDesc: String,
    firstSelected: Boolean,
    onFirstClick: () -> Unit,
    secondLabel: String,
    secondDesc: String,
    secondSelected: Boolean,
    onSecondClick: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SelectableChipButton(
            label = firstLabel,
            selected = firstSelected,
            onClick = onFirstClick,
            onClickLabel = stringResource(R.string.settings_enable_option_click, firstLabel)
        )
        Text(firstDesc, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

        SelectableChipButton(
            label = secondLabel,
            selected = secondSelected,
            onClick = onSecondClick,
            onClickLabel = stringResource(R.string.settings_enable_option_click, secondLabel)
        )
        Text(secondDesc, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
