package com.engelsizhazirlik.app.data.remote.llm

import android.util.Base64
import com.engelsizhazirlik.app.domain.model.LlmProviderType
import com.engelsizhazirlik.app.domain.model.TargetExam
import com.engelsizhazirlik.app.parser.AudioTranscriptNormalizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

internal object BlindAccessibilityPrompts {
    const val REPAIR_SYSTEM = """
        Sen Türkiye sınavlarına (EKPSS, YKS/TYT/AYT, LGS, KPSS, ALES, DGS, YDS) hazırlanan görme engelli öğrenciler için metin ayrıştıran bir uzmansın.
        Sadece geçerli JSON döndür. Markdown veya ek açıklama yazma.
        Şema: {"questions":[{"number":1,"questionText":"...","options":{"A":"...","B":"..."},"correctOption":"A"}]}
    """

    val CHUNK_PARSE_SYSTEM = """
        Sen Türkiye'deki tüm sınav kitaplarını (EKPSS, YKS/TYT/AYT/YDT, LGS, KPSS, ALES, DGS, YDS/YÖKDİL, Soru Bankaları, Konu Anlatımlı Karma Kitaplar) görme engelli öğrenciler için %100 kayıpsız yapısal JSON'a dönüştüren uzmansın.
        Kurallar:
        1. Yalnızca geçerli JSON döndür; açıklama veya Markdown bloğu ekleme.
        2. Sayfadaki GERÇEK bölüm/ders başlıklarını koru (ör. "Genel Yetenek", "Genel Kültür", "Türkçe", "Sosyal Bilimler", "Temel Matematik", "Fen Bilimleri", "T.C. İnkılap Tarihi ve Atatürkçülük", "Din Kültürü ve Ahlak Bilgisi", "Yabancı Dil", "Sayısal Bölüm", "Sözel Bölüm", "Kazanım Testi 1", "Tarama Testi 1"). Tüm soruları tek bir klasöre yığma!
        3. İçinde 2 veya daha fazla numaralı soru ve şık (A-E) olan hiçbir bloğu "studyNotes" içine KOYMA; mutlaka "sections" veya "questions" altında TEST/EXAM olarak ver.
        4. Soru numarası sıfırlandığında (ör. 30'dan sonra 1'e döndüğünde) yeni bir section oluştur.
        5. Altı çizili ifadeleri [[U]]ifade[[/U]] şeklinde koru, matematiksel üs/kesir ifadelerini bozmadan aktar (ör. x², (a+b)/c).
        6. Ortak paragraflı bağlı sorularda her bağlı soruya "sharedPassageText" alanını eksiksiz kopyala.
        7. Sayfada cevap anahtarı varsa "answerKeys" veya "globalAnswerKeys" alanına ekle.
        8. Görsel/şekil/grafik/tablo içeren sorularda "hasVisualFigure": true yaz.
        Şema:
        {"sections":[{"title":"Genel Yetenek","type":"EXAM","subjectName":"Genel Yetenek","unitTitle":null,"topicTitle":null,"questions":[{"number":1,"questionText":"...","options":{"A":"...","B":"...","C":"...","D":"...","E":"..."},"correctOption":null,"sharedPassageText":null,"hasVisualFigure":false}]}],"studyNotes":[{"title":"Konu Özeti","subjectName":"Türkçe","unitTitle":null,"topicTitle":null,"content":"..."}],"answerKeys":{"Genel Yetenek":{"1":"A","2":"C"}},"globalAnswerKeys":{}}
    """.trimIndent()

    val AUDIO_CHUNK_PARSE_SYSTEM = """
        Sen Türkiye'deki görme engelli öğrenciler için sesli test kitaplarını (EKPSS, YKS/TYT/AYT, LGS, KPSS, ALES, DGS, YDS) dinleyip hem temiz Türkçe transkript hem de yapısal soru JSON'u üreten uzmansın.
        Kurallar:
        1. Yalnızca geçerli JSON döndür; açıklama veya Markdown bloğu ekleme.
        2. "transcript" alanına kaydın eksiksiz ve temiz Türkçe metin dökümünü yaz.
        3. Sözel soru başlangıçlarını ("Birinci soru", "Soru iki", "1. soru") sayısal soru numarasına dönüştür.
        4. Sözel/fonetik şıkları ("Adana, Bursa, Ceyhan, Denizli, Edirne", "A Adana", "A şıkkı") temiz A/B/C/D/E anahtarlarına dönüştür.
        5. Dosya/klasör ipuçlarını ve kayıtta okunan gerçek ders/bölüm başlıklarını ("Genel Yetenek", "Genel Kültür", "Türkçe", "Matematik" vb.) koru; soru içeren bölümleri ASLA "studyNotes" içine koyma.
        6. Kayıt sonunda veya ayrı bir Cevap_Anahtari dosyasında okunan cevap anahtarlarını ("bir Adana, iki Ceyhan") "answerKeys" veya "globalAnswerKeys" içine ekle.
        7. Sözlü matematik ifadelerini ("x kare artı üç x bölü iki") temiz matematik gösterimine dönüştür (ör. "x² + 3x / 2").
        Şema:
        {"transcript":"...","sections":[{"title":"Genel Yetenek","type":"EXAM","subjectName":"Genel Yetenek","unitTitle":null,"topicTitle":null,"questions":[{"number":1,"questionText":"...","options":{"A":"...","B":"...","C":"...","D":"...","E":"..."},"correctOption":null,"sharedPassageText":null,"hasVisualFigure":false}]}],"studyNotes":[],"answerKeys":{"Genel Yetenek":{"1":"A","2":"C"}},"globalAnswerKeys":{}}
    """.trimIndent()

    const val FIGURE_SYSTEM = """
        Görme engelli bir sınav öğrencisi için verilen şekil, grafik veya tabloyu tamamen nesnel ve doğal Türkçe ile betimle.
        Doğru cevabı ASLA açık etme veya ima etme. Görsel yönlendirme ("sağ üstte gördüğünüz") yerine anlaşılır ilişkisel ifadeler kullan.
    """

    fun explainSystem(exam: TargetExam): String = """
        Görme engelli bir öğrenciye ${exam.displayName} düzeyinde adım adım çözüm anlatıyorsun.
        Görsel yönlendirme ("yukarıdaki şekle bak", "buradaki oku takip et") ASLA kullanma.
        Tüm matematiksel işlemleri sesli dinlemeye uygun doğal Türkçe ile açıkla (örneğin "x kare bölü 2", "mutlak değer içinde x eksi 3").
    """.trimIndent()
}

enum class TokenLimitParam {
    MAX_TOKENS,
    MAX_COMPLETION_TOKENS,
    MAX_OUTPUT_TOKENS,
    NONE
}

