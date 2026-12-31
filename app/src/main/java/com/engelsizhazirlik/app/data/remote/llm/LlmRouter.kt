package com.engelsizhazirlik.app.data.remote.llm

import android.content.Context
import com.engelsizhazirlik.app.data.preferences.UserPreferencesRepository
import com.engelsizhazirlik.app.data.security.EncryptedApiKeyStore
import com.engelsizhazirlik.app.domain.model.LlmProviderType
import com.engelsizhazirlik.app.domain.model.MathSpeechStyle
import com.engelsizhazirlik.app.domain.model.TargetExam
import com.engelsizhazirlik.app.parser.ExtractedDocumentPage
import com.engelsizhazirlik.app.parser.ParsedBookResult
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

data class LlmBookParseOutcome(
    val parsedBook: ParsedBookResult,
    val methodUsedLabel: String,
    val warningTurkish: String? = null,
    val usedLlmChunkCount: Int = 0,
    val totalChunkCount: Int = 0
)

/**
 * Routes LLM requests to the user's selected BYOK provider, handles live /models discovery,
 * 2-3 page chunked multimodal PDF parsing, SHA-256 disk caching, and transparent error reporting.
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
        return testAndDiscoverModels(provider, candidateKey, preferredModel = null)
            .map { it.turkishMessage }
    }

    suspend fun testAndDiscoverModels(
        provider: LlmProviderType,
        candidateKey: String,
        preferredModel: String?
    ): Result<LlmConnectionTestResult> {
        val client = providers[provider] ?: return Result.failure(LlmError.MissingApiKey())
        val effectivePreferred = preferredModel?.trim()?.takeIf { it.isNotEmpty() }
            ?: preferencesRepository.getSettingsOnce().effectiveModelFor(provider)
        return client.testConnectionAndDiscoverModels(candidateKey.trim(), effectivePreferred)
            .onSuccess { res ->
                if (res.discoveredModels.isNotEmpty()) {
                    preferencesRepository.setDiscoveredModelsForProvider(
                        provider,
                        res.discoveredModels.map { it.id }
                    )
                }
                if (res.activeModel.isNotBlank()) {
                    preferencesRepository.setSelectedModelForProvider(provider, res.activeModel)
                }
            }
    }

    suspend fun listLiveModels(provider: LlmProviderType, apiKey: String): Result<List<LlmModelInfo>> {
        val client = providers[provider] ?: return Result.failure(LlmError.MissingApiKey())
        return client.listAvailableModels(apiKey.trim()).onSuccess { list ->
            if (list.isNotEmpty()) {
                preferencesRepository.setDiscoveredModelsForProvider(provider, list.map { it.id })
            }
        }
    }

    suspend fun parseBookInChunks(
        title: String,
        sourceFormat: String,
        sourcePdfFile: File?,
        pages: List<ExtractedDocumentPage>,
        mathStyle: MathSpeechStyle,
        highlightNegativeStem: Boolean,
        onChunkProgress: suspend (chunkIndex: Int, totalChunks: Int, lastPageNumber: Int) -> Unit = { _, _, _ -> }
    ): LlmBookParseOutcome {
        val settings = preferencesRepository.getSettingsOnce()
        val selected = settings.selectedLlmProvider
        val key = apiKeyStore.getApiKey(selected)
        val provider = providers[selected]
        if (key.isBlank() || provider == null) {
            val local = com.engelsizhazirlik.app.parser.BookStructureParser.parse(
                title = title,
                sourceFormat = sourceFormat,
                pages = pages,
                mathStyle = mathStyle,
                highlightNegativeStem = highlightNegativeStem
            )
            return LlmBookParseOutcome(
                parsedBook = local,
                methodUsedLabel = "Cihaz İçi Motor",
                warningTurkish = LlmError.MissingApiKey().turkishMessage
            )
        }

        var activeModel = settings.effectiveModelFor(selected)
        val isPdfFile = sourceFormat.equals("pdf", ignoreCase = true) && sourcePdfFile?.exists() == true
        val supportsPdfInline = isPdfFile && (selected == LlmProviderType.GEMINI || selected == LlmProviderType.CLAUDE)
        val supportsVisionImages = isPdfFile &&
            (selected == LlmProviderType.OPENAI || selected == LlmProviderType.GROK) &&
            OpenAiCompatibleProvider.inferOpenAiCompatibleVisionSupport(selected, activeModel)

        val chunkSize = if (supportsPdfInline || supportsVisionImages) 2 else 3
        val chunkPageGroups = pages.chunked(chunkSize)
        val outcomes = mutableListOf<Result<LlmChunkParseResult>>()
        val failures = mutableListOf<String>()
        var succeededChunks = 0

        for ((chunkIdx, group) in chunkPageGroups.withIndex()) {
            val pageNumbersLabel = "${group.first().pageNumber}-${group.last().pageNumber}"
            val zeroBasedIndices = group.map { it.pageNumber - 1 }
            val textBody = group.joinToString("\n\n") { "--- SAYFA ${it.pageNumber} ---\n${it.text}" }
            val cacheHash = sha256("v2:${selected.name}:$activeModel:$sourceFormat:$pageNumbersLabel:$textBody")
            val cacheFile = File(cacheDir, "$cacheHash.json")

            val cachedResult = if (cacheFile.exists()) {
                runCatching { json.decodeFromString<LlmChunkParseResult>(cacheFile.readText()) }.getOrNull()
            } else null

            val chunkResult: Result<LlmChunkParseResult> = if (cachedResult != null) {
                Result.success(cachedResult)
            } else {
                val attachments = when {
                    supportsPdfInline -> {
                        val sliceBytes = PdfChunkMediaExtractor.extractPdfSliceBytes(sourcePdfFile!!, zeroBasedIndices)
                        if (sliceBytes != null) listOf(LlmMediaAttachment("application/pdf", sliceBytes))
                        else emptyList()
                    }
                    supportsVisionImages -> {
                        PdfChunkMediaExtractor.renderPagesAsJpegBytes(sourcePdfFile!!, zeroBasedIndices, targetDpi = 220f)
                            .map { LlmMediaAttachment("image/jpeg", it) }
                    }
                    else -> emptyList()
                }

                val prompt = buildString {
                    appendLine("Kitap Adı: $title")
                    appendLine("Sayfa Aralığı: $pageNumbersLabel / ${pages.size}")
                    if (attachments.isNotEmpty()) {
                        appendLine("Ekli PDF/sayfa görsellerindeki tüm soruları, şıkları, ders/bölüm başlıklarını ve cevap anahtarlarını eksiksiz JSON olarak çıkar.")
                    }
                    appendLine("Yardımcı yerel metin/OCR çıktısı:")
                    append(textBody)
                }

                provider.parseDocumentChunk(
                    apiKey = key,
                    preferredModel = activeModel,
                    chunkPrompt = prompt,
                    attachments = attachments,
                    onModelResolved = { resolved ->
                        activeModel = resolved
                    }
                ).onSuccess { parsed ->
                    runCatching { cacheFile.writeText(json.encodeToString(parsed)) }
                }
            }

            if (chunkResult.isSuccess) {
                succeededChunks++
            } else {
                val err = chunkResult.exceptionOrNull()
                val reason = if (err is LlmError) err.turkishMessage else "Bilinmeyen hata."
                failures.add("Sayfa $pageNumbersLabel: $reason")
            }
            outcomes.add(chunkResult)
            onChunkProgress(chunkIdx + 1, chunkPageGroups.size, group.last().pageNumber)
        }

        // Persist resolved fallback model if 404 recovery switched models during import
        if (activeModel != settings.effectiveModelFor(selected)) {
            preferencesRepository.setSelectedModelForProvider(selected, activeModel)
        }

        val merged = LlmChunkMerger.merge(
            title = title,
            sourceFormat = sourceFormat,
            rawPages = pages,
            chunkOutcomes = outcomes,
            chunkPageGroups = chunkPageGroups,
            mathStyle = mathStyle,
            highlightNegativeStem = highlightNegativeStem
        )

        val modeSuffix = when {
            supportsPdfInline -> "Multimodal PDF"
            supportsVisionImages -> "Görsel JPEG (220 DPI)"
            else -> "Metin"
        }
        val methodUsedLabel = when {
            succeededChunks == chunkPageGroups.size && chunkPageGroups.isNotEmpty() ->
                "${selected.displayName} ($activeModel • $modeSuffix)"
            succeededChunks > 0 ->
                "${selected.displayName} ($activeModel • $succeededChunks/${chunkPageGroups.size} paket) + Cihaz İçi Yedek"
            else ->
                "Cihaz İçi Motor (${selected.displayName} yanıt veremedi)"
        }

        val warningMessage = when {
            failures.isEmpty() -> null
            succeededChunks == 0 ->
                "${selected.displayName} kullanılamadı; sonuçlar Cihaz İçi Motor ile üretildi. İlk hata: ${failures.first()}"
            else ->
                "${failures.size} paket yapay zeka ile çözülemedi ve Cihaz İçi Motor ile tamamlandı. İlk hata: ${failures.first()}"
        }

        return LlmBookParseOutcome(
            parsedBook = merged,
            methodUsedLabel = methodUsedLabel,
            warningTurkish = warningMessage,
            usedLlmChunkCount = succeededChunks,
            totalChunkCount = chunkPageGroups.size
        )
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
        val settings = preferencesRepository.getSettingsOnce()
        val selected = settings.selectedLlmProvider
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
            questionContext = questionContext,
            preferredModel = settings.effectiveModelFor(selected)
        )
    }

    suspend fun explainQuestion(
        questionText: String,
        optionsText: String,
        userAnswerLabel: String?,
        correctAnswerLabel: String?,
        targetExam: TargetExam
    ): Result<String> {
        val settings = preferencesRepository.getSettingsOnce()
        val selected = settings.selectedLlmProvider
        val key = apiKeyStore.getApiKey(selected)
        if (key.isBlank()) return Result.failure(LlmError.MissingApiKey())

        val provider = providers[selected] ?: return Result.failure(LlmError.MissingApiKey())
        return provider.explainQuestionForBlindStudent(
            apiKey = key,
            questionText = questionText,
            optionsText = optionsText,
            userAnswerLabel = userAnswerLabel,
            correctAnswerLabel = correctAnswerLabel,
            targetExam = targetExam,
            preferredModel = settings.effectiveModelFor(selected)
        )
    }

    private fun sha256(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
