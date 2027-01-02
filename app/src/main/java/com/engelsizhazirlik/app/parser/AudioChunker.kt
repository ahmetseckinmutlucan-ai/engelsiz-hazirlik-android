package com.engelsizhazirlik.app.parser

import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID

data class AudioChunkSlice(
    val file: File,
    val mimeType: String,
    val chunkIndex: Int,
    val totalChunks: Int,
    val isTemporarySlice: Boolean
)

/**
 * Splits oversized or long-running audio recordings (> 8 MB or > 8 minutes) into bounded
 * 5-8 minute chunks without loading the full recording into RAM, preventing OOM and HTTP 413.
 * Uses Android MediaExtractor + MediaMuxer for muxable MP4/M4A/AAC streams and falls back to
 * streaming container/frame-aware slicing for WAV, MP3, OGG, and Opus recordings.
 */
object AudioChunker {

    const val DEFAULT_MAX_CHUNK_BYTES: Long = 8L * 1024 * 1024
    const val DEFAULT_TARGET_CHUNK_BYTES: Long = 6L * 1024 * 1024
    const val DEFAULT_MAX_DURATION_US: Long = 8L * 60 * 1_000_000L
    const val DEFAULT_TARGET_DURATION_US: Long = 6L * 60 * 1_000_000L

    private const val STREAM_BUFFER_SIZE = 64 * 1024
    private const val MUXER_BUFFER_SIZE = 256 * 1024

    suspend fun <T> processChunksSequentially(
        audioFile: File,
        extension: String,
        workDir: File,
        maxChunkBytes: Long = DEFAULT_MAX_CHUNK_BYTES,
        targetChunkBytes: Long = DEFAULT_TARGET_CHUNK_BYTES,
        maxDurationUs: Long = DEFAULT_MAX_DURATION_US,
        targetDurationUs: Long = DEFAULT_TARGET_DURATION_US,
        block: suspend (AudioChunkSlice) -> T
    ): List<T> {
        val ext = extension.lowercase(Locale.ROOT)
        val mimeType = UriImportCopier.mimeTypeForAudioExtension(ext)
        val fileSize = audioFile.length()
        val durationUs = probeDurationUs(audioFile)

        val needsChunking = fileSize > maxChunkBytes || (durationUs > 0L && durationUs > maxDurationUs)
        if (!needsChunking) {
            return listOf(
                block(
                    AudioChunkSlice(
                        file = audioFile,
                        mimeType = mimeType,
                        chunkIndex = 0,
                        totalChunks = 1,
                        isTemporarySlice = false
                    )
                )
            )
        }

        workDir.mkdirs()
        val effectiveTargetBytes = targetChunkBytes.coerceIn(16L * 1024, maxChunkBytes)
        val createdChunks: List<Pair<File, String>> = when {
            ext in setOf("m4a", "mp4", "aac") -> {
                val muxed = trySplitWithMediaMuxer(audioFile, workDir, targetDurationUs)
                if (muxed.isNotEmpty()) {
                    muxed.map { it to "audio/mp4" }
                } else {
                    splitStreamingByFormat(audioFile, ext, workDir, effectiveTargetBytes)
                        .map { it to mimeType }
                }
            }
            else -> splitStreamingByFormat(audioFile, ext, workDir, effectiveTargetBytes)
                .map { it to mimeType }
        }

        val finalChunks = if (createdChunks.isNotEmpty()) {
            createdChunks.mapIndexed { idx, (file, chunkMime) ->
                AudioChunkSlice(
                    file = file,
                    mimeType = chunkMime,
                    chunkIndex = idx,
                    totalChunks = createdChunks.size,
                    isTemporarySlice = true
                )
            }
        } else {
            listOf(
                AudioChunkSlice(
                    file = audioFile,
                    mimeType = mimeType,
                    chunkIndex = 0,
                    totalChunks = 1,
                    isTemporarySlice = false
                )
            )
        }

        val results = mutableListOf<T>()
        var remainingStart = 0
        try {
            for (i in finalChunks.indices) {
                val slice = finalChunks[i]
                remainingStart = i + 1
                try {
                    results.add(block(slice))
                } finally {
                    if (slice.isTemporarySlice) {
                        runCatching { slice.file.delete() }
                    }
                }
            }
        } finally {
            // Ensure any unprocessed temporary slices are deleted on cancellation or exception.
            for (j in remainingStart until finalChunks.size) {
                if (finalChunks[j].isTemporarySlice) {
                    runCatching { finalChunks[j].file.delete() }
                }
            }
        }
        return results
    }

