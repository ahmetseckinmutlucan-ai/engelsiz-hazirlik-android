package com.engelsizhazirlik.app.data.remote.llm

import android.util.Base64
import com.engelsizhazirlik.app.domain.model.LlmProviderType
import com.engelsizhazirlik.app.domain.model.TargetExam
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
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

internal object BlindAccessibilityPrompts {
    const val REPAIR_SYSTEM = """
        Sen Türkiye sınavlarına (EKPSS, YKS, LGS, KPSS) hazırlanan görme engelli öğrenciler için metin ayrıştıran bir uzmansın.
        Sadece geçerli JSON döndür. Markdown veya ek açıklama yazma.
        Şema: {"questions":[{"number":1,"questionText":"...","options":{"A":"...","B":"..."},"correctOption":"A"}]}
    """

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

abstract class BaseHttpLlmProvider(
    protected val client: OkHttpClient,
    protected val json: Json
) : LlmProvider {

    protected suspend fun executeWithBackoff(requestBuilder: () -> Request): Result<String> =
        withContext(Dispatchers.IO) {
            var attempt = 0
            var delayMs = 600L
            while (attempt < 3) {
                try {
                    client.newCall(requestBuilder()).execute().use { response ->
                        val bodyText = response.body?.string().orEmpty()
                        when (response.code) {
                            in 200..299 -> return@withContext Result.success(bodyText)
                            401, 403 -> return@withContext Result.failure(LlmError.Unauthorized())
                            429, 503 -> {
                                if (attempt == 2) {
                                    return@withContext Result.failure(LlmError.RateLimited())
                                }
                                delay(delayMs)
                                delayMs *= 2
                                attempt++
                            }
                            else -> return@withContext Result.failure(
                                LlmError.NetworkFailure(response.code)
                            )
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

    protected fun parseStructuredQuestionsJson(rawText: String): Result<LlmPageParseResult> {
        val cleaned = rawText
            .trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        return runCatching {
            json.decodeFromString<LlmPageParseResult>(cleaned)
        }.recoverCatching {
            throw LlmError.InvalidSchema()
        }
    }

    protected abstract suspend fun generateText(
        apiKey: String,
        systemPrompt: String,
        userPrompt: String,
        imageBytes: ByteArray? = null,
        imageMimeType: String = "image/png"
    ): Result<String>

    override suspend fun testConnection(apiKey: String): Result<String> {
        if (apiKey.isBlank()) return Result.failure(LlmError.MissingApiKey())
        return generateText(
            apiKey = apiKey,
            systemPrompt = "Kısa ve Türkçe yanıt ver.",
            userPrompt = "Sadece 'Bağlantı başarılı' yaz."
        ).map { "Bağlantı başarılı! ${providerType.displayName} yanıt verdi." }
    }

    override suspend fun repairPageStructure(
        apiKey: String,
        rawPageText: String,
        pageNumber: Int
    ): Result<LlmPageParseResult> {
        if (apiKey.isBlank()) return Result.failure(LlmError.MissingApiKey())
        return generateText(
            apiKey = apiKey,
            systemPrompt = BlindAccessibilityPrompts.REPAIR_SYSTEM,
            userPrompt = "Sayfa $pageNumber metni:\n$rawPageText"
        ).fold(
            onSuccess = { parseStructuredQuestionsJson(it) },
            onFailure = { Result.failure(it) }
        )
    }

    override suspend fun describeFigureForBlindStudent(
        apiKey: String,
        figureBytes: ByteArray,
        mimeType: String,
        questionContext: String
    ): Result<String> {
        if (apiKey.isBlank()) return Result.failure(LlmError.MissingApiKey())
        return generateText(
            apiKey = apiKey,
            systemPrompt = BlindAccessibilityPrompts.FIGURE_SYSTEM,
            userPrompt = "Soru bağlamı: $questionContext\nLütfen görseli cevabı açık etmeden betimle.",
            imageBytes = figureBytes,
            imageMimeType = mimeType
        )
    }

    override suspend fun explainQuestionForBlindStudent(
        apiKey: String,
        questionText: String,
        optionsText: String,
        userAnswerLabel: String?,
        correctAnswerLabel: String?,
        targetExam: TargetExam
    ): Result<String> {
        if (apiKey.isBlank()) return Result.failure(LlmError.MissingApiKey())
        val prompt = buildString {
            appendLine("Soru: $questionText")
            appendLine("Şıklar: $optionsText")
            appendLine("Öğrencinin cevabı: ${userAnswerLabel ?: "Boş bırakıldı"}")
            appendLine("Doğru cevap: ${correctAnswerLabel ?: "Bilinmiyor"}")
            appendLine("Adım adım, sesli dinlemeye uygun Türkçe çözüm açıkla.")
        }
        return generateText(
            apiKey = apiKey,
            systemPrompt = BlindAccessibilityPrompts.explainSystem(targetExam),
            userPrompt = prompt
        )
    }
}

/** Shared client for OpenAI-compatible Chat Completions (OpenAI, xAI Grok, DeepSeek). */
open class OpenAiCompatibleProvider(
    override val providerType: LlmProviderType,
    private val endpointUrl: String,
    private val modelName: String,
    client: OkHttpClient,
    json: Json
) : BaseHttpLlmProvider(client, json) {

    override suspend fun generateText(
        apiKey: String,
        systemPrompt: String,
        userPrompt: String,
        imageBytes: ByteArray?,
        imageMimeType: String
    ): Result<String> {
        val userContent = if (imageBytes != null && providerType != LlmProviderType.DEEPSEEK) {
            val b64 = Base64.encodeToString(imageBytes, Base64.NO_WRAP)
            buildJsonArray {
                add(buildJsonObject {
                    put("type", "text")
                    put("text", userPrompt)
                })
                add(buildJsonObject {
                    put("type", "image_url")
                    put("image_url", buildJsonObject {
                        put("url", "data:$imageMimeType;base64,$b64")
                    })
                })
            }
        } else {
            JsonPrimitive(userPrompt)
        }

        val payload = buildJsonObject {
            put("model", modelName)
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
            put("temperature", 0.2)
        }

        return executeWithBackoff {
            Request.Builder()
                .url(endpointUrl)
                .header("Authorization", "Bearer $apiKey")
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
        }.mapCatching { body ->
            runCatching {
                val obj = json.parseToJsonElement(body).jsonObject
                obj["choices"]?.jsonArray?.firstOrNull()
                    ?.jsonObject?.get("message")?.jsonObject
                    ?.get("content")?.jsonPrimitive?.contentOrNull
                    ?: throw LlmError.InvalidSchema()
            }.getOrElse { throw LlmError.InvalidSchema() }
        }
    }
}

class OpenAiLlmProvider(client: OkHttpClient, json: Json) : OpenAiCompatibleProvider(
    providerType = LlmProviderType.OPENAI,
    endpointUrl = "https://api.openai.com/v1/chat/completions",
    modelName = LlmProviderType.OPENAI.defaultModel,
    client = client,
    json = json
)

class GrokLlmProvider(client: OkHttpClient, json: Json) : OpenAiCompatibleProvider(
    providerType = LlmProviderType.GROK,
    endpointUrl = "https://api.x.ai/v1/chat/completions",
    modelName = LlmProviderType.GROK.defaultModel,
    client = client,
    json = json
)

class DeepSeekLlmProvider(client: OkHttpClient, json: Json) : OpenAiCompatibleProvider(
    providerType = LlmProviderType.DEEPSEEK,
    endpointUrl = "https://api.deepseek.com/chat/completions",
    modelName = LlmProviderType.DEEPSEEK.defaultModel,
    client = client,
    json = json
)

class GeminiLlmProvider(
    client: OkHttpClient,
    json: Json
) : BaseHttpLlmProvider(client, json) {
    override val providerType: LlmProviderType = LlmProviderType.GEMINI

    override suspend fun generateText(
        apiKey: String,
        systemPrompt: String,
        userPrompt: String,
        imageBytes: ByteArray?,
        imageMimeType: String
    ): Result<String> {
        val parts = buildJsonArray {
            add(buildJsonObject { put("text", userPrompt) })
            if (imageBytes != null) {
                val b64 = Base64.encodeToString(imageBytes, Base64.NO_WRAP)
                add(buildJsonObject {
                    put("inlineData", buildJsonObject {
                        put("mimeType", imageMimeType)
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
        }

        val url = "https://generativelanguage.googleapis.com/v1beta/models/${providerType.defaultModel}:generateContent?key=$apiKey"
        return executeWithBackoff {
            Request.Builder()
                .url(url)
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
        }.mapCatching { body ->
            runCatching {
                val obj = json.parseToJsonElement(body).jsonObject
                obj["candidates"]?.jsonArray?.firstOrNull()
                    ?.jsonObject?.get("content")?.jsonObject
                    ?.get("parts")?.jsonArray?.firstOrNull()
                    ?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull
                    ?: throw LlmError.InvalidSchema()
            }.getOrElse { throw LlmError.InvalidSchema() }
        }
    }
}

class ClaudeLlmProvider(
    client: OkHttpClient,
    json: Json
) : BaseHttpLlmProvider(client, json) {
    override val providerType: LlmProviderType = LlmProviderType.CLAUDE

    override suspend fun generateText(
        apiKey: String,
        systemPrompt: String,
        userPrompt: String,
        imageBytes: ByteArray?,
        imageMimeType: String
    ): Result<String> {
        val contentArray = buildJsonArray {
            if (imageBytes != null) {
                val b64 = Base64.encodeToString(imageBytes, Base64.NO_WRAP)
                add(buildJsonObject {
                    put("type", "image")
                    put("source", buildJsonObject {
                        put("type", "base64")
                        put("media_type", imageMimeType)
                        put("data", b64)
                    })
                })
            }
            add(buildJsonObject {
                put("type", "text")
                put("text", userPrompt)
            })
        }

        val payload = buildJsonObject {
            put("model", providerType.defaultModel)
            put("max_tokens", 1024)
            put("system", systemPrompt)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("content", contentArray)
                })
            })
        }

        return executeWithBackoff {
            Request.Builder()
                .url("https://api.anthropic.com/v1/messages")
                .header("x-api-key", apiKey)
                .header("anthropic-version", "2023-06-01")
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
        }.mapCatching { body ->
            runCatching {
                val obj = json.parseToJsonElement(body).jsonObject
                obj["content"]?.jsonArray?.firstOrNull()
                    ?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull
                    ?: throw LlmError.InvalidSchema()
            }.getOrElse { throw LlmError.InvalidSchema() }
        }
    }
}
