package com.engelsizhazirlik.app.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class TargetExam(val displayName: String, val wrongPerRight: Int) {
    EKPSS("EKPSS", 4),
    YKS("YKS (TYT/AYT)", 4),
    LGS("LGS", 3),
    KPSS("KPSS", 4),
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
enum class LlmProviderType(val displayName: String, val defaultModel: String) {
    OPENAI("ChatGPT (OpenAI)", "gpt-4o-mini"),
    GEMINI("Google Gemini", "gemini-2.0-flash"),
    CLAUDE("Claude (Anthropic)", "claude-3-5-sonnet-latest"),
    GROK("Grok (xAI)", "grok-2-latest"),
    DEEPSEEK("DeepSeek", "deepseek-chat")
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