    internal fun probeDurationUs(file: File): Long {
        if (!file.exists() || file.length() == 0L) return 0L
        var retriever: MediaMetadataRetriever? = null
        return runCatching {
            retriever = MediaMetadataRetriever()
            retriever?.setDataSource(file.absolutePath)
            val ms = retriever?.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            if (ms > 0L) ms * 1000L else 0L
        }.getOrDefault(0L).also {
            runCatching { retriever?.release() }
        }
    }

    private fun trySplitWithMediaMuxer(
        sourceFile: File,
        workDir: File,
        targetDurationUs: Long
    ): List<File> {
        val outFiles = mutableListOf<File>()
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        return try {
            extractor.setDataSource(sourceFile.absolutePath)
            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = format
                    break
                }
            }
            if (audioTrackIndex < 0 || audioFormat == null) return emptyList()
            extractor.selectTrack(audioTrackIndex)

            val buffer = ByteBuffer.allocate(MUXER_BUFFER_SIZE)
            val bufferInfo = android.media.MediaCodec.BufferInfo()
            var chunkStartUs = 0L
            var currentOut: File? = null
            var muxerTrackIdx = -1
            var muxerStarted = false
            var wroteAnySample = false

            fun finishCurrentMuxer() {
                if (muxer != null) {
                    runCatching { if (muxerStarted) muxer?.stop() }
                    runCatching { muxer?.release() }
                    muxer = null
                    muxerStarted = false
                }
                val f = currentOut
                if (f != null && f.exists() && f.length() > 0L && wroteAnySample) {
                    outFiles.add(f)
                } else if (f != null) {
                    runCatching { f.delete() }
                }
                currentOut = null
                wroteAnySample = false
            }

