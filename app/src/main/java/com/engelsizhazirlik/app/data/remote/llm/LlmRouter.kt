package com.engelsizhazirlik.app.data.remote.llm

import android.content.Context
import com.engelsizhazirlik.app.data.preferences.UserPreferencesRepository
import com.engelsizhazirlik.app.data.security.EncryptedApiKeyStore
import com.engelsizhazirlik.app.domain.model.LlmProviderType
import com.engelsizhazirlik.app.domain.model.TargetExam
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Routes LLM requests to the user's selected BYOK provider, handles SHA-256 disk caching
 * for parsed pages, and exposes clear availability checks.
 */
@Singleton
class LlmRouter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val json: Json,
    private val apiKeyStore: EncryptedApiKeyStore,
    private val preferencesRepository: UserPreferencesRepository
) {
    private val providers: Map<LlmProviderType, LlmProvider> by lazy {
        mapOf(
            LlmProviderType.OPENAI to OpenAiLlmProvider(okHttpClient, json),
            LlmProviderType.GEMINI to GeminiLlmProvider(okHttpClient, json),
            LlmProviderType.CLAUDE to ClaudeLlmProvider(okHttpClient, json),
            LlmProviderType.GROK to GrokLlmProvider(okHttpClient, json),
            LlmProviderType.DEEPSEEK to DeepSeekLlmProvider(okHttpClient, json)
        )
    }

    private val cacheDir: File by lazy {
        File(context.filesDir, "llm_cache").apply { mkdirs() }
    }

    suspend fun hasConfiguredKey(): Boolean {
        val selected = preferencesRepository.getSettingsOnce().selectedLlmProvider
        return apiKeyStore.hasApiKey(selected)
    }

    fun hasKeyFor(provider: LlmProviderType): Boolean = apiKeyStore.hasApiKey(provider)

    suspend fun testConnection(provider: LlmProviderType, candidateKey: String): Result<String> {
        val client = providers[provider] ?: return Result.failure(LlmError.MissingApiKey())
        return client.testConnection(candidateKey.trim())
    }

    suspend fun repairPageWithCache(rawPageText: String, pageNumber: Int): Result<LlmPageParseResult> {
        val selected = preferencesRepository.getSettingsOnce().selectedLlmProvider
        val key = apiKeyStore.getApiKey(selected)
        if (key.isBlank()) return Result.failure(LlmError.MissingApiKey())

        val hash = sha256("${selected.name}:$rawPageText")
        val cacheFile = File(cacheDir, "$hash.json")
        if (cacheFile.exists()) {
            val cached = runCatching {
                json.decodeFromString<LlmPageParseResult>(cacheFile.readText())
            }.getOrNull()
            if (cached != null) return Result.success(cached)
        }

        val provider = providers[selected] ?: return Result.failure(LlmError.MissingApiKey())
        return provider.repairPageStructure(key, rawPageText, pageNumber).onSuccess { result ->
            runCatching { cacheFile.writeText(json.encodeToString(result)) }
        }
    }

    suspend fun describeFigure(
        figurePath: String,
        questionContext: String
    ): Result<String> {
        val selected = preferencesRepository.getSettingsOnce().selectedLlmProvider
        val key = apiKeyStore.getApiKey(selected)
        if (key.isBlank()) return Result.failure(LlmError.MissingApiKey())

        val figureFile = File(figurePath)
        if (!figureFile.exists() || figureFile.length() == 0L) {
            return Result.failure(LlmError.MissingFigure())
        }
        val bytes = runCatching { figureFile.readBytes() }.getOrElse {
            return Result.failure(LlmError.MissingFigure())
        }
        val mime = when (figureFile.extension.lowercase()) {
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            else -> "image/png"
        }
        val provider = providers[selected] ?: return Result.failure(LlmError.MissingApiKey())
        return provider.describeFigureForBlindStudent(
            apiKey = key,
            figureBytes = bytes,
            mimeType = mime,
            questionContext = questionContext
        )
    }

    suspend fun explainQuestion(
        questionText: String,
        optionsText: String,
        userAnswerLabel: String?,
        correctAnswerLabel: String?,
        targetExam: TargetExam
    ): Result<String> {
        val selected = preferencesRepository.getSettingsOnce().selectedLlmProvider
        val key = apiKeyStore.getApiKey(selected)
        if (key.isBlank()) return Result.failure(LlmError.MissingApiKey())

        val provider = providers[selected] ?: return Result.failure(LlmError.MissingApiKey())
        return provider.explainQuestionForBlindStudent(
            apiKey = key,
            questionText = questionText,
            optionsText = optionsText,
            userAnswerLabel = userAnswerLabel,
            correctAnswerLabel = correctAnswerLabel,
            targetExam = targetExam
        )
    }

    private fun sha256(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
