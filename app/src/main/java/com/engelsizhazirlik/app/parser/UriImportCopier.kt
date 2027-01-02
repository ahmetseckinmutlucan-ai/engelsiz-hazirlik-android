package com.engelsizhazirlik.app.parser

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class CopiedImportFile(
    val file: File,
    val displayName: String,
    val extension: String
)

/**
 * Copies incoming content:// or file:// URIs into app-private filesDir/imports/ immediately
 * so WorkManager never encounters SecurityException when temporary URI grants expire.
 */
@Singleton
class UriImportCopier @Inject constructor(
    @ApplicationContext private val context: Context
) {

    private val supportedExtensions = setOf(
        "pdf", "docx", "epub", "txt", "json", "zip",
        "mp3", "m4a", "wav", "ogg", "aac", "opus"
    )

    suspend fun copyToPrivateStorage(uri: Uri): Result<CopiedImportFile> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val originalName = queryDisplayName(uri) ?: "belge"
            val mimeType = resolver.getType(uri)?.lowercase(Locale.ROOT).orEmpty()
            val extension = resolveExtension(originalName, mimeType)

            if (extension !in supportedExtensions) {
                throw UnsupportedFormatException(context.getString(com.engelsizhazirlik.app.R.string.library_unsupported_format))
            }

            val importsDir = File(context.filesDir, "imports").apply { mkdirs() }
            val safeBase = originalName
                .substringBeforeLast(".")
                .replace(Regex("""[^\p{L}\p{N}_\- ]"""), "")
                .trim()
                .take(48)
                .ifEmpty { "kitap" }

            val targetFile = File(importsDir, "${UUID.randomUUID()}_${safeBase}.$extension")
            val inputStream = resolver.openInputStream(uri)
                ?: throw CorruptDocumentException(context.getString(com.engelsizhazirlik.app.R.string.library_file_copy_error))

            inputStream.use { input ->
                targetFile.outputStream().use { output ->
                    input.copyTo(output, bufferSize = 16 * 1024)
                }
            }

            if (!targetFile.exists() || targetFile.length() == 0L) {
                runCatching { targetFile.delete() }
                throw EmptyDocumentException(context.getString(com.engelsizhazirlik.app.R.string.import_error_empty_file))
            }

            CopiedImportFile(
                file = targetFile,
                displayName = safeBase,
                extension = extension
            )
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        if (uri.scheme == "content") {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) {
                            return cursor.getString(idx)
                        }
                    }
                }
        }
        return uri.lastPathSegment
    }

    private fun resolveExtension(name: String, mimeType: String): String {
        val fromName = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (fromName in supportedExtensions) return fromName
        return when {
            mimeType.contains("pdf") -> "pdf"
            mimeType.contains("wordprocessingml") || mimeType.contains("docx") -> "docx"
            mimeType.contains("epub") -> "epub"
            mimeType.contains("json") -> "json"
            mimeType.contains("text/plain") -> "txt"
            mimeType.contains("zip") -> "zip"
            mimeType.contains("mpeg") || mimeType.contains("mp3") -> "mp3"
            mimeType.contains("mp4") || mimeType.contains("m4a") -> "m4a"
            mimeType.contains("wav") -> "wav"
            mimeType.contains("opus") -> "opus"
            mimeType.contains("ogg") -> "ogg"
            mimeType.contains("aac") -> "aac"
            mimeType.startsWith("audio/") -> "mp3"
            else -> fromName.ifEmpty { "unknown" }
        }
    }

    companion object {
        val AUDIO_EXTENSIONS: Set<String> = setOf("mp3", "m4a", "wav", "ogg", "aac", "opus")

        fun isAudioExtension(ext: String): Boolean = ext.lowercase(Locale.ROOT) in AUDIO_EXTENSIONS

        fun mimeTypeForAudioExtension(ext: String): String = when (ext.lowercase(Locale.ROOT)) {
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "wav" -> "audio/wav"
            "ogg", "opus" -> "audio/ogg"
            "aac" -> "audio/aac"
            else -> "audio/mpeg"
        }
    }
}