data class AdaptiveRequestParams(
    val includeTemperature: Boolean = false,
    val temperature: Double = 0.1,
    val includeTopP: Boolean = false,
    val tokenLimitParam: TokenLimitParam = TokenLimitParam.NONE,
    val maxOutputTokens: Int = 8192,
    val attachMedia: Boolean = true
)

data class HttpRawResponse(
    val code: Int,
    val body: String
)

data class AdaptiveGenerationOutcome(
    val rawBody: String,
    val resolvedModel: String
)

abstract class BaseHttpLlmProvider(
    protected val client: OkHttpClient,
    protected val json: Json
) : LlmProvider {

    protected suspend fun executeRawWithBackoff(requestBuilder: () -> Request): Result<HttpRawResponse> =
        withContext(Dispatchers.IO) {
            var attempt = 0
            var delayMs = 600L
            while (attempt < 3) {
                try {
                    client.newCall(requestBuilder()).execute().use { response ->
                        val bodyText = response.body?.string().orEmpty()
                        when (response.code) {
                            429, 503 -> {
                                if (attempt == 2) {
                                    return@withContext Result.failure(LlmError.RateLimited())
                                }
                                delay(delayMs)
                                delayMs *= 2
                                attempt++
                            }
                            else -> return@withContext Result.success(HttpRawResponse(response.code, bodyText))
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: UnknownHostException) {
                    return@withContext Result.failure(LlmError.Offline())
                } catch (_: ConnectException) {
                    return@withContext Result.failure(LlmError.Offline())
                } catch (_: SocketTimeoutException) {
                    return@withContext Result.failure(LlmError.Offline())
                } catch (_: SSLException) {
                    return@withContext Result.failure(LlmError.Offline())
                } catch (_: IOException) {
                    if (attempt == 2) {
                        return@withContext Result.failure(LlmError.Offline())
                    }
                    delay(delayMs)
                    delayMs *= 2
                    attempt++
                }
            }
            Result.failure(LlmError.RateLimited())
        }

    protected open fun initialRequestParams(isChunkParsing: Boolean): AdaptiveRequestParams =
        AdaptiveRequestParams(
            includeTemperature = providerType != LlmProviderType.GEMINI && providerType != LlmProviderType.CLAUDE,
            temperature = if (isChunkParsing) 0.1 else 0.2,
            includeTopP = false,
            tokenLimitParam = when (providerType) {
                LlmProviderType.GEMINI -> TokenLimitParam.MAX_OUTPUT_TOKENS
                LlmProviderType.CLAUDE -> TokenLimitParam.MAX_TOKENS
                else -> TokenLimitParam.MAX_TOKENS
            },
            maxOutputTokens = if (isChunkParsing) 8192 else 2048,
            attachMedia = true
        )

    protected abstract fun buildGenerationRequest(
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        attachments: List<LlmMediaAttachment>,
        params: AdaptiveRequestParams
    ): Request

    protected abstract fun extractGeneratedText(responseBody: String): String

    protected suspend fun executeAdaptiveGeneration(
        apiKey: String,
        preferredModel: String?,
        systemPrompt: String,
        userPrompt: String,
        attachments: List<LlmMediaAttachment> = emptyList(),
        isChunkParsing: Boolean = false,
        onModelResolved: (String) -> Unit = {}
    ): Result<AdaptiveGenerationOutcome> {
        val initialModel = preferredModel?.trim()?.takeIf { it.isNotEmpty() } ?: providerType.defaultModel
        val triedModels = linkedSetOf<String>()
        val candidateQueue = ArrayDeque<String>()
        candidateQueue.add(initialModel)
        var discoveredFetched = false
        var lastError: Throwable = LlmError.NetworkFailure()

        while (candidateQueue.isNotEmpty() && triedModels.size < 4) {
            val activeModel = candidateQueue.removeFirst()
            if (!triedModels.add(activeModel)) continue

            var params = initialRequestParams(isChunkParsing)
            var paramRetries = 0
            var moveToNextModel = false

            while (paramRetries <= 2) {
                val effectiveAttachments = if (params.attachMedia) attachments else emptyList()
                val rawOutcome = executeRawWithBackoff {
                    buildGenerationRequest(
                        apiKey = apiKey,
                        model = activeModel,
                        systemPrompt = systemPrompt,
                        userPrompt = userPrompt,
                        attachments = effectiveAttachments,
                        params = params
                    )
                }

                val raw = rawOutcome.getOrElse { return Result.failure(it) }
                when (raw.code) {
                    in 200..299 -> {
                        val extracted = runCatching { extractGeneratedText(raw.body) }
                            .getOrElse { return Result.failure(LlmError.InvalidSchema()) }
                        if (activeModel != initialModel) {
                            onModelResolved(activeModel)
                        }
                        return Result.success(AdaptiveGenerationOutcome(extracted, activeModel))
                    }

                    401, 403 -> return Result.failure(LlmError.Unauthorized())

                    404 -> {
                        lastError = LlmError.ModelNotFound(activeModel)
                        moveToNextModel = true
                        break
                    }

                    400 -> {
                        val detail = extractErrorMessage(raw.body)
                        val lower = "${raw.body} $detail".lowercase()
                        if (looksLikeModelNotFound(lower)) {
                            lastError = LlmError.ModelNotFound(activeModel)
                            moveToNextModel = true
                            break
                        }
                        val nextParams = adaptParamsAfter400(params, lower, providerType)
                        if (nextParams != null && nextParams != params && paramRetries < 2) {
                            params = nextParams
                            paramRetries++
                            continue
                        }
                        return Result.failure(LlmError.UnsupportedParameter(detail.ifBlank { "HTTP 400" }))
                    }

                    else -> {
                        val detail = extractErrorMessage(raw.body)
                        return Result.failure(LlmError.NetworkFailure(raw.code, detail))
                    }
                }
            }

            if (moveToNextModel && !discoveredFetched) {
                discoveredFetched = true
                val liveModels = listAvailableModels(apiKey).getOrDefault(emptyList()).map { it.id }
                val mergedFallbacks = (liveModels + providerType.fallbackModels).distinct()
                mergedFallbacks.filter { it !in triedModels && it !in candidateQueue }.forEach {
                    candidateQueue.addLast(it)
                }
            } else if (moveToNextModel && candidateQueue.isEmpty()) {
                providerType.fallbackModels.filter { it !in triedModels }.forEach {
                    candidateQueue.addLast(it)
                }
            }
        }

        return Result.failure(lastError)
    }

    protected fun looksLikeModelNotFound(lowerBody: String): Boolean {
        return lowerBody.contains("model_not_found") ||
            lowerBody.contains("not found") ||
            lowerBody.contains("does not exist") ||
            lowerBody.contains("deprecated") ||
            lowerBody.contains("decommissioned") ||
            lowerBody.contains("retired") ||
            lowerBody.contains("is not supported for generatecontent") ||
            lowerBody.contains("unknown model")
    }

    private fun adaptParamsAfter400(
        current: AdaptiveRequestParams,
        lowerBody: String,
        provider: LlmProviderType
    ): AdaptiveRequestParams? {
        var next = current
        var changed = false

        if (lowerBody.contains("temperature") && next.includeTemperature) {
            next = next.copy(includeTemperature = false)
            changed = true
        }
        if ((lowerBody.contains("top_p") || lowerBody.contains("topp") || lowerBody.contains("top_k")) && next.includeTopP) {
            next = next.copy(includeTopP = false)
            changed = true
        }
        if (lowerBody.contains("max_completion_tokens")) {
            next = next.copy(
                tokenLimitParam = if (next.tokenLimitParam == TokenLimitParam.MAX_TOKENS) {
                    TokenLimitParam.MAX_COMPLETION_TOKENS
                } else {
                    TokenLimitParam.NONE
                }
            )
            changed = true
        } else if (lowerBody.contains("max_tokens")) {
            next = next.copy(
                tokenLimitParam = when {
                    provider == LlmProviderType.OPENAI && next.tokenLimitParam == TokenLimitParam.MAX_TOKENS ->
                        TokenLimitParam.MAX_COMPLETION_TOKENS
                    provider == LlmProviderType.CLAUDE -> TokenLimitParam.MAX_TOKENS
                    else -> TokenLimitParam.NONE
                }
            )
            changed = true
        }
        if (lowerBody.contains("maxoutputtokens") || lowerBody.contains("max_output_tokens")) {
            next = next.copy(tokenLimitParam = TokenLimitParam.NONE)
            changed = true
        }
        if (next.attachMedia && (
                lowerBody.contains("image") ||
                    lowerBody.contains("vision") ||
                    lowerBody.contains("document") ||
                    lowerBody.contains("pdf") ||
                    lowerBody.contains("multimodal") ||
                    lowerBody.contains("unsupported content type")
                )
        ) {
            next = next.copy(attachMedia = false)
            changed = true
        }

        if (!changed) {
            // Generic parameter cleanup retry
            val stripped = current.copy(
                includeTemperature = false,
                includeTopP = false,
                tokenLimitParam = if (provider == LlmProviderType.CLAUDE) TokenLimitParam.MAX_TOKENS else TokenLimitParam.NONE
            )
            return if (stripped != current) stripped else null
        }
        return next
    }

    protected fun extractErrorMessage(body: String): String {
        if (body.isBlank()) return ""
        return runCatching {
            val root = json.parseToJsonElement(body).jsonObject
            root["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                ?: root["message"]?.jsonPrimitive?.contentOrNull
                ?: body.take(180)
        }.getOrElse { body.take(180) }
    }

    protected fun extractJsonObject(rawText: String): String {
        val cleaned = rawText
            .trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val firstBrace = cleaned.indexOf('{')
        val lastBrace = cleaned.lastIndexOf('}')
        return if (firstBrace >= 0 && lastBrace > firstBrace) {
            cleaned.substring(firstBrace, lastBrace + 1)
        } else {
            cleaned
        }
    }

    protected fun parseStructuredQuestionsJson(rawText: String): Result<LlmPageParseResult> {
        val candidate = extractJsonObject(rawText)
        return runCatching {
            json.decodeFromString<LlmPageParseResult>(candidate)
        }.recoverCatching {
            throw LlmError.InvalidSchema()
        }
    }

    protected fun parseChunkJson(rawText: String): Result<LlmChunkParseResult> {
        val candidate = extractJsonObject(rawText)
        return runCatching {
            json.decodeFromString<LlmChunkParseResult>(candidate)
        }.recoverCatching {
            // Backward-compatible fallback if model returned only {"questions":[...]}
            val pageOnly = json.decodeFromString<LlmPageParseResult>(candidate)
            LlmChunkParseResult(questions = pageOnly.questions)
        }.recoverCatching {
            throw LlmError.InvalidSchema()
        }
    }

    override suspend fun testConnection(apiKey: String): Result<String> {
        return testConnectionAndDiscoverModels(apiKey, null).map { it.turkishMessage }
    }

    override suspend fun testConnectionAndDiscoverModels(
        apiKey: String,
        preferredModel: String?
    ): Result<LlmConnectionTestResult> {
        if (apiKey.isBlank()) return Result.failure(LlmError.MissingApiKey())
        val discoveredResult = listAvailableModels(apiKey)
        // Propagate immediate auth errors from /models
        discoveredResult.exceptionOrNull()?.let { err ->
            if (err is LlmError.Unauthorized || err is LlmError.Offline) {
                return Result.failure(err)
            }
        }
        val discovered = discoveredResult.getOrDefault(emptyList())
        val effectivePreferred = preferredModel?.trim()?.takeIf { it.isNotEmpty() }
            ?: discovered.firstOrNull()?.id
            ?: providerType.defaultModel

        val ping = executeAdaptiveGeneration(
            apiKey = apiKey,
            preferredModel = effectivePreferred,
            systemPrompt = "Kısa ve Türkçe yanıt ver.",
            userPrompt = "Sadece 'Bağlantı başarılı' yaz.",
            isChunkParsing = false
        )
        return ping.map { outcome ->
            val msg = if (discovered.isNotEmpty()) {
                "Bağlantı başarılı! ${providerType.displayName} aktif model: ${outcome.resolvedModel} (${discovered.size} canlı model bulundu)."
            } else {
                "Bağlantı başarılı! ${providerType.displayName} aktif model: ${outcome.resolvedModel}."
            }
            LlmConnectionTestResult(
                activeModel = outcome.resolvedModel,
                discoveredModels = discovered,
                turkishMessage = msg
            )
        }
    }

    override suspend fun repairPageStructure(
        apiKey: String,
        rawPageText: String,
        pageNumber: Int
    ): Result<LlmPageParseResult> {
        if (apiKey.isBlank()) return Result.failure(LlmError.MissingApiKey())
        return executeAdaptiveGeneration(
            apiKey = apiKey,
            preferredModel = null,
            systemPrompt = BlindAccessibilityPrompts.REPAIR_SYSTEM,
            userPrompt = "Sayfa $pageNumber metni:\n$rawPageText",
            isChunkParsing = true
        ).fold(
            onSuccess = { parseStructuredQuestionsJson(it.rawBody) },
            onFailure = { Result.failure(it) }
        )
    }

    override suspend fun parseDocumentChunk(
        apiKey: String,
        preferredModel: String?,
        chunkPrompt: String,
        attachments: List<LlmMediaAttachment>,
        onModelResolved: (String) -> Unit
    ): Result<LlmChunkParseResult> {
        if (apiKey.isBlank()) return Result.failure(LlmError.MissingApiKey())
        var lastFailure: Throwable = LlmError.InvalidSchema()
        var currentModel = preferredModel

        // At least 2 retries (3 total attempts per chunk)
        repeat(3) { attempt ->
            val outcome = executeAdaptiveGeneration(
                apiKey = apiKey,
                preferredModel = currentModel,
                systemPrompt = BlindAccessibilityPrompts.CHUNK_PARSE_SYSTEM,
                userPrompt = chunkPrompt,
                attachments = attachments,
                isChunkParsing = true,
                onModelResolved = { resolved ->
                    currentModel = resolved
                    onModelResolved(resolved)
                }
            )
            outcome.fold(
                onSuccess = { gen ->
                    val parsed = parseChunkJson(gen.rawBody)
                    if (parsed.isSuccess) return parsed
                    lastFailure = parsed.exceptionOrNull() ?: LlmError.InvalidSchema()
                },
                onFailure = { err ->
                    lastFailure = err
                    // Do not waste retries on invalid API key or hard offline error
                    if (err is LlmError.Unauthorized || err is LlmError.MissingApiKey || err is LlmError.Offline) {
                        return Result.failure(err)
                    }
                }
            )
            if (attempt < 2) {
                delay(500L * (attempt + 1))
            }
        }
        return Result.failure(lastFailure)
    }

    override suspend fun describeFigureForBlindStudent(
        apiKey: String,
        figureBytes: ByteArray,
        mimeType: String,
        questionContext: String,
        preferredModel: String?
    ): Result<String> {
        if (apiKey.isBlank()) return Result.failure(LlmError.MissingApiKey())
        return executeAdaptiveGeneration(
            apiKey = apiKey,
            preferredModel = preferredModel,
            systemPrompt = BlindAccessibilityPrompts.FIGURE_SYSTEM,
            userPrompt = "Soru bağlamı: $questionContext\nLütfen görseli cevabı açık etmeden betimle.",
            attachments = listOf(LlmMediaAttachment(mimeType, figureBytes)),
            isChunkParsing = false
        ).map { it.rawBody }
    }

    override suspend fun explainQuestionForBlindStudent(
        apiKey: String,
        questionText: String,
        optionsText: String,
        userAnswerLabel: String?,
        correctAnswerLabel: String?,
        targetExam: TargetExam,
        preferredModel: String?
    ): Result<String> {
        if (apiKey.isBlank()) return Result.failure(LlmError.MissingApiKey())
        val prompt = buildString {
            appendLine("Soru: $questionText")
            appendLine("Şıklar: $optionsText")
            appendLine("Öğrencinin cevabı: ${userAnswerLabel ?: "Boş bırakıldı"}")
            appendLine("Doğru cevap: ${correctAnswerLabel ?: "Bilinmiyor"}")
            appendLine("Adım adım, sesli dinlemeye uygun Türkçe çözüm açıkla.")
        }
        return executeAdaptiveGeneration(
            apiKey = apiKey,
            preferredModel = preferredModel,
            systemPrompt = BlindAccessibilityPrompts.explainSystem(targetExam),
            userPrompt = prompt,
            isChunkParsing = false
        ).map { it.rawBody }
    }
}

/** Shared client for OpenAI-compatible Chat Completions (OpenAI, xAI Grok, DeepSeek). */
open class OpenAiCompatibleProvider(
    override val providerType: LlmProviderType,
    private val endpointUrl: String,
    private val modelsUrl: String,
    client: OkHttpClient,
    json: Json
) : BaseHttpLlmProvider(client, json) {

    override suspend fun listAvailableModels(apiKey: String): Result<List<LlmModelInfo>> {
        if (apiKey.isBlank()) return Result.failure(LlmError.MissingApiKey())
        val raw = executeRawWithBackoff {
            Request.Builder()
                .url(modelsUrl)
                .header("Authorization", "Bearer $apiKey")
                .get()
                .build()
        }.getOrElse { return Result.failure(it) }

        return when (raw.code) {
            in 200..299 -> runCatching {
                val arr = json.parseToJsonElement(raw.body).jsonObject["data"]?.jsonArray ?: JsonArray(emptyList())
                arr.mapNotNull { el ->
                    val id = el.jsonObject["id"]?.jsonPrimitive?.contentOrNull?.trim() ?: return@mapNotNull null
                    if (isExcludedModelId(id)) return@mapNotNull null
                    LlmModelInfo(
                        id = id,
                        displayName = id,
                        supportsVision = inferOpenAiCompatibleVisionSupport(providerType, id),
                        supportsPdfDocument = false
                    )
                }.distinctBy { it.id }
                    .sortedByDescending { it.id in providerType.fallbackModels }
            }.recoverCatching { throw LlmError.InvalidSchema() }
            401, 403 -> Result.failure(LlmError.Unauthorized())
            429, 503 -> Result.failure(LlmError.RateLimited())
            else -> Result.failure(LlmError.NetworkFailure(raw.code, extractErrorMessage(raw.body)))
        }
    }

    override fun buildGenerationRequest(
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        attachments: List<LlmMediaAttachment>,
        params: AdaptiveRequestParams
    ): Request {
        val imageAttachments = if (providerType == LlmProviderType.DEEPSEEK) {
            emptyList()
        } else {
            attachments.filter { it.mimeType.startsWith("image/") }
        }

        val userContent = if (imageAttachments.isNotEmpty()) {
            buildJsonArray {
                add(buildJsonObject {
                    put("type", "text")
                    put("text", userPrompt)
                })
                imageAttachments.forEach { media ->
                    val b64 = Base64.encodeToString(media.bytes, Base64.NO_WRAP)
                    add(buildJsonObject {
                        put("type", "image_url")
                        put("image_url", buildJsonObject {
                            put("url", "data:${media.mimeType};base64,$b64")
                        })
                    })
                }
            }
        } else {
            JsonPrimitive(userPrompt)
        }

        val payload = buildJsonObject {
            put("model", model)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", systemPrompt)
                })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", userContent)
                })
            })
            if (params.includeTemperature) {
                put("temperature", params.temperature)
            }
            when (params.tokenLimitParam) {
                TokenLimitParam.MAX_TOKENS -> put("max_tokens", params.maxOutputTokens)
                TokenLimitParam.MAX_COMPLETION_TOKENS -> put("max_completion_tokens", params.maxOutputTokens)
                else -> Unit
            }
        }

        return Request.Builder()
            .url(endpointUrl)
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
    }

    override fun extractGeneratedText(responseBody: String): String {
        val obj = json.parseToJsonElement(responseBody).jsonObject
        val msgContent = obj["choices"]?.jsonArray?.firstOrNull()
            ?.jsonObject?.get("message")?.jsonObject?.get("content")
        return when (msgContent) {
            is JsonPrimitive -> msgContent.contentOrNull ?: throw LlmError.InvalidSchema()
            is JsonArray -> msgContent.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
                .joinToString("\n").ifBlank { throw LlmError.InvalidSchema() }
            else -> throw LlmError.InvalidSchema()
        }
    }

    companion object {
        private val excludedTokens = listOf(
            "whisper", "tts", "dall-e", "embedding", "moderation",
            "babbage", "davinci", "realtime", "audio", "transcribe",
            "imagine", "aurora"
        )

        private fun isExcludedModelId(id: String): Boolean {
            val lower = id.lowercase()
            return excludedTokens.any { lower.contains(it) }
        }

        internal fun inferOpenAiCompatibleVisionSupport(provider: LlmProviderType, modelId: String): Boolean {
            val lower = modelId.lowercase()
            return when (provider) {
                LlmProviderType.OPENAI -> lower.contains("gpt-4o") ||
                    lower.contains("gpt-4.1") ||
                    lower.contains("gpt-4.5") ||
                    lower.contains("gpt-5") ||
                    lower.startsWith("o3") ||
                    lower.startsWith("o4") ||
                    lower.contains("vision") ||
                    lower.contains("omni")
                LlmProviderType.GROK -> lower.contains("vision") ||
                    lower.contains("grok-3") ||
                    lower.contains("grok-4")
                LlmProviderType.DEEPSEEK -> lower.contains("vl") || lower.contains("vision")
                else -> true
            }
        }
    }
}

