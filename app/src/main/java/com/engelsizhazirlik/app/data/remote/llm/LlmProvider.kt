package com.engelsizhazirlik.app.data.remote.llm

import com.engelsizhazirlik.app.domain.model.LlmProviderType
import com.engelsizhazirlik.app.domain.model.TargetExam
import kotlinx.serialization.Serializable

@Serializable
data class LlmStructuredQuestion(
    val number: Int,
    val questionText: String,
    val options: Map<String, String> = emptyMap(),
    val correctOption: String? = null
)

@Serializable
data class LlmPageParseResult(
    val questions: List<LlmStructuredQuestion> = emptyList()
)

sealed class LlmError(val turkishMessage: String) : Exception(turkishMessage) {
    class MissingApiKey : LlmError("Bu özellik için Ayarlar ekranından bir yapay zeka API anahtarı girmelisiniz.")
    class Unauthorized : LlmError("API anahtarı geçersiz veya yetkisiz (HTTP 401). Lütfen Ayarlar'dan kontrol edin.")
    class RateLimited : LlmError("Hız sınırına veya kota limitine ulaşıldı (HTTP 429). Lütfen biraz sonra tekrar deneyin.")
    class Offline : LlmError("İnternet bağlantısı yok. Çevrimdışı yerel sonuçlar kullanılmaya devam ediliyor.")
    class InvalidSchema : LlmError("Yapay zeka yanıtı beklenen yapıda değil. Yerel sonuç korundu.")
    class NetworkFailure(statusCode: Int? = null) : LlmError(
        if (statusCode != null) {
            "Yapay zeka sunucusu hata döndürdü (Durum kodu: $statusCode). Yerel modda devam edebilirsiniz."
        } else {
            "Yapay zeka isteği tamamlanamadı. Yerel modda devam edebilirsiniz."
        }
    )
    class MissingFigure : LlmError("Kırpılmış şekil dosyası bulunamadı veya okunamadı.")
}

interface LlmProvider {
    val providerType: LlmProviderType

    suspend fun testConnection(apiKey: String): Result<String>

    suspend fun repairPageStructure(
        apiKey: String,
        rawPageText: String,
        pageNumber: Int
    ): Result<LlmPageParseResult>

    suspend fun describeFigureForBlindStudent(
        apiKey: String,
        figureBytes: ByteArray,
        mimeType: String,
        questionContext: String
    ): Result<String>

    suspend fun explainQuestionForBlindStudent(
        apiKey: String,
        questionText: String,
        optionsText: String,
        userAnswerLabel: String?,
        correctAnswerLabel: String?,
        targetExam: TargetExam
    ): Result<String>
}
