package com.engelsizhazirlik.app.data.remote.llm

import com.engelsizhazirlik.app.domain.model.LlmProviderType
import com.engelsizhazirlik.app.domain.model.TargetExam
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class LlmModelInfo(
    val id: String,
    val displayName: String = id,
    val supportsVision: Boolean = false,
    val supportsPdfDocument: Boolean = false
)

data class LlmMediaAttachment(
    val mimeType: String,
    val bytes: ByteArray
)

@Serializable
data class LlmStructuredQuestion(
    val number: Int,
    val questionText: String,
    val options: Map<String, String> = emptyMap(),
    val correctOption: String? = null,
    val sectionTitle: String? = null,
    val subjectName: String? = null,
    val unitTitle: String? = null,
    val topicTitle: String? = null,
    val sectionType: String? = null,
    val sharedPassageText: String? = null,
    val hasVisualFigure: Boolean = false
)

@Serializable
data class LlmPageParseResult(
    val questions: List<LlmStructuredQuestion> = emptyList()
)

@Serializable
data class LlmParsedSection(
    val title: String,
    val type: String = "TEST",
    val subjectName: String? = null,
    val unitTitle: String? = null,
    val topicTitle: String? = null,
    val questions: List<LlmStructuredQuestion> = emptyList()
)

@Serializable
data class LlmParsedStudyNote(
    val title: String,
    val subjectName: String? = null,
    val unitTitle: String? = null,
    val topicTitle: String? = null,
    val content: String
)

@Serializable
data class LlmChunkParseResult(
    val sections: List<LlmParsedSection> = emptyList(),
    val questions: List<LlmStructuredQuestion> = emptyList(),
    val studyNotes: List<LlmParsedStudyNote> = emptyList(),
    val answerKeys: Map<String, Map<Int, String>> = emptyMap(),
    val globalAnswerKeys: Map<Int, String> = emptyMap(),
    val transcript: String? = null
)

data class LlmConnectionTestResult(
    val activeModel: String,
    val discoveredModels: List<LlmModelInfo>,
    val turkishMessage: String
)

sealed class LlmError(val turkishMessage: String) : Exception(turkishMessage) {
    class MissingApiKey : LlmError("Bu özellik için Ayarlar ekranından bir yapay zeka API anahtarı girmelisiniz.")
    class AudioUnsupportedByProvider(providerName: String? = null) : LlmError(
        if (!providerName.isNullOrBlank()) {
            "$providerName doğrudan ses transkripsiyonu desteklemiyor. Ses dosyalarından (MP3/ZIP) test çıkarmak için Ayarlar'dan Gemini veya OpenAI API anahtarı eklemeniz gerekir."
        } else {
            "Ses dosyalarından (MP3/ZIP) test çıkarmak için Ayarlar'dan Gemini veya OpenAI API anahtarı eklemeniz gerekir."
        }
    )
    class Unauthorized : LlmError("API anahtarı geçersiz veya yetkisiz (HTTP 401/403). Lütfen Ayarlar'dan kontrol edin.")
    class ModelNotFound(val model: String) : LlmError("Seçili model ($model) bulunamadı veya kullanımdan kaldırılmış (HTTP 404). Lütfen Ayarlar'dan canlı model listesini yenileyin.")
    class UnsupportedParameter(val detail: String) : LlmError("Yapay zeka sağlayıcısı gönderilen bir parametreyi kabul etmedi (HTTP 400): $detail")
    class RateLimited : LlmError("Hız sınırına veya kota limitine ulaşıldı (HTTP 429). Lütfen biraz sonra tekrar deneyin.")
    class Offline : LlmError("İnternet bağlantısı yok veya zaman aşımı oluştu. Çevrimdışı yerel sonuçlar kullanılmaya devam ediliyor.")
    class InvalidSchema : LlmError("Yapay zeka yanıtı beklenen JSON yapısında değil. Yerel sonuç korundu.")
    class NetworkFailure(val statusCode: Int? = null, val detail: String? = null) : LlmError(
        if (statusCode != null) {
            val extra = detail?.take(140)?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
            "Yapay zeka sunucusu hata döndürdü (Durum kodu: $statusCode)$extra."
        } else {
            "Yapay zeka isteği tamamlanamadı."
        }
    )
    class MissingFigure : LlmError("Kırpılmış şekil dosyası bulunamadı veya okunamadı.")
}

interface LlmProvider {
    val providerType: LlmProviderType
    val supportsAudioTranscription: Boolean get() = false

    suspend fun listAvailableModels(apiKey: String): Result<List<LlmModelInfo>>

    suspend fun testConnection(apiKey: String): Result<String>

    suspend fun testConnectionAndDiscoverModels(
        apiKey: String,
        preferredModel: String? = null
    ): Result<LlmConnectionTestResult>

    suspend fun repairPageStructure(
        apiKey: String,
        rawPageText: String,
        pageNumber: Int
    ): Result<LlmPageParseResult>

    suspend fun parseDocumentChunk(
        apiKey: String,
        preferredModel: String? = null,
        chunkPrompt: String,
        attachments: List<LlmMediaAttachment> = emptyList(),
        onModelResolved: (String) -> Unit = {}
    ): Result<LlmChunkParseResult>

    suspend fun parseAudioChunk(
        apiKey: String,
        preferredModel: String? = null,
        audioFile: File,
        mimeType: String,
        chunkPrompt: String,
        onModelResolved: (String) -> Unit = {}
    ): Result<LlmChunkParseResult> = Result.failure(LlmError.AudioUnsupportedByProvider(providerType.displayName))

    suspend fun describeFigureForBlindStudent(
        apiKey: String,
        figureBytes: ByteArray,
        mimeType: String,
        questionContext: String,
        preferredModel: String? = null
    ): Result<String>

    suspend fun explainQuestionForBlindStudent(
        apiKey: String,
        questionText: String,
        optionsText: String,
        userAnswerLabel: String?,
        correctAnswerLabel: String?,
        targetExam: TargetExam,
        preferredModel: String? = null
    ): Result<String>
}
