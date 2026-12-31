package com.engelsizhazirlik.app.parser

import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Extracts plain text from .txt files with strict UTF-8 validation and automatic
 * Turkish Windows-1254 encoding detection.
 */
object TxtExtractor {

    private val windows1254: Charset = Charset.forName("windows-1254")

    fun extract(file: File): String {
        if (!file.exists() || file.length() == 0L) {
            throw EmptyDocumentException()
        }
        val decoded = decodeBytes(file.readBytes())
        if (decoded.isBlank()) {
            throw EmptyDocumentException()
        }
        return decoded
    }

    fun decodeBytes(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""

        // Strip UTF-8 BOM if present
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }

        // Strict UTF-8 decoding test
        val utf8Decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            utf8Decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Exception) {
            // Fall back to Turkish Windows-1254
            String(bytes, windows1254)
        }
    }
}
