package com.engelsizhazirlik.app.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class TargetExam(val displayName: String, val wrongPerRight: Int) {
    EKPSS("EKPSS", 4),
    YKS("YKS (TYT/AYT)", 4),
    LGS("LGS", 3),
    KPSS("KPSS", 4),
    ALES("ALES", 4),
    DGS("DGS", 4),
    YDS("YDS / YÖKDİL", 0),
    OTHER("Diğer", 4)
}

@Serializable
enum class StudyMode {
    EXAM,
    INSTANT_CHECK
}

@Serializable
enum class AutoAdvanceMode {
    STAY_ON_QUESTION,
    AUTO_NEXT_QUESTION
}

@Serializable
enum class AppThemeMode {
    SYSTEM_DEFAULT,
    HIGH_CONTRAST_LIGHT,
    HIGH_CONTRAST_DARK,
    HIGH_CONTRAST_YELLOW_BLACK
}

@Serializable
enum class MathSpeechStyle {
    CONCISE,
    DETAILED
}

@Serializable
enum class LlmProviderType(
    val displayName: String,
    val defaultModel: String,
    val fallbackModels: List<String>
) {
    OPENAI("ChatGPT (OpenAI)", "gpt-4.1-mini", listOf("gpt-4.1-mini", "gpt-4o-mini", "gpt-4.1", "gpt-4o")),
    GEMINI("Google Gemini", "gemini-3.8-flash", listOf("gemini-3.8-flash", "gemini-helium", "gemini-3.5-flash-lite")),
    CLAUDE("Claude (Anthropic)", "claude-sonnet-4-20250514", listOf("claude-sonnet-4-20250514", "claude-3-7-sonnet-latest", "claude-3-5-sonnet-latest", "claude-3-5-haiku-latest")),
    GROK("Grok (xAI)", "grok-3-mini", listOf("grok-3-mini", "grok-3", "grok-2-vision-latest", "grok-2-latest")),
    DEEPSEEK("DeepSeek", "deepseek-chat", listOf("deepseek-chat", "deepseek-reasoner"))
}

@Serializable
enum class BookType {
    QUESTION_BANK,
    PRACTICE_EXAM,
    HYBRID_STUDY_TEST
}

@Serializable
enum class SectionType {
    UNIT,
    TOPIC,
    STUDY_NOTE,
    TEST,
    EXAM
}

@Serializable
enum class AttemptStatus {
    IN_PROGRESS,
    COMPLETED
}