            fun openNextMuxer(startTimeUs: Long) {
                val nextFile = File(workDir, "chunk_${UUID.randomUUID()}_${outFiles.size + 1}.m4a")
                val nextMuxer = MediaMuxer(nextFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                muxerTrackIdx = nextMuxer.addTrack(audioFormat)
                nextMuxer.start()
                muxer = nextMuxer
                muxerStarted = true
                currentOut = nextFile
                chunkStartUs = startTimeUs
                wroteAnySample = false
            }

            while (true) {
                val sampleSize = extractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break
                val sampleTimeUs = extractor.sampleTime.coerceAtLeast(0L)
                if (muxer == null) {
                    openNextMuxer(sampleTimeUs)
                } else if (sampleTimeUs - chunkStartUs >= targetDurationUs) {
                    finishCurrentMuxer()
                    openNextMuxer(sampleTimeUs)
                }
                bufferInfo.offset = 0
                bufferInfo.size = sampleSize
                bufferInfo.presentationTimeUs = (sampleTimeUs - chunkStartUs).coerceAtLeast(0L)
                val sampleFlags = extractor.sampleFlags
                var bufferFlags = 0
                if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    bufferFlags = bufferFlags or android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME
                }
                if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) {
                    bufferFlags = bufferFlags or android.media.MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
                }
                bufferInfo.flags = bufferFlags
                muxer?.writeSampleData(muxerTrackIdx, buffer, bufferInfo)
                wroteAnySample = true
                extractor.advance()
            }
            finishCurrentMuxer()
            outFiles
        } catch (_: Throwable) {
            runCatching { muxer?.release() }
            outFiles.forEach { runCatching { it.delete() } }
            emptyList()
        } finally {
            runCatching { extractor.release() }
        }
    }

    internal fun splitStreamingByFormat(
        sourceFile: File,
        ext: String,
        workDir: File,
        targetChunkBytes: Long
    ): List<File> {
        return when (ext) {
            "wav" -> splitWavStreaming(sourceFile, workDir, targetChunkBytes)
                .ifEmpty { splitRawStreaming(sourceFile, ext, workDir, targetChunkBytes) }
            "mp3", "aac" -> splitFrameSyncedStreaming(sourceFile, ext, workDir, targetChunkBytes)
                .ifEmpty { splitRawStreaming(sourceFile, ext, workDir, targetChunkBytes) }
            "ogg", "opus" -> splitOggStreaming(sourceFile, ext, workDir, targetChunkBytes)
                .ifEmpty { splitRawStreaming(sourceFile, ext, workDir, targetChunkBytes) }
            else -> splitRawStreaming(sourceFile, ext, workDir, targetChunkBytes)
        }
    }

    private fun splitWavStreaming(sourceFile: File, workDir: File, targetChunkBytes: Long): List<File> {
        val outFiles = mutableListOf<File>()
        try {
            FileInputStream(sourceFile).use { input ->
                val riffHeader = ByteArray(12)
                if (readFully(input, riffHeader) != 12) return emptyList()
                val riffId = String(riffHeader, 0, 4, Charsets.US_ASCII)
                val waveId = String(riffHeader, 8, 4, Charsets.US_ASCII)
                if (riffId != "RIFF" || waveId != "WAVE") return emptyList()

                var audioFormat = 1
                var numChannels = 1
                var sampleRate = 16000
                var bitsPerSample = 16
                var blockAlign = 2
                var dataChunkSize = -1L

                val chunkHdr = ByteArray(8)
                while (readFully(input, chunkHdr) == 8) {
                    val chunkId = String(chunkHdr, 0, 4, Charsets.US_ASCII)
                    val chunkSize = ByteBuffer.wrap(chunkHdr, 4, 4)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .int
                        .toLong() and 0xFFFFFFFFL
                    when (chunkId) {
                        "fmt " -> {
                            val fmtLen = chunkSize.coerceAtLeast(16L).coerceAtMost(64L).toInt()
                            val fmtBytes = ByteArray(fmtLen)
                            if (readFully(input, fmtBytes) < 16) return emptyList()
                            val bb = ByteBuffer.wrap(fmtBytes).order(ByteOrder.LITTLE_ENDIAN)
                            audioFormat = bb.short.toInt() and 0xFFFF
                            numChannels = bb.short.toInt() and 0xFFFF
                            sampleRate = bb.int
                            bb.int // byteRate
                            blockAlign = (bb.short.toInt() and 0xFFFF).coerceAtLeast(1)
                            bitsPerSample = bb.short.toInt() and 0xFFFF
                            val extraToSkip = (chunkSize - fmtLen).coerceAtLeast(0L) + (chunkSize and 1L)
                            skipFully(input, extraToSkip)
                        }
                        "data" -> {
                            dataChunkSize = chunkSize
                            break
                        }
                        else -> {
                            skipFully(input, chunkSize + (chunkSize and 1L))
                        }
                    }
                }
                if (dataChunkSize <= 0L) return emptyList()

                val safePayloadTarget = ((targetChunkBytes - 44L).coerceAtLeast(blockAlign.toLong()) / blockAlign) * blockAlign
                val buffer = ByteArray(STREAM_BUFFER_SIZE)
                var remainingData = dataChunkSize

                while (remainingData > 0L) {
                    val chunkPayloadTarget = minOf(safePayloadTarget, remainingData)
                    val outFile = File(workDir, "chunk_${UUID.randomUUID()}_${outFiles.size + 1}.wav")
                    var written = 0L
                    FileOutputStream(outFile).use { out ->
                        // Write placeholder 44-byte header, then patch exact sizes after streaming.
                        out.write(ByteArray(44))
                        while (written < chunkPayloadTarget) {
                            val toRead = minOf(buffer.size.toLong(), chunkPayloadTarget - written).toInt()
                            val read = input.read(buffer, 0, toRead)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                            written += read
                            remainingData -= read
                        }
                    }
                    if (written > 0L) {
                        java.io.RandomAccessFile(outFile, "rw").use { raf ->
                            raf.seek(0L)
                            raf.write(
                                buildWavHeader(
                                    dataSize = written,
                                    audioFormat = audioFormat,
                                    numChannels = numChannels,
                                    sampleRate = sampleRate,
                                    bitsPerSample = bitsPerSample,
                                    blockAlign = blockAlign
                                )
                            )
                        }
                        outFiles.add(outFile)
                    } else {
                        runCatching { outFile.delete() }
                        break
                    }
                }
            }
            return outFiles
        } catch (_: Throwable) {
            outFiles.forEach { runCatching { it.delete() } }
            return emptyList()
        }
    }

    private fun buildWavHeader(
        dataSize: Long,
        audioFormat: Int,
        numChannels: Int,
        sampleRate: Int,
        bitsPerSample: Int,
        blockAlign: Int
    ): ByteArray {
        val byteRate = sampleRate * blockAlign
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt((dataSize + 36L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(audioFormat.toShort())
        header.putShort(numChannels.toShort())
        header.putInt(sampleRate)
        header.putInt(byteRate)
        header.putShort(blockAlign.toShort())
        header.putShort(bitsPerSample.toShort())
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataSize.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        return header.array()
    }

    /**
     * Streams MP3/AAC files and cuts strictly at frame sync boundaries (0xFF + 0xE0 mask),
     * skipping any leading ID3v2 tag header so frames are never corrupted mid-frame.
     */
    private fun splitFrameSyncedStreaming(
        sourceFile: File,
        ext: String,
        workDir: File,
        targetChunkBytes: Long
    ): List<File> {
        val outFiles = mutableListOf<File>()
        try {
            val id3Size = detectId3v2Size(sourceFile)
            FileInputStream(sourceFile).use { input ->
                if (id3Size > 0L) {
                    skipFully(input, id3Size)
                }
                val buffer = ByteArray(STREAM_BUFFER_SIZE)
                var currentOut: FileOutputStream? = null
                var currentFile: File? = null
                var currentSize = 0L
                var prevByte = -1

                fun closeCurrent() {
                    runCatching { currentOut?.close() }
                    currentOut = null
                    val f = currentFile
                    if (f != null && f.exists() && f.length() > 0L) {
                        outFiles.add(f)
                    } else if (f != null) {
                        runCatching { f.delete() }
                    }
                    currentFile = null
                    currentSize = 0L
                }

                fun openNext() {
                    val f = File(workDir, "chunk_${UUID.randomUUID()}_${outFiles.size + 1}.$ext")
                    currentFile = f
                    currentOut = FileOutputStream(f)
                    currentSize = 0L
                }

                openNext()
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break

                    var offset = 0
                    while (offset < read) {
                        if (currentSize >= targetChunkBytes) {
                            var splitAt = -1
                            for (i in offset until read) {
                                val b = buffer[i].toInt() and 0xFF
                                if (prevByte == 0xFF && (b and 0xE0) == 0xE0) {
                                    // Flush right before the sync byte 0xFF if it lies inside this buffer
                                    splitAt = if (i > offset) i - 1 else offset
                                    break
                                }
                                prevByte = b
                            }
                            if (splitAt >= 0) {
                                val beforeCount = splitAt - offset
                                if (beforeCount > 0) {
                                    currentOut?.write(buffer, offset, beforeCount)
                                    currentSize += beforeCount
                                }
                                closeCurrent()
                                openNext()
                                val remain = read - splitAt
                                currentOut?.write(buffer, splitAt, remain)
                                currentSize += remain
                                prevByte = buffer[read - 1].toInt() and 0xFF
                                offset = read
                                break
                            }
                        }
                        val chunkLen = read - offset
                        currentOut?.write(buffer, offset, chunkLen)
                        currentSize += chunkLen
                        prevByte = buffer[read - 1].toInt() and 0xFF
                        offset = read
                    }
                }
                closeCurrent()
            }
            return outFiles
        } catch (_: Throwable) {
            outFiles.forEach { runCatching { it.delete() } }
            return emptyList()
        }
    }

    private fun detectId3v2Size(file: File): Long {
        if (file.length() < 10L) return 0L
        return runCatching {
            FileInputStream(file).use { input ->
                val header = ByteArray(10)
                if (readFully(input, header) != 10) return@use 0L
                if (header[0] == 'I'.code.toByte() && header[1] == 'D'.code.toByte() && header[2] == '3'.code.toByte()) {
                    val b6 = header[6].toInt() and 0x7F
                    val b7 = header[7].toInt() and 0x7F
                    val b8 = header[8].toInt() and 0x7F
                    val b9 = header[9].toInt() and 0x7F
                    val synchsafe = (b6 shl 21) or (b7 shl 14) or (b8 shl 7) or b9
                    val total = 10L + synchsafe
                    if (total < file.length()) total else 0L
                } else {
                    0L
                }
            }
        }.getOrDefault(0L)
    }

    /**
     * Streams OGG/Opus pages and cuts cleanly at "OggS" page boundaries, repeating the first
     * codec header pages (identification/comment headers) at the start of every split file.
     */
    private fun splitOggStreaming(
        sourceFile: File,
        ext: String,
        workDir: File,
        targetChunkBytes: Long
    ): List<File> {
        val outFiles = mutableListOf<File>()
        try {
            FileInputStream(sourceFile).use { input ->
                val headerPages = mutableListOf<ByteArray>()
                val pageHdr = ByteArray(27)
                var currentOut: FileOutputStream? = null
                var currentFile: File? = null
                var currentSize = 0L
                var pageIndex = 0

                fun closeCurrent() {
                    runCatching { currentOut?.close() }
                    currentOut = null
                    val f = currentFile
                    if (f != null && f.exists() && f.length() > 0L) {
                        outFiles.add(f)
                    } else if (f != null) {
                        runCatching { f.delete() }
                    }
                    currentFile = null
                    currentSize = 0L
                }

                fun openNext(prependHeaders: Boolean) {
                    val f = File(workDir, "chunk_${UUID.randomUUID()}_${outFiles.size + 1}.$ext")
                    currentFile = f
                    val out = FileOutputStream(f)
                    currentOut = out
                    currentSize = 0L
                    if (prependHeaders) {
                        headerPages.forEach { hp ->
                            out.write(hp)
                            currentSize += hp.size
                        }
                    }
                }

                openNext(prependHeaders = false)
                while (readFully(input, pageHdr) == 27) {
                    if (pageHdr[0] != 'O'.code.toByte() ||
                        pageHdr[1] != 'g'.code.toByte() ||
                        pageHdr[2] != 'g'.code.toByte() ||
                        pageHdr[3] != 'S'.code.toByte()
                    ) {
                        closeCurrent()
                        outFiles.forEach { runCatching { it.delete() } }
                        return emptyList()
                    }
                    val segmentsCount = pageHdr[26].toInt() and 0xFF
                    val segTable = ByteArray(segmentsCount)
                    if (readFully(input, segTable) != segmentsCount) break
                    var bodySize = 0
                    for (s in segTable) bodySize += s.toInt() and 0xFF
                    val body = ByteArray(bodySize)
                    if (readFully(input, body) != bodySize) break

                    if (pageIndex < 2 && bodySize <= 64 * 1024) {
                        val combined = ByteArray(27 + segmentsCount + bodySize)
                        System.arraycopy(pageHdr, 0, combined, 0, 27)
                        System.arraycopy(segTable, 0, combined, 27, segmentsCount)
                        System.arraycopy(body, 0, combined, 27 + segmentsCount, bodySize)
                        headerPages.add(combined)
                    }

                    val pageTotal = 27L + segmentsCount + bodySize
                    if (pageIndex >= 2 && currentSize >= targetChunkBytes) {
                        closeCurrent()
                        openNext(prependHeaders = true)
                    }
                    currentOut?.write(pageHdr)
                    currentOut?.write(segTable)
                    currentOut?.write(body)
                    currentSize += pageTotal
                    pageIndex++
                }
                closeCurrent()
            }
            return outFiles
        } catch (_: Throwable) {
            outFiles.forEach { runCatching { it.delete() } }
            return emptyList()
        }
    }

    private fun splitRawStreaming(
        sourceFile: File,
        ext: String,
        workDir: File,
        targetChunkBytes: Long
    ): List<File> {
        val outFiles = mutableListOf<File>()
        try {
            FileInputStream(sourceFile).use { input ->
                val buffer = ByteArray(STREAM_BUFFER_SIZE)
                while (true) {
                    val outFile = File(workDir, "chunk_${UUID.randomUUID()}_${outFiles.size + 1}.$ext")
                    var written = 0L
                    var eof = false
                    FileOutputStream(outFile).use { out ->
                        while (written < targetChunkBytes) {
                            val toRead = minOf(buffer.size.toLong(), targetChunkBytes - written).toInt()
                            val read = input.read(buffer, 0, toRead)
                            if (read <= 0) {
                                eof = true
                                break
                            }
                            out.write(buffer, 0, read)
                            written += read
                        }
                    }
                    if (written > 0L) {
                        outFiles.add(outFile)
                    } else {
                        runCatching { outFile.delete() }
                    }
                    if (eof) break
                }
            }
            return outFiles
        } catch (_: Throwable) {
            outFiles.forEach { runCatching { it.delete() } }
            return emptyList()
        }
    }

    private fun readFully(input: FileInputStream, target: ByteArray): Int {
        var total = 0
        while (total < target.size) {
            val read = input.read(target, total, target.size - total)
            if (read <= 0) break
            total += read
        }
        return total
    }

    private fun skipFully(input: FileInputStream, bytes: Long) {
        var remaining = bytes
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped <= 0L) {
                if (input.read() < 0) break
                remaining -= 1L
            } else {
                remaining -= skipped
            }
        }
    }
}
