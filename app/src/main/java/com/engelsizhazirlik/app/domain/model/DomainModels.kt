package com.engelsizhazirlik.app.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class QuestionOption(
    val label: String,
    val displayText: String,
    val spokenText: String
)

data class UserSettings(
    val onboardingCompleted: Boolean = false,
    val targetExam: TargetExam = TargetExam.EKPSS,
    val studyMode: StudyMode = StudyMode.EXAM,
    val autoAdvanceMode: AutoAdvanceMode = AutoAdvanceMode.STAY_ON_QUESTION,
    val timeTrackingEnabled: Boolean = false,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM_DEFAULT,
    val fontScalePercent: Int = 100,
    val correctWrongSoundEnabled: Boolean = true,
    val gongSoundEnabled: Boolean = true,
    val optionClickSoundEnabled: Boolean = true,
    val hapticEnabled: Boolean = true,
    val mathSpeechStyle: MathSpeechStyle = MathSpeechStyle.DETAILED,
    val negativeStemHighlightEnabled: Boolean = true,
    val selectedLlmProvider: LlmProviderType = LlmProviderType.GEMINI,
    val selectedModelsByProvider: Map<LlmProviderType, String> = emptyMap(),
    val discoveredModelsByProvider: Map<LlmProviderType, List<String>> = emptyMap(),
    val ttsSpeed: Float = 1.0f,
    val lastSyncTimestamp: Long = 0L
) {
    fun effectiveModelFor(provider: LlmProviderType = selectedLlmProvider): String {
        return selectedModelsByProvider[provider]?.trim()?.takeIf { it.isNotEmpty() }
            ?: provider.defaultModel
    }
}

@Serializable
data class ImportSectionSummary(
    val title: String,
    val type: String,
    val questionCount: Int
)

@Serializable
data class ImportSummaryReport(
    val bookId: String,
    val bookTitle: String,
    val totalPagesScanned: Int,
    val ocrPagesCount: Int = 0,
    val methodUsed: String,
    val sections: List<ImportSectionSummary>,
    val totalQuestions: Int,
    val answerKeyStatus: String,
    val warningMessage: String? = null,
    val totalAudioFilesListened: Int = 0
)

data class TopicStat(
    val sectionId: String,
    val bookId: String,
    val topicTitle: String,
    val correctCount: Int,
    val wrongCount: Int,
    val blankCount: Int
) {
    val answeredCount: Int get() = correctCount + wrongCount
    val successPercent: Int
        get() = if (answeredCount == 0) 0 else ((correctCount * 100.0) / answeredCount).toInt()
}

data class AuthUser(
    val uid: String,
    val email: String?,
    val displayName: String,
    val isGuest: Boolean
)

data class AuthResult(
    val success: Boolean,
    val message: String,
    val user: AuthUser? = null
)

data class SyncResult(
    val success: Boolean,
    val message: String,
    val timestamp: Long = System.currentTimeMillis()
)

data class NormalizedExamText(
    val displayText: String,
    val spokenText: String,
    val stemOnlySpoken: String,
    val isNegativeStem: Boolean
)