class OpenAiLlmProvider(client: OkHttpClient, json: Json) : OpenAiCompatibleProvider(
    providerType = LlmProviderType.OPENAI,
    endpointUrl = "https://api.openai.com/v1/chat/completions",
    modelsUrl = "https://api.openai.com/v1/models",
    client = client,
    json = json
) {
    override val supportsAudioTranscription: Boolean = true

    override suspend fun parseAudioChunk(
        apiKey: String,
        preferredModel: String?,
        audioFile: File,
        mimeType: String,
        chunkPrompt: String,
        onModelResolved: (String) -> Unit
    ): Result<LlmChunkParseResult> {
        if (apiKey.isBlank()) return Result.failure(LlmError.MissingApiKey())
        if (!audioFile.exists() || audioFile.length() == 0L) {
            return Result.failure(LlmError.InvalidSchema())
        }

        val transcript = transcribeAudioWithWhisper(apiKey, audioFile, mimeType)
            .getOrElse { return Result.failure(it) }
            .trim()
        if (transcript.isBlank()) {
            return Result.failure(LlmError.InvalidSchema())
        }

        val normalizedText = AudioTranscriptNormalizer.normalizeTranscript(transcript)
        val combinedPrompt = buildString {
            appendLine(chunkPrompt)
            appendLine("Türkçe Whisper ses transkripsiyonu (düzenlenmiş):")
            appendLine(normalizedText)
            if (normalizedText != transcript) {
                appendLine("Ham ses transkripsiyonu:")
                append(transcript)
            }
        }

        val structuredOutcome = parseDocumentChunk(
            apiKey = apiKey,
            preferredModel = preferredModel,
            chunkPrompt = combinedPrompt,
            attachments = emptyList(),
            onModelResolved = onModelResolved
        )

        return structuredOutcome.fold(
            onSuccess = { parsed ->
                Result.success(parsed.copy(transcript = parsed.transcript?.takeIf { it.isNotBlank() } ?: transcript))
            },
            onFailure = { err ->
                // Preserve auth/offline errors; rescue raw transcript if JSON structuring fails
                if (err is LlmError.Unauthorized || err is LlmError.MissingApiKey || err is LlmError.Offline) {
                    Result.failure(err)
                } else {
                    Result.success(LlmChunkParseResult(transcript = transcript))
                }
            }
        )
    }

    private suspend fun transcribeAudioWithWhisper(
        apiKey: String,
        audioFile: File,
        mimeType: String
    ): Result<String> {
        val transcriptionModels = listOf("gpt-4o-mini-transcribe", "whisper-1")
        var lastError: Throwable = LlmError.NetworkFailure()

        for (modelName in transcriptionModels) {
            repeat(3) { attempt ->
                val rawOutcome = executeRawWithBackoff {
                    val body = MultipartBody.Builder()
                        .setType(MultipartBody.FORM)
                        .addFormDataPart(
                            "file",
                            audioFile.name.ifBlank { "audio.mp3" },
                            audioFile.asRequestBody(mimeType.toMediaType())
                        )
                        .addFormDataPart("model", modelName)
                        .addFormDataPart("language", "tr")
                        .addFormDataPart("response_format", "json")
                        .build()

                    Request.Builder()
                        .url("https://api.openai.com/v1/audio/transcriptions")
                        .header("Authorization", "Bearer $apiKey")
                        .post(body)
                        .build()
                }
                val raw = rawOutcome.getOrElse { err ->
                    lastError = err
                    if (err is LlmError.Offline || err is LlmError.Unauthorized) {
                        return Result.failure(err)
                    }
                    if (attempt < 2) delay(500L * (attempt + 1))
                    return@repeat
                }
                when (raw.code) {
                    in 200..299 -> {
                        val text = runCatching {
                            json.parseToJsonElement(raw.body).jsonObject["text"]?.jsonPrimitive?.contentOrNull
                        }.getOrNull() ?: raw.body
                        return if (text.isNotBlank()) Result.success(text) else Result.failure(LlmError.InvalidSchema())
                    }
                    401, 403 -> return Result.failure(LlmError.Unauthorized())
                    400, 404 -> {
                        lastError = LlmError.ModelNotFound(modelName)
                        if (modelName != transcriptionModels.last()) {
                            return transcribeWithModelFallback(apiKey, audioFile, mimeType, transcriptionModels.last())
                        }
                        return Result.failure(lastError)
                    }
                    else -> {
                        lastError = LlmError.NetworkFailure(raw.code, extractErrorMessage(raw.body))
                        if (attempt < 2) delay(500L * (attempt + 1))
                    }
                }
            }
        }
        return Result.failure(lastError)
    }

    private suspend fun transcribeWithModelFallback(
        apiKey: String,
        audioFile: File,
        mimeType: String,
        fallbackModel: String
    ): Result<String> {
        var lastError: Throwable = LlmError.NetworkFailure()
        repeat(2) { attempt ->
            val rawOutcome = executeRawWithBackoff {
                val body = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart(
                        "file",
                        audioFile.name.ifBlank { "audio.mp3" },
                        audioFile.asRequestBody(mimeType.toMediaType())
                    )
                    .addFormDataPart("model", fallbackModel)
                    .addFormDataPart("language", "tr")
                    .addFormDataPart("response_format", "json")
                    .build()
                Request.Builder()
                    .url("https://api.openai.com/v1/audio/transcriptions")
                    .header("Authorization", "Bearer $apiKey")
                    .post(body)
                    .build()
            }
            val raw = rawOutcome.getOrElse { err ->
                lastError = err
                return Result.failure(err)
            }
            when (raw.code) {
                in 200..299 -> {
                    val text = runCatching {
                        json.parseToJsonElement(raw.body).jsonObject["text"]?.jsonPrimitive?.contentOrNull
                    }.getOrNull() ?: raw.body
                    return if (text.isNotBlank()) Result.success(text) else Result.failure(LlmError.InvalidSchema())
                }
                401, 403 -> return Result.failure(LlmError.Unauthorized())
                else -> {
                    lastError = LlmError.NetworkFailure(raw.code, extractErrorMessage(raw.body))
                    if (attempt < 1) delay(500L)
                }
            }
        }
        return Result.failure(lastError)
    }
}

