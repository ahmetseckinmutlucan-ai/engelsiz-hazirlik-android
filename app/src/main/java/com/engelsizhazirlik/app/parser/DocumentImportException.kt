package com.engelsizhazirlik.app.parser

import android.content.Context
import com.engelsizhazirlik.app.R

/**
 * Typed document import exceptions carrying 100% natural Turkish user-facing messages
 * so raw JVM/Android exception strings never reach TalkBack, Jieshuo, or the UI.
 */
sealed class DocumentImportException(
    val turkishMessage: String,
    cause: Throwable? = null
) : Exception(turkishMessage, cause)

class EmptyDocumentException(
    msg: String = "Seçilen dosya boş veya okunabilir metin içermiyor."
) : DocumentImportException(msg)

class EncryptedPdfException(
    msg: String = "Bu PDF dosyası şifreli olduğu için açılamadı. Lütfen şifresiz bir kopyasını seçin."
) : DocumentImportException(msg)

class CorruptDocumentException(
    msg: String = "Dosya bozuk veya okunamıyor. Lütfen geçerli bir belge seçin.",
    cause: Throwable? = null
) : DocumentImportException(msg, cause)

class UnsupportedFormatException(
    msg: String = "Desteklenmeyen dosya türü. Lütfen PDF, DOCX, EPUB veya TXT dosyası seçin."
) : DocumentImportException(msg)

class UnparsableContentException(
    msg: String = "Belgede ayrıştırılabilir soru veya konu anlatımı bulunamadı."
) : DocumentImportException(msg)

object TurkishErrorMapper {
    fun toTurkishMessage(context: Context, error: Throwable): String {
        return when (error) {
            is EmptyDocumentException -> context.getString(R.string.import_error_empty_file)
            is EncryptedPdfException -> context.getString(R.string.import_error_encrypted_pdf)
            is CorruptDocumentException -> context.getString(R.string.import_error_corrupt_file)
            is UnsupportedFormatException -> context.getString(R.string.library_unsupported_format)
            is UnparsableContentException -> context.getString(R.string.import_error_unparsable)
            is SecurityException -> context.getString(R.string.library_file_copy_error)
            else -> context.getString(R.string.import_error_unexpected)
        }
    }
}
