package com.engelsizhazirlik.app.ui.screens.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.engelsizhazirlik.app.R
import com.engelsizhazirlik.app.data.backup.JsonBackupManager
import com.engelsizhazirlik.app.data.preferences.UserPreferencesRepository
import com.engelsizhazirlik.app.data.remote.llm.LlmError
import com.engelsizhazirlik.app.data.remote.llm.LlmRouter
import com.engelsizhazirlik.app.data.security.EncryptedApiKeyStore
import com.engelsizhazirlik.app.domain.model.AppThemeMode
import com.engelsizhazirlik.app.domain.model.AuthUser
import com.engelsizhazirlik.app.domain.model.AutoAdvanceMode
import com.engelsizhazirlik.app.domain.model.LlmProviderType
import com.engelsizhazirlik.app.domain.model.MathSpeechStyle
import com.engelsizhazirlik.app.domain.model.StudyMode
import com.engelsizhazirlik.app.domain.model.TargetExam
import com.engelsizhazirlik.app.domain.model.UserSettings
import com.engelsizhazirlik.app.domain.repository.AuthRepository
import com.engelsizhazirlik.app.domain.repository.SyncRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val settings: UserSettings = UserSettings(),
    val user: AuthUser = AuthUser("local_guest", null, "Yerel Misafir", true),
    val apiKeyDraft: String = "",
    val apiKeyError: String? = null,
    val customModelDraft: String = "",
    val customModelError: String? = null,
    val hasSavedKeyForProvider: Boolean = false,
    val aiTestRunning: Boolean = false,
    val statusMessage: String? = null,
    val isError: Boolean = false,
    val accountDeletedNavigateOnboarding: Boolean = false
) {
    val activeModel: String
        get() = settings.effectiveModelFor(settings.selectedLlmProvider)

    val availableModels: List<String>
        get() {
            val provider = settings.selectedLlmProvider
            val discovered = settings.discoveredModelsByProvider[provider].orEmpty()
            return (listOf(activeModel) + discovered + provider.fallbackModels)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
        }
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesRepository: UserPreferencesRepository,
    private val apiKeyStore: EncryptedApiKeyStore,
    private val llmRouter: LlmRouter,
    private val backupManager: JsonBackupManager,
    private val authRepository: AuthRepository,
    private val syncRepository: SyncRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        SettingsUiState(
            user = AuthUser("local_guest", null, context.getString(R.string.guest_display_name), true)
        )
    )
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                preferencesRepository.settingsFlow,
                authRepository.currentUser
            ) { settings, user -> settings to user }
                .collect { (settings, user) ->
                    val current = _uiState.value
                    val providerChanged = current.settings.selectedLlmProvider != settings.selectedLlmProvider
                    val savedKey = apiKeyStore.getApiKey(settings.selectedLlmProvider)
                    val effectiveModel = settings.effectiveModelFor(settings.selectedLlmProvider)
                    _uiState.value = current.copy(
                        settings = settings,
                        user = user,
                        hasSavedKeyForProvider = savedKey.isNotBlank(),
                        apiKeyDraft = if (providerChanged) savedKey else current.apiKeyDraft.ifEmpty { savedKey },
                        customModelDraft = if (providerChanged) effectiveModel else current.customModelDraft.ifEmpty { effectiveModel }
                    )
                }
        }
    }

    fun setTargetExam(exam: TargetExam) = viewModelScope.launch { preferencesRepository.setTargetExam(exam) }
    fun setStudyMode(mode: StudyMode) = viewModelScope.launch { preferencesRepository.setStudyMode(mode) }
    fun setAutoAdvanceMode(mode: AutoAdvanceMode) = viewModelScope.launch { preferencesRepository.setAutoAdvanceMode(mode) }
    fun setTimeTracking(enabled: Boolean) = viewModelScope.launch { preferencesRepository.setTimeTrackingEnabled(enabled) }
    fun setThemeMode(mode: AppThemeMode) = viewModelScope.launch { preferencesRepository.setThemeMode(mode) }
    fun setFontScale(percent: Int) = viewModelScope.launch { preferencesRepository.setFontScalePercent(percent) }
    fun setCorrectWrongSound(enabled: Boolean) = viewModelScope.launch { preferencesRepository.setCorrectWrongSoundEnabled(enabled) }
    fun setGongSound(enabled: Boolean) = viewModelScope.launch { preferencesRepository.setGongSoundEnabled(enabled) }
    fun setOptionClickSound(enabled: Boolean) = viewModelScope.launch { preferencesRepository.setOptionClickSoundEnabled(enabled) }
    fun setHaptic(enabled: Boolean) = viewModelScope.launch { preferencesRepository.setHapticEnabled(enabled) }
    fun setMathSpeechStyle(style: MathSpeechStyle) = viewModelScope.launch { preferencesRepository.setMathSpeechStyle(style) }
    fun setNegativeStemHighlight(enabled: Boolean) = viewModelScope.launch { preferencesRepository.setNegativeStemHighlightEnabled(enabled) }

    fun selectProvider(provider: LlmProviderType) {
        viewModelScope.launch {
            preferencesRepository.setSelectedLlmProvider(provider)
            val saved = apiKeyStore.getApiKey(provider)
            val effectiveModel = _uiState.value.settings.effectiveModelFor(provider)
            _uiState.value = _uiState.value.copy(
                apiKeyDraft = saved,
                apiKeyError = null,
                customModelDraft = effectiveModel,
                customModelError = null,
                hasSavedKeyForProvider = saved.isNotBlank()
            )
        }
    }

    fun onApiKeyDraftChanged(value: String) {
        _uiState.value = _uiState.value.copy(apiKeyDraft = value, apiKeyError = null)
    }

    fun onCustomModelDraftChanged(value: String) {
        _uiState.value = _uiState.value.copy(customModelDraft = value, customModelError = null)
    }

    fun selectModelForCurrentProvider(modelId: String) {
        val clean = modelId.trim()
        if (clean.isEmpty()) return
        val provider = _uiState.value.settings.selectedLlmProvider
        viewModelScope.launch {
            preferencesRepository.setSelectedModelForProvider(provider, clean)
            _uiState.value = _uiState.value.copy(
                customModelDraft = clean,
                customModelError = null,
                statusMessage = context.getString(R.string.settings_ai_custom_model_saved, clean),
                isError = false
            )
        }
    }

    fun applyCustomModel() {
        val draft = _uiState.value.customModelDraft.trim()
        if (draft.isEmpty()) {
            _uiState.value = _uiState.value.copy(
                customModelError = context.getString(R.string.settings_ai_custom_model_empty),
                isError = true
            )
            return
        }
        selectModelForCurrentProvider(draft)
    }

    fun saveApiKey() {
        val draft = _uiState.value.apiKeyDraft.trim()
        if (draft.isEmpty()) {
            _uiState.value = _uiState.value.copy(
                apiKeyError = context.getString(R.string.settings_ai_key_empty_error),
                isError = true
            )
            return
        }
        val provider = _uiState.value.settings.selectedLlmProvider
        apiKeyStore.saveApiKey(provider, draft)
        _uiState.value = _uiState.value.copy(
            hasSavedKeyForProvider = true,
            apiKeyError = null,
            statusMessage = context.getString(R.string.settings_ai_key_saved),
            isError = false
        )
    }

    fun clearApiKey() {
        val provider = _uiState.value.settings.selectedLlmProvider
        apiKeyStore.clearApiKey(provider)
        _uiState.value = _uiState.value.copy(
            apiKeyDraft = "",
            hasSavedKeyForProvider = false,
            statusMessage = context.getString(R.string.settings_ai_key_cleared),
            isError = false
        )
    }

    fun testAiConnection() {
        val draft = _uiState.value.apiKeyDraft.trim()
        if (draft.isEmpty()) {
            _uiState.value = _uiState.value.copy(
                apiKeyError = context.getString(R.string.settings_ai_key_empty_error),
                isError = true
            )
            return
        }
        val provider = _uiState.value.settings.selectedLlmProvider
        val preferredModel = _uiState.value.customModelDraft.trim().takeIf { it.isNotEmpty() }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                aiTestRunning = true,
                apiKeyError = null,
                customModelError = null,
                statusMessage = null
            )
            val result = llmRouter.testAndDiscoverModels(provider, draft, preferredModel)
            result.fold(
                onSuccess = { outcome ->
                    apiKeyStore.saveApiKey(provider, draft)
                    _uiState.value = _uiState.value.copy(
                        aiTestRunning = false,
                        hasSavedKeyForProvider = true,
                        customModelDraft = outcome.activeModel,
                        statusMessage = outcome.turkishMessage,
                        isError = false
                    )
                },
                onFailure = { err ->
                    val msg = if (err is LlmError) {
                        err.turkishMessage
                    } else {
                        context.getString(R.string.ai_test_failed)
                    }
                    _uiState.value = _uiState.value.copy(
                        aiTestRunning = false,
                        statusMessage = msg,
                        isError = true
                    )
                }
            )
        }
    }

    fun syncNow() {
        viewModelScope.launch {
            val res = syncRepository.syncNow()
            _uiState.value = _uiState.value.copy(statusMessage = res.message, isError = !res.success)
        }
    }

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            val res = backupManager.exportToUri(uri)
            res.fold(
                onSuccess = {
                    _uiState.value = _uiState.value.copy(
                        statusMessage = context.getString(R.string.settings_backup_exported),
                        isError = false
                    )
                },
                onFailure = {
                    _uiState.value = _uiState.value.copy(
                        statusMessage = context.getString(R.string.settings_backup_error),
                        isError = true
                    )
                }
            )
        }
    }

    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            val res = backupManager.importFromUri(uri)
            res.fold(
                onSuccess = { count ->
                    _uiState.value = _uiState.value.copy(
                        statusMessage = context.getString(R.string.settings_backup_imported, count),
                        isError = false
                    )
                },
                onFailure = {
                    _uiState.value = _uiState.value.copy(
                        statusMessage = context.getString(R.string.settings_backup_error),
                        isError = true
                    )
                }
            )
        }
    }

    fun signOut() {
        viewModelScope.launch {
            val res = authRepository.signOut()
            _uiState.value = _uiState.value.copy(statusMessage = res.message, isError = !res.success)
        }
    }

    fun deleteAccountPermanently() {
        viewModelScope.launch {
            val res = authRepository.deleteAccountAndAllData()
            _uiState.value = _uiState.value.copy(
                statusMessage = res.message,
                isError = !res.success,
                accountDeletedNavigateOnboarding = res.success
            )
        }
    }

    fun consumeAccountDeletedNav() {
        _uiState.value = _uiState.value.copy(accountDeletedNavigateOnboarding = false)
    }
}