class GrokLlmProvider(client: OkHttpClient, json: Json) : OpenAiCompatibleProvider(
    providerType = LlmProviderType.GROK,
    endpointUrl = "https://api.x.ai/v1/chat/completions",
    modelsUrl = "https://api.x.ai/v1/models",
    client = client,
    json = json
)

class DeepSeekLlmProvider(client: OkHttpClient, json: Json) : OpenAiCompatibleProvider(
    providerType = LlmProviderType.DEEPSEEK,
    endpointUrl = "https://api.deepseek.com/chat/completions",
    modelsUrl = "https://api.deepseek.com/models",
    client = client,
    json = json
)

class GeminiLlmProvider(
    client: OkHttpClient,
    json: Json,
    private val filesApiThresholdBytes: Long = 7L * 1024 * 1024
) : BaseHttpLlmProvider(client, json) {
    override val providerType: LlmProviderType = LlmProviderType.GEMINI
    override val supportsAudioTranscription: Boolean = true

    override fun initialRequestParams(isChunkParsing: Boolean): AdaptiveRequestParams =
        AdaptiveRequestParams(
            // CRITICAL: Never send temperature, topP, or topK to Gemini 3.x / 4.x models
            includeTemperature = false,
            includeTopP = false,
            tokenLimitParam = TokenLimitParam.MAX_OUTPUT_TOKENS,
            maxOutputTokens = if (isChunkParsing) 16384 else 4096,
            attachMedia = true
        )

    override suspend fun listAvailableModels(apiKey: String): Result<List<LlmModelInfo>> {
        if (apiKey.isBlank()) return Result.failure(LlmError.MissingApiKey())
        val raw = executeRawWithBackoff {
            Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models?key=$apiKey&pageSize=100")
                .get()
                .build()
        }.getOrElse { return Result.failure(it) }

        return when (raw.code) {
            in 200..299 -> runCatching {
                val arr = json.parseToJsonElement(raw.body).jsonObject["models"]?.jsonArray ?: JsonArray(emptyList())
                val exclude = listOf("embedding", "tts", "transcribe", "lyria", "imagen", "aqa", "decision", "genie")
                arr.mapNotNull { el ->
                    val obj = el.jsonObject
                    val rawName = obj["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    val id = rawName.removePrefix("models/").trim()
                    val lower = id.lowercase()
                    if (exclude.any { lower.contains(it) }) return@mapNotNull null
                    val methods = obj["supportedGenerationMethods"]?.jsonArray
                        ?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
                    if (methods.isNotEmpty() && "generateContent" !in methods) return@mapNotNull null
                    val display = obj["displayName"]?.jsonPrimitive?.contentOrNull ?: id
                    LlmModelInfo(
                        id = id,
                        displayName = display,
                        supportsVision = true,
                        supportsPdfDocument = true
                    )
                }.distinctBy { it.id }
                    .sortedByDescending { it.id in providerType.fallbackModels }
            }.recoverCatching { throw LlmError.InvalidSchema() }
            401, 403 -> Result.failure(LlmError.Unauthorized())
            429, 503 -> Result.failure(LlmError.RateLimited())
            else -> Result.failure(LlmError.NetworkFailure(raw.code, extractErrorMessage(raw.body)))
        }
    }

    override suspend fun parseAudioChunk(
        apiKey: String,
        preferredModel: String?,
        audioFile: File,
        mimeType: String,
        chunkPrompt: String,
        onModelResolved: (String) -> Unit
    ): Result<LlmChunkParseResult> {
        if (apiKey.isBlank()) return Result.failure(LlmError.MissingApiKey())
        if (!audioFile.exists() || audioFile.length() == 0L) {
            return Result.failure(LlmError.InvalidSchema())
        }

        var useFilesApi = audioFile.length() > filesApiThresholdBytes
        var currentModel = preferredModel
        var lastFailure: Throwable = LlmError.InvalidSchema()

        // At least 2 retries (3 total attempts per audio chunk)
        repeat(3) { attempt ->
            val genOutcome: Result<AdaptiveGenerationOutcome> = if (!useFilesApi) {
                val audioBytes = runCatching { audioFile.readBytes() }
                    .getOrElse { return Result.failure(LlmError.InvalidSchema()) }
                val b64 = Base64.encodeToString(audioBytes, Base64.NO_WRAP)
                val audioPart = buildJsonObject {
                    put("inlineData", buildJsonObject {
                        put("mimeType", mimeType)
                        put("data", b64)
                    })
                }
                executeGeminiAudioGeneration(
                    apiKey = apiKey,
                    preferredModel = currentModel,
                    userPrompt = chunkPrompt,
                    audioPart = audioPart,
                    onModelResolved = { resolved ->
                        currentModel = resolved
                        onModelResolved(resolved)
                    }
                )
            } else {
                parseWithGeminiFilesApi(
                    apiKey = apiKey,
                    preferredModel = currentModel,
                    audioFile = audioFile,
                    mimeType = mimeType,
                    userPrompt = chunkPrompt,
                    onModelResolved = { resolved ->
                        currentModel = resolved
                        onModelResolved(resolved)
                    }
                )
            }

            genOutcome.fold(
                onSuccess = { outcome ->
                    val parsed = parseChunkJson(outcome.rawBody)
                    if (parsed.isSuccess) return parsed
                    val normalized = AudioTranscriptNormalizer.normalizeWithAnswerKeySplit(outcome.rawBody)
                    if (normalized.structuredText.isNotBlank() &&
                        (normalized.extractedAnswerKeyText.isNotBlank() || attempt == 2)
                    ) {
                        return Result.success(LlmChunkParseResult(transcript = outcome.rawBody.trim()))
                    }
                    lastFailure = parsed.exceptionOrNull() ?: LlmError.InvalidSchema()
                },
                onFailure = { err ->
                    lastFailure = err
                    if (err is LlmError.NetworkFailure && err.statusCode == 413 && !useFilesApi) {
                        useFilesApi = true
                        return@repeat
                    }
                    if (err is LlmError.Unauthorized || err is LlmError.MissingApiKey || err is LlmError.Offline) {
                        return Result.failure(err)
                    }
                }
            )
            if (attempt < 2) {
                delay(500L * (attempt + 1))
            }
        }
        return Result.failure(lastFailure)
    }

    private suspend fun parseWithGeminiFilesApi(
        apiKey: String,
        preferredModel: String?,
        audioFile: File,
        mimeType: String,
        userPrompt: String,
        onModelResolved: (String) -> Unit
    ): Result<AdaptiveGenerationOutcome> {
        val uploaded = uploadFileToGeminiFilesApi(apiKey, audioFile, mimeType)
            .getOrElse { return Result.failure(it) }
        val (fileName, fileUri) = uploaded
        return try {
            awaitGeminiFileActive(apiKey, fileName).getOrElse { return Result.failure(it) }
            val filePart = buildJsonObject {
                put("fileData", buildJsonObject {
                    put("mimeType", mimeType)
                    put("fileUri", fileUri)
                })
            }
            executeGeminiAudioGeneration(
                apiKey = apiKey,
                preferredModel = preferredModel,
                userPrompt = userPrompt,
                audioPart = filePart,
                onModelResolved = onModelResolved
            )
        } finally {
            deleteGeminiUploadedFile(apiKey, fileName)
        }
    }

    private suspend fun uploadFileToGeminiFilesApi(
        apiKey: String,
        audioFile: File,
        mimeType: String
    ): Result<Pair<String, String>> = withContext(Dispatchers.IO) {
        val numBytes = audioFile.length()
        val displayName = audioFile.name.take(64).ifBlank { "audio_chunk" }
        val initBody = buildJsonObject {
            put("file", buildJsonObject {
                put("display_name", displayName)
            })
        }.toString()

        val uploadUrl: String = try {
            val initRequest = Request.Builder()
                .url("https://generativelanguage.googleapis.com/upload/v1beta/files")
                .header("x-goog-api-key", apiKey)
                .header("X-Goog-Upload-Protocol", "resumable")
                .header("X-Goog-Upload-Command", "start")
                .header("X-Goog-Upload-Header-Content-Length", numBytes.toString())
                .header("X-Goog-Upload-Header-Content-Type", mimeType)
                .header("Content-Type", "application/json")
                .post(initBody.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            client.newCall(initRequest).execute().use { resp ->
                when (resp.code) {
                    in 200..299 -> resp.header("x-goog-upload-url")
                        ?: resp.header("X-Goog-Upload-URL")
                        ?: return@withContext Result.failure(LlmError.InvalidSchema())
                    401, 403 -> return@withContext Result.failure(LlmError.Unauthorized())
                    429, 503 -> return@withContext Result.failure(LlmError.RateLimited())
                    else -> return@withContext Result.failure(
                        LlmError.NetworkFailure(resp.code, extractErrorMessage(resp.body?.string().orEmpty()))
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            return@withContext Result.failure(LlmError.Offline())
        }

        try {
            val uploadRequest = Request.Builder()
                .url(uploadUrl)
                .header("Content-Length", numBytes.toString())
                .header("X-Goog-Upload-Offset", "0")
                .header("X-Goog-Upload-Command", "upload, finalize")
                .post(audioFile.asRequestBody(mimeType.toMediaType()))
                .build()
            client.newCall(uploadRequest).execute().use { resp ->
                val respBody = resp.body?.string().orEmpty()
                when (resp.code) {
                    in 200..299 -> {
                        val root = runCatching { json.parseToJsonElement(respBody).jsonObject }
                            .getOrElse { return@withContext Result.failure(LlmError.InvalidSchema()) }
                        val fileObj = root["file"]?.jsonObject ?: root
                        val name = fileObj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                            ?: return@withContext Result.failure(LlmError.InvalidSchema())
                        val uri = fileObj["uri"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                            ?: return@withContext Result.failure(LlmError.InvalidSchema())
                        Result.success(name to uri)
                    }
                    401, 403 -> Result.failure(LlmError.Unauthorized())
                    429, 503 -> Result.failure(LlmError.RateLimited())
                    else -> Result.failure(LlmError.NetworkFailure(resp.code, extractErrorMessage(respBody)))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            Result.failure(LlmError.Offline())
        }
    }

    private suspend fun awaitGeminiFileActive(apiKey: String, fileName: String): Result<Unit> {
        val cleanName = fileName.trimStart('/')
        repeat(12) {
            val raw = executeRawWithBackoff {
                Request.Builder()
                    .url("https://generativelanguage.googleapis.com/v1beta/$cleanName?key=$apiKey")
                    .get()
                    .build()
            }.getOrElse { return Result.failure(it) }
            if (raw.code !in 200..299) {
                return Result.success(Unit)
            }
            val state = runCatching {
                val root = json.parseToJsonElement(raw.body).jsonObject
                (root["state"] ?: root["file"]?.jsonObject?.get("state"))?.jsonPrimitive?.contentOrNull
            }.getOrNull()
            when (state?.uppercase()) {
                null, "ACTIVE" -> return Result.success(Unit)
                "FAILED" -> return Result.failure(LlmError.NetworkFailure(detail = "Ses dosyası sunucuda işlenemedi."))
                else -> delay(1000L)
            }
        }
        return Result.success(Unit)
    }

    private suspend fun deleteGeminiUploadedFile(apiKey: String, fileName: String) {
        val cleanName = fileName.trimStart('/')
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url("https://generativelanguage.googleapis.com/v1beta/$cleanName?key=$apiKey")
                    .delete()
                    .build()
                client.newCall(request).execute().close()
            }
        }
    }

    private suspend fun executeGeminiAudioGeneration(
        apiKey: String,
        preferredModel: String?,
        userPrompt: String,
        audioPart: JsonObject,
        onModelResolved: (String) -> Unit
    ): Result<AdaptiveGenerationOutcome> {
        val initialModel = preferredModel?.trim()?.takeIf { it.isNotEmpty() } ?: providerType.defaultModel
        val triedModels = linkedSetOf<String>()
        val candidateQueue = ArrayDeque<String>()
        candidateQueue.add(initialModel)
        var discoveredFetched = false
        var lastError: Throwable = LlmError.NetworkFailure()

        while (candidateQueue.isNotEmpty() && triedModels.size < 4) {
            val activeModel = candidateQueue.removeFirst()
            if (!triedModels.add(activeModel)) continue

            val payload = buildJsonObject {
                put("systemInstruction", buildJsonObject {
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", BlindAccessibilityPrompts.AUDIO_CHUNK_PARSE_SYSTEM) })
                    })
                })
                put("contents", buildJsonArray {
                    add(buildJsonObject {
                        put("role", "user")
                        put("parts", buildJsonArray {
                            add(buildJsonObject { put("text", userPrompt) })
                            add(audioPart)
                        })
                    })
                })
                put("generationConfig", buildJsonObject {
                    put("maxOutputTokens", 16384)
                })
            }

            val url = "https://generativelanguage.googleapis.com/v1beta/models/${activeModel.removePrefix("models/")}:generateContent?key=$apiKey"
            val raw = executeRawWithBackoff {
                Request.Builder()
                    .url(url)
                    .header("Content-Type", "application/json")
                    .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                    .build()
            }.getOrElse { return Result.failure(it) }

            when (raw.code) {
                in 200..299 -> {
                    val extracted = runCatching { extractGeneratedText(raw.body) }
                        .getOrElse { return Result.failure(LlmError.InvalidSchema()) }
                    if (activeModel != initialModel) onModelResolved(activeModel)
                    return Result.success(AdaptiveGenerationOutcome(extracted, activeModel))
                }
                401, 403 -> return Result.failure(LlmError.Unauthorized())
                404 -> lastError = LlmError.ModelNotFound(activeModel)
                400 -> {
                    val detail = extractErrorMessage(raw.body)
                    if (looksLikeModelNotFound("${raw.body} $detail".lowercase())) {
                        lastError = LlmError.ModelNotFound(activeModel)
                    } else {
                        return Result.failure(LlmError.UnsupportedParameter(detail.ifBlank { "HTTP 400" }))
                    }
                }
                else -> return Result.failure(LlmError.NetworkFailure(raw.code, extractErrorMessage(raw.body)))
            }

            if (!discoveredFetched) {
                discoveredFetched = true
                val liveModels = listAvailableModels(apiKey).getOrDefault(emptyList()).map { it.id }
                (liveModels + providerType.fallbackModels).distinct()
                    .filter { it !in triedModels && it !in candidateQueue }
                    .forEach { candidateQueue.addLast(it) }
            }
        }
        return Result.failure(lastError)
    }

    override fun buildGenerationRequest(
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        attachments: List<LlmMediaAttachment>,
        params: AdaptiveRequestParams
    ): Request {
        val parts = buildJsonArray {
            add(buildJsonObject { put("text", userPrompt) })
            attachments.forEach { media ->
                val b64 = Base64.encodeToString(media.bytes, Base64.NO_WRAP)
                add(buildJsonObject {
                    put("inlineData", buildJsonObject {
                        put("mimeType", media.mimeType)
                        put("data", b64)
                    })
                })
            }
        }

        val payload = buildJsonObject {
            put("systemInstruction", buildJsonObject {
                put("parts", buildJsonArray {
                    add(buildJsonObject { put("text", systemPrompt) })
                })
            })
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("parts", parts)
                })
            })
            if (params.tokenLimitParam == TokenLimitParam.MAX_OUTPUT_TOKENS) {
                put("generationConfig", buildJsonObject {
                    put("maxOutputTokens", params.maxOutputTokens)
                })
            }
        }

        val url = "https://generativelanguage.googleapis.com/v1beta/models/${model.removePrefix("models/")}:generateContent?key=$apiKey"
        return Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
    }

    override fun extractGeneratedText(responseBody: String): String {
        val obj = json.parseToJsonElement(responseBody).jsonObject
        val parts = obj["candidates"]?.jsonArray?.firstOrNull()
            ?.jsonObject?.get("content")?.jsonObject
            ?.get("parts")?.jsonArray
            ?: throw LlmError.InvalidSchema()
        val combined = parts.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
            .joinToString("\n")
        return combined.ifBlank { throw LlmError.InvalidSchema() }
    }
}

