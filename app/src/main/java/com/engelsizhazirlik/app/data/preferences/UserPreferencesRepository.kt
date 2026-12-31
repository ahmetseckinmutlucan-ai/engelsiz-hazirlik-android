package com.engelsizhazirlik.app.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.engelsizhazirlik.app.domain.model.AppThemeMode
import com.engelsizhazirlik.app.domain.model.AutoAdvanceMode
import com.engelsizhazirlik.app.domain.model.LlmProviderType
import com.engelsizhazirlik.app.domain.model.MathSpeechStyle
import com.engelsizhazirlik.app.domain.model.StudyMode
import com.engelsizhazirlik.app.domain.model.TargetExam
import com.engelsizhazirlik.app.domain.model.UserSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.engelsizDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "engelsiz_hazirlik_prefs"
)

@Singleton
class UserPreferencesRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private object Keys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val INITIAL_SAMPLE_SEEDED = booleanPreferencesKey("initial_sample_seeded")
        val TARGET_EXAM = stringPreferencesKey("target_exam")
        val STUDY_MODE = stringPreferencesKey("study_mode")
        val AUTO_ADVANCE = stringPreferencesKey("auto_advance")
        val TIME_TRACKING = booleanPreferencesKey("time_tracking")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val FONT_SCALE_PERCENT = intPreferencesKey("font_scale_percent")
        val SOUND_CORRECT_WRONG = booleanPreferencesKey("sound_correct_wrong")
        val SOUND_GONG = booleanPreferencesKey("sound_gong")
        val SOUND_OPTION_CLICK = booleanPreferencesKey("sound_option_click")
        val HAPTIC_ENABLED = booleanPreferencesKey("haptic_enabled")
        val MATH_SPEECH_STYLE = stringPreferencesKey("math_speech_style")
        val NEGATIVE_STEM_HIGHLIGHT = booleanPreferencesKey("negative_stem_highlight")
        val LLM_PROVIDER = stringPreferencesKey("llm_provider")
        val TTS_SPEED = floatPreferencesKey("tts_speed")
        val LAST_SYNC_TS = longPreferencesKey("last_sync_ts")

        fun llmModelKey(provider: LlmProviderType) = stringPreferencesKey("llm_model_${provider.name}")
        fun llmDiscoveredModelsKey(provider: LlmProviderType) = stringPreferencesKey("llm_discovered_${provider.name}")
    }

    val settingsFlow: Flow<UserSettings> = context.engelsizDataStore.data.map { prefs ->
        val selectedModels = buildMap {
            LlmProviderType.entries.forEach { provider ->
                val value = prefs[Keys.llmModelKey(provider)]?.trim()
                if (!value.isNullOrEmpty()) put(provider, value)
            }
        }
        val discoveredModels = buildMap {
            LlmProviderType.entries.forEach { provider ->
                val raw = prefs[Keys.llmDiscoveredModelsKey(provider)]
                if (!raw.isNullOrBlank()) {
                    val list = raw.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                    if (list.isNotEmpty()) put(provider, list)
                }
            }
        }
        UserSettings(
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            targetExam = enumOrDefault(prefs[Keys.TARGET_EXAM], TargetExam.EKPSS),
            studyMode = enumOrDefault(prefs[Keys.STUDY_MODE], StudyMode.EXAM),
            autoAdvanceMode = enumOrDefault(prefs[Keys.AUTO_ADVANCE], AutoAdvanceMode.STAY_ON_QUESTION),
            timeTrackingEnabled = prefs[Keys.TIME_TRACKING] ?: false,
            themeMode = enumOrDefault(prefs[Keys.THEME_MODE], AppThemeMode.SYSTEM_DEFAULT),
            fontScalePercent = (prefs[Keys.FONT_SCALE_PERCENT] ?: 100).coerceIn(85, 200),
            correctWrongSoundEnabled = prefs[Keys.SOUND_CORRECT_WRONG] ?: true,
            gongSoundEnabled = prefs[Keys.SOUND_GONG] ?: true,
            optionClickSoundEnabled = prefs[Keys.SOUND_OPTION_CLICK] ?: true,
            hapticEnabled = prefs[Keys.HAPTIC_ENABLED] ?: true,
            mathSpeechStyle = enumOrDefault(prefs[Keys.MATH_SPEECH_STYLE], MathSpeechStyle.DETAILED),
            negativeStemHighlightEnabled = prefs[Keys.NEGATIVE_STEM_HIGHLIGHT] ?: true,
            selectedLlmProvider = enumOrDefault(prefs[Keys.LLM_PROVIDER], LlmProviderType.GEMINI),
            selectedModelsByProvider = selectedModels,
            discoveredModelsByProvider = discoveredModels,
            ttsSpeed = (prefs[Keys.TTS_SPEED] ?: 1.0f).coerceIn(0.75f, 2.5f),
            lastSyncTimestamp = prefs[Keys.LAST_SYNC_TS] ?: 0L
        )
    }

    suspend fun getSettingsOnce(): UserSettings = settingsFlow.first()

    suspend fun isInitialSampleSeeded(): Boolean {
        return context.engelsizDataStore.data.first()[Keys.INITIAL_SAMPLE_SEEDED] ?: false
    }

    suspend fun markInitialSampleSeeded() {
        context.engelsizDataStore.edit { it[Keys.INITIAL_SAMPLE_SEEDED] = true }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.engelsizDataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
    }

    suspend fun setTargetExam(exam: TargetExam) {
        context.engelsizDataStore.edit { it[Keys.TARGET_EXAM] = exam.name }
    }

    suspend fun setStudyMode(mode: StudyMode) {
        context.engelsizDataStore.edit { it[Keys.STUDY_MODE] = mode.name }
    }

    suspend fun setAutoAdvanceMode(mode: AutoAdvanceMode) {
        context.engelsizDataStore.edit { it[Keys.AUTO_ADVANCE] = mode.name }
    }

    suspend fun setTimeTrackingEnabled(enabled: Boolean) {
        context.engelsizDataStore.edit { it[Keys.TIME_TRACKING] = enabled }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.engelsizDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setFontScalePercent(percent: Int) {
        context.engelsizDataStore.edit { it[Keys.FONT_SCALE_PERCENT] = percent.coerceIn(85, 200) }
    }

    suspend fun setCorrectWrongSoundEnabled(enabled: Boolean) {
        context.engelsizDataStore.edit { it[Keys.SOUND_CORRECT_WRONG] = enabled }
    }

    suspend fun setGongSoundEnabled(enabled: Boolean) {
        context.engelsizDataStore.edit { it[Keys.SOUND_GONG] = enabled }
    }

    suspend fun setOptionClickSoundEnabled(enabled: Boolean) {
        context.engelsizDataStore.edit { it[Keys.SOUND_OPTION_CLICK] = enabled }
    }

    suspend fun setHapticEnabled(enabled: Boolean) {
        context.engelsizDataStore.edit { it[Keys.HAPTIC_ENABLED] = enabled }
    }

    suspend fun setMathSpeechStyle(style: MathSpeechStyle) {
        context.engelsizDataStore.edit { it[Keys.MATH_SPEECH_STYLE] = style.name }
    }

    suspend fun setNegativeStemHighlightEnabled(enabled: Boolean) {
        context.engelsizDataStore.edit { it[Keys.NEGATIVE_STEM_HIGHLIGHT] = enabled }
    }

    suspend fun setSelectedLlmProvider(provider: LlmProviderType) {
        context.engelsizDataStore.edit { it[Keys.LLM_PROVIDER] = provider.name }
    }

    suspend fun setSelectedModelForProvider(provider: LlmProviderType, modelId: String) {
        val trimmed = modelId.trim()
        context.engelsizDataStore.edit { prefs ->
            val key = Keys.llmModelKey(provider)
            if (trimmed.isEmpty()) prefs.remove(key) else prefs[key] = trimmed
        }
    }

    suspend fun setDiscoveredModelsForProvider(provider: LlmProviderType, modelIds: List<String>) {
        val clean = modelIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        context.engelsizDataStore.edit { prefs ->
            val key = Keys.llmDiscoveredModelsKey(provider)
            if (clean.isEmpty()) prefs.remove(key) else prefs[key] = clean.joinToString("\n")
        }
    }

    suspend fun setTtsSpeed(speed: Float) {
        context.engelsizDataStore.edit { it[Keys.TTS_SPEED] = speed.coerceIn(0.75f, 2.5f) }
    }

    suspend fun setLastSyncTimestamp(timestamp: Long) {
        context.engelsizDataStore.edit { it[Keys.LAST_SYNC_TS] = timestamp }
    }

    suspend fun clearPreferencesForAccountDeletion() {
        context.engelsizDataStore.edit { it.clear() }
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, default: T): T {
        if (raw.isNullOrBlank()) return default
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(default)
    }
}