class ClaudeLlmProvider(
    client: OkHttpClient,
    json: Json
) : BaseHttpLlmProvider(client, json) {
    override val providerType: LlmProviderType = LlmProviderType.CLAUDE

    override fun initialRequestParams(isChunkParsing: Boolean): AdaptiveRequestParams =
        AdaptiveRequestParams(
            includeTemperature = false,
            includeTopP = false,
            tokenLimitParam = TokenLimitParam.MAX_TOKENS,
            maxOutputTokens = if (isChunkParsing) 8192 else 2048,
            attachMedia = true
        )

    override suspend fun listAvailableModels(apiKey: String): Result<List<LlmModelInfo>> {
        if (apiKey.isBlank()) return Result.failure(LlmError.MissingApiKey())
        val raw = executeRawWithBackoff {
            Request.Builder()
                .url("https://api.anthropic.com/v1/models?limit=100")
                .header("x-api-key", apiKey)
                .header("anthropic-version", "2023-06-01")
                .get()
                .build()
        }.getOrElse { return Result.failure(it) }

        return when (raw.code) {
            in 200..299 -> runCatching {
                val arr = json.parseToJsonElement(raw.body).jsonObject["data"]?.jsonArray ?: JsonArray(emptyList())
                arr.mapNotNull { el ->
                    val obj = el.jsonObject
                    val id = obj["id"]?.jsonPrimitive?.contentOrNull?.trim() ?: return@mapNotNull null
                    val display = obj["display_name"]?.jsonPrimitive?.contentOrNull ?: id
                    LlmModelInfo(
                        id = id,
                        displayName = display,
                        supportsVision = true,
                        supportsPdfDocument = true
                    )
                }.distinctBy { it.id }
            }.recoverCatching { throw LlmError.InvalidSchema() }
            401, 403 -> Result.failure(LlmError.Unauthorized())
            429, 503 -> Result.failure(LlmError.RateLimited())
            else -> Result.failure(LlmError.NetworkFailure(raw.code, extractErrorMessage(raw.body)))
        }
    }

    override fun buildGenerationRequest(
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        attachments: List<LlmMediaAttachment>,
        params: AdaptiveRequestParams
    ): Request {
        val contentArray = buildJsonArray {
            attachments.forEach { media ->
                val b64 = Base64.encodeToString(media.bytes, Base64.NO_WRAP)
                if (media.mimeType == "application/pdf") {
                    add(buildJsonObject {
                        put("type", "document")
                        put("source", buildJsonObject {
                            put("type", "base64")
                            put("media_type", "application/pdf")
                            put("data", b64)
                        })
                    })
                } else {
                    add(buildJsonObject {
                        put("type", "image")
                        put("source", buildJsonObject {
                            put("type", "base64")
                            put("media_type", media.mimeType)
                            put("data", b64)
                        })
                    })
                }
            }
            add(buildJsonObject {
                put("type", "text")
                put("text", userPrompt)
            })
        }

        val payload = buildJsonObject {
            put("model", model)
            put("max_tokens", params.maxOutputTokens)
            put("system", systemPrompt)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("content", contentArray)
                })
            })
        }

        return Request.Builder()
            .url("https://api.anthropic.com/v1/messages")
            .header("x-api-key", apiKey)
            .header("anthropic-version", "2023-06-01")
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
    }

    override fun extractGeneratedText(responseBody: String): String {
        val obj = json.parseToJsonElement(responseBody).jsonObject
        val arr = obj["content"]?.jsonArray ?: throw LlmError.InvalidSchema()
        val combined = arr.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
            .joinToString("\n")
        return combined.ifBlank { throw LlmError.InvalidSchema() }
    }
}
