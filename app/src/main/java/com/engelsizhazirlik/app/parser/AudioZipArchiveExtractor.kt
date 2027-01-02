package com.engelsizhazirlik.app.parser

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

enum class ZipEntryKind {
    AUDIO,
    TEXT,
    PDF,
    DOCX,
    EPUB
}

data class ExtractedArchiveItem(
    val file: File,
    val relativePath: String,
    val displayFileName: String,
    val extension: String,
    val kind: ZipEntryKind,
    val sectionHint: String?,
    val subjectHint: String?,
    val isAnswerKeyFile: Boolean
)

data class ExtractedZipBundle(
    val rootDir: File,
    val audioItems: List<ExtractedArchiveItem>,
    val documentItems: List<ExtractedArchiveItem>,
    val answerKeyTextItems: List<ExtractedArchiveItem>
) : AutoCloseable {
    override fun close() {
        runCatching { rootDir.deleteRecursively() }
    }
}

/**
 * Safely extracts audio and mixed exam ZIP archives into an app-private temporary directory.
 * - Strictly blocks Zip-Slip (path traversal) and enforces entry/size bounds.
 * - Sorts entries in natural numeric order (1.mp3, 2.mp3, ..., 10.mp3 instead of 1, 10, 2).
 * - Derives Turkish subject/section hints and answer-key markers from subfolder and file names.
 */
object AudioZipArchiveExtractor {

    private const val MAX_ENTRIES = 2000
    private const val MAX_TOTAL_BYTES = 1200L * 1024 * 1024
    private const val COPY_BUFFER_SIZE = 16 * 1024

    private val trLocale: Locale = Locale.forLanguageTag("tr-TR")
    private val answerKeyHintRegex = Regex(
        """(?i)(?<![\p{L}\d])(?:cevap\s*anahtar[ıi]|cevaplar|yan[ıi]tlar|answer\s*key)(?![\p{L}\d])"""
    )
    private val leadingTrackNumRegex = Regex("""^\d{1,4}[\s._\-–]+""")
    private val pureNumberStemRegex = Regex("""^\d{1,4}$""")
    private val tokenSplitRegex = Regex("""(\d+|\D+)""")
    private val testTokenRegex = Regex(
        """(?i)(?:kazan[ıi]m\s+testi|tarama\s+testi|değerlendirme\s+testi|test|deneme)\s*(\d+)?"""
    )

    private val asciiTurkishReplacements: List<Pair<Regex, String>> = listOf(
        Regex("""(?i)(?<![\p{L}])turkce(?![\p{L}])""") to "Türkçe",
        Regex("""(?i)(?<![\p{L}])kultur(?![\p{L}])""") to "Kültür",
        Regex("""(?i)(?<![\p{L}])kulturu(?![\p{L}])""") to "Kültürü",
        Regex("""(?i)(?<![\p{L}])inkilap(?![\p{L}])""") to "İnkılap",
        Regex("""(?i)(?<![\p{L}])ataturkculuk(?![\p{L}])""") to "Atatürkçülük",
        Regex("""(?i)(?<![\p{L}])unite(?![\p{L}])""") to "Ünite",
        Regex("""(?i)(?<![\p{L}])bolum(?![\p{L}])""") to "Bölüm",
        Regex("""(?i)(?<![\p{L}])bolumu(?![\p{L}])""") to "Bölümü",
        Regex("""(?i)(?<![\p{L}])kazanim(?![\p{L}])""") to "Kazanım",
        Regex("""(?i)(?<![\p{L}])degerlendirme(?![\p{L}])""") to "Değerlendirme",
        Regex("""(?i)(?<![\p{L}])anahtari(?![\p{L}])""") to "Anahtarı",
        Regex("""(?i)(?<![\p{L}])sayisal(?![\p{L}])""") to "Sayısal",
        Regex("""(?i)(?<![\p{L}])sozel(?![\p{L}])""") to "Sözel",
        Regex("""(?i)(?<![\p{L}])vatandaslik(?![\p{L}])""") to "Vatandaşlık",
        Regex("""(?i)(?<![\p{L}])cografya(?![\p{L}])""") to "Coğrafya",
        Regex("""(?i)(?<![\p{L}])ingilizce(?![\p{L}])""") to "İngilizce",
        Regex("""(?i)(?<![\p{L}])guncel(?![\p{L}])""") to "Güncel",
        Regex("""(?i)(?<![\p{L}])egitim(?![\p{L}])""") to "Eğitim",
        Regex("""(?i)(?<![\p{L}])ogretim(?![\p{L}])""") to "Öğretim",
        Regex("""(?i)(?<![\p{L}])matematik(?![\p{L}])""") to "Matematik",
        Regex("""(?i)(?<![\p{L}])tarihi(?![\p{L}])""") to "Tarihi",
        Regex("""(?i)(?<![\p{L}])bilgisi(?![\p{L}])""") to "Bilgisi",
        Regex("""(?i)(?<![\p{L}])bilimleri(?![\p{L}])""") to "Bilimleri",
        Regex("""(?i)(?<![\p{L}])dilbilgisi(?![\p{L}])""") to "Dilbilgisi",
        Regex("""(?i)(?<![\p{L}])testi(?![\p{L}])""") to "Testi",
        Regex("""(?i)(?<![\p{L}])dili(?![\p{L}])""") to "Dili",
        Regex("""(?i)(?<![\p{L}])edebiyati(?![\p{L}])""") to "Edebiyatı",
        Regex("""(?i)(?<![\p{L}])turk(?![\p{L}])""") to "Türk"
    )

    private val subjectKeywords: List<Pair<Regex, String>> = listOf(
        Regex("""(?i)(?<![\p{L}])T\.?\s*C\.?\s*İnkılap\s+Tarihi(?:\s+ve\s+Atatürkçülük)?(?![\p{L}])""") to "T.C. İnkılap Tarihi ve Atatürkçülük",
        Regex("""(?i)(?<![\p{L}])Din\s+Kültürü(?:\s+ve\s+Ahlak\s+Bilgisi)?(?![\p{L}])""") to "Din Kültürü ve Ahlak Bilgisi",
        Regex("""(?i)(?<![\p{L}])Genel\s+Yetenek(?![\p{L}])""") to "Genel Yetenek",
        Regex("""(?i)(?<![\p{L}])Genel\s+Kültür(?![\p{L}])""") to "Genel Kültür",
        Regex("""(?i)(?<![\p{L}])Temel\s+Matematik(?![\p{L}])""") to "Temel Matematik",
        Regex("""(?i)(?<![\p{L}])Sosyal\s+Bilimler(?![\p{L}])""") to "Sosyal Bilimler",
        Regex("""(?i)(?<![\p{L}])Fen\s+Bilimleri(?![\p{L}])""") to "Fen Bilimleri",
        Regex("""(?i)(?<![\p{L}])Sayısal(?:\s+Bölüm)?(?![\p{L}])""") to "Sayısal Bölüm",
        Regex("""(?i)(?<![\p{L}])Sözel(?:\s+Bölüm)?(?![\p{L}])""") to "Sözel Bölüm",
        Regex("""(?i)(?<![\p{L}])Yabancı\s+Dil(?![\p{L}])""") to "Yabancı Dil",
        Regex("""(?i)(?<![\p{L}])Türkçe(?![\p{L}])""") to "Türkçe",
        Regex("""(?i)(?<![\p{L}])Matematik(?![\p{L}])""") to "Matematik",
        Regex("""(?i)(?<![\p{L}])Geometri(?![\p{L}])""") to "Geometri",
        Regex("""(?i)(?<![\p{L}])Tarih(?![\p{L}])""") to "Tarih",
        Regex("""(?i)(?<![\p{L}])Coğrafya(?![\p{L}])""") to "Coğrafya",
        Regex("""(?i)(?<![\p{L}])Vatandaşlık(?![\p{L}])""") to "Vatandaşlık",
        Regex("""(?i)(?<![\p{L}])Fizik(?![\p{L}])""") to "Fizik",
        Regex("""(?i)(?<![\p{L}])Kimya(?![\p{L}])""") to "Kimya",
        Regex("""(?i)(?<![\p{L}])Biyoloji(?![\p{L}])""") to "Biyoloji",
        Regex("""(?i)(?<![\p{L}])Felsefe(?![\p{L}])""") to "Felsefe",
        Regex("""(?i)(?<![\p{L}])İngilizce(?![\p{L}])""") to "İngilizce",
        Regex("""(?i)(?<![\p{L}])Edebiyat(?![\p{L}])""") to "Türk Dili ve Edebiyatı"
    )

    val naturalPathComparator: Comparator<String> = Comparator { a, b ->
        val segsA = a.replace('\\', '/').trim('/').split('/')
        val segsB = b.replace('\\', '/').trim('/').split('/')
        val common = minOf(segsA.size, segsB.size)
        for (i in 0 until common) {
            val cmp = compareNaturalSegment(segsA[i], segsB[i])
            if (cmp != 0) return@Comparator cmp
        }
        segsA.size.compareTo(segsB.size)
    }

    fun sortPathsNaturally(paths: List<String>): List<String> = paths.sortedWith(naturalPathComparator)

    fun extract(zipFile: File, tempParentDir: File): ExtractedZipBundle {
        if (!zipFile.exists() || zipFile.length() == 0L) {
            throw EmptyDocumentException()
        }
        val destDir = File(tempParentDir, "zip_${UUID.randomUUID()}").apply { mkdirs() }
        val canonicalDestPrefix = destDir.canonicalPath.let {
            if (it.endsWith(File.separator)) it else "$it${File.separator}"
        }

        val audioItems = mutableListOf<ExtractedArchiveItem>()
        val documentItems = mutableListOf<ExtractedArchiveItem>()
        val answerKeyTextItems = mutableListOf<ExtractedArchiveItem>()
        val buffer = ByteArray(COPY_BUFFER_SIZE)
        var entryCount = 0
        var totalExtractedBytes = 0L

        try {
            FileInputStream(zipFile).use { fis ->
                ZipInputStream(fis).use { zis ->
                    var entry: ZipEntry? = zis.nextEntry
                    while (entry != null) {
                        val rawName = entry.name
                        if (rawName.contains('\u0000')) {
                            throw ZipSlipSecurityException()
                        }
                        val normalizedName = rawName.replace('\\', '/')
                        if (isPathTraversalAttempt(normalizedName)) {
                            throw ZipSlipSecurityException()
                        }

                        if (!isIgnoredMetadataEntry(normalizedName)) {
                            entryCount++
                            if (entryCount > MAX_ENTRIES) {
                                throw CorruptDocumentException("ZIP arşivi çok fazla dosya içeriyor.")
                            }

                            val relativeClean = normalizedName.trimStart('/')
                            val targetFile = File(destDir, relativeClean)
                            val targetCanonical = targetFile.canonicalPath
                            if (!targetCanonical.startsWith(canonicalDestPrefix) && targetCanonical != destDir.canonicalPath) {
                                throw ZipSlipSecurityException()
                            }

                            if (entry.isDirectory) {
                                targetFile.mkdirs()
                            } else {
                                targetFile.parentFile?.mkdirs()
                                var entryBytes = 0L
                                FileOutputStream(targetFile).use { out ->
                                    while (true) {
                                        val read = zis.read(buffer)
                                        if (read <= 0) break
                                        totalExtractedBytes += read
                                        entryBytes += read
                                        if (totalExtractedBytes > MAX_TOTAL_BYTES) {
                                            throw CorruptDocumentException("ZIP arşivi izin verilen boyut sınırını aşıyor.")
                                        }
                                        out.write(buffer, 0, read)
                                    }
                                }

                                if (entryBytes > 0L) {
                                    val fileName = relativeClean.substringAfterLast('/')
                                    val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
                                    val kind = classifyExtension(ext)
                                    if (kind != null) {
                                        val hints = deriveHints(relativeClean, fileName)
                                        val item = ExtractedArchiveItem(
                                            file = targetFile,
                                            relativePath = relativeClean,
                                            displayFileName = fileName,
                                            extension = ext,
                                            kind = kind,
                                            sectionHint = hints.sectionHint,
                                            subjectHint = hints.subjectHint,
                                            isAnswerKeyFile = hints.isAnswerKeyFile
                                        )
                                        when {
                                            kind == ZipEntryKind.AUDIO -> audioItems.add(item)
                                            kind == ZipEntryKind.TEXT && item.isAnswerKeyFile -> answerKeyTextItems.add(item)
                                            else -> documentItems.add(item)
                                        }
                                    } else {
                                        runCatching { targetFile.delete() }
                                    }
                                } else {
                                    runCatching { targetFile.delete() }
                                }
                            }
                        }

                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }
        } catch (e: DocumentImportException) {
            runCatching { destDir.deleteRecursively() }
            throw e
        } catch (e: Exception) {
            runCatching { destDir.deleteRecursively() }
            throw CorruptDocumentException(cause = e)
        }

        val sortedAudio = audioItems.sortedWith(compareBy(naturalPathComparator) { it.relativePath })
        val sortedDocs = documentItems.sortedWith(compareBy(naturalPathComparator) { it.relativePath })
        val sortedKeys = answerKeyTextItems.sortedWith(compareBy(naturalPathComparator) { it.relativePath })

        if (sortedAudio.isEmpty() && sortedDocs.isEmpty() && sortedKeys.isEmpty()) {
            runCatching { destDir.deleteRecursively() }
            throw EmptyDocumentException()
        }

        return ExtractedZipBundle(
            rootDir = destDir,
            audioItems = sortedAudio,
            documentItems = sortedDocs,
            answerKeyTextItems = sortedKeys
        )
    }

    private fun isPathTraversalAttempt(normalizedName: String): Boolean {
        if (normalizedName.startsWith("/") || Regex("""^[A-Za-z]:""").containsMatchIn(normalizedName)) {
            return true
        }
        val segments = normalizedName.split('/')
        var depth = 0
        for (seg in segments) {
            when (seg) {
                "", "." -> Unit
                ".." -> {
                    depth--
                    if (depth < 0) return true
                }
                else -> depth++
            }
        }
        return false
    }

    private fun isIgnoredMetadataEntry(normalizedPath: String): Boolean {
        val segments = normalizedPath.trimStart('/').split('/')
        if (segments.any { it.equals("__MACOSX", ignoreCase = true) }) return true
        val fileName = segments.lastOrNull().orEmpty()
        return fileName.equals(".DS_Store", ignoreCase = true) ||
            fileName.equals("Thumbs.db", ignoreCase = true) ||
            fileName.startsWith("._")
    }

    private fun classifyExtension(ext: String): ZipEntryKind? = when {
        UriImportCopier.isAudioExtension(ext) -> ZipEntryKind.AUDIO
        ext == "txt" -> ZipEntryKind.TEXT
        ext == "pdf" -> ZipEntryKind.PDF
        ext == "docx" -> ZipEntryKind.DOCX
        ext == "epub" -> ZipEntryKind.EPUB
        else -> null
    }

    private data class PathHints(
        val sectionHint: String?,
        val subjectHint: String?,
        val isAnswerKeyFile: Boolean
    )

    private fun deriveHints(relativePath: String, fileName: String): PathHints {
        val dirParts = relativePath.replace('\\', '/')
            .split('/')
            .dropLast(1)
            .filter { it.isNotBlank() && it != "." }
        val fileStemRaw = fileName.substringBeforeLast('.', fileName)

        val cleanedDirs = dirParts.map { cleanReadableSegment(it) }.filter { it.isNotBlank() }
        val cleanedFile = cleanReadableSegment(fileStemRaw)
        val normalizedFull = (cleanedDirs + cleanedFile).joinToString(" ")

        val isKey = answerKeyHintRegex.containsMatchIn(normalizedFull)
        if (isKey) {
            val subjectInKey = detectSubjectHint(cleanedDirs) ?: detectSubjectHint(listOf(cleanedFile))
            return PathHints(
                sectionHint = "Cevap Anahtarı",
                subjectHint = subjectInKey,
                isAnswerKeyFile = true
            )
        }

        val folderSubject = detectSubjectHint(cleanedDirs.reversed())
        val fileSubject = detectSubjectHint(listOf(cleanedFile))
        val subjectHint = fileSubject ?: folderSubject

        val fileWithoutLeadingNum = cleanedFile.replace(leadingTrackNumRegex, "").trim()
        val isPureTrackNumber = pureNumberStemRegex.matches(cleanedFile.trim()) ||
            fileWithoutLeadingNum.isEmpty() ||
            pureNumberStemRegex.matches(fileWithoutLeadingNum)

        val humanizedFile = humanizeTestNumbers(fileWithoutLeadingNum)
        val lastFolder = cleanedDirs.lastOrNull()?.replace(leadingTrackNumRegex, "")?.trim()

        val sectionHint = when {
            !isPureTrackNumber && humanizedFile.isNotBlank() -> {
                val exactFolderSubject = lastFolder?.let { TurkishExamCatalog.matchSubjectHeading(it) }
                if (exactFolderSubject != null &&
                    !humanizedFile.contains(exactFolderSubject, ignoreCase = true) &&
                    !humanizedFile.equals(subjectHint, ignoreCase = true)
                ) {
                    "$exactFolderSubject - $humanizedFile"
                } else {
                    humanizedFile
                }
            }
            subjectHint != null -> subjectHint
            !lastFolder.isNullOrBlank() -> humanizeTestNumbers(lastFolder)
            else -> null
        }

        return PathHints(
            sectionHint = sectionHint?.takeIf { it.isNotBlank() },
            subjectHint = subjectHint,
            isAnswerKeyFile = false
        )
    }

    private fun cleanReadableSegment(raw: String): String {
        var text = raw
            .replace('_', ' ')
            .replace('-', ' ')
            .replace(Regex("""\s+"""), " ")
            .trim()
        for ((regex, replacement) in asciiTurkishReplacements) {
            text = regex.replace(text, replacement)
        }
        return text
    }

    private fun humanizeTestNumbers(raw: String): String {
        return testTokenRegex.replace(raw) { match ->
            val whole = match.value.trim()
            val num = match.groupValues[1]
            if (num.isNotEmpty() && !whole.contains(" $num")) {
                whole.removeSuffix(num).trimEnd() + " $num"
            } else {
                whole
            }
        }.replace(Regex("""\s+"""), " ").trim()
    }

    private fun detectSubjectHint(candidates: List<String>): String? {
        for (candidate in candidates) {
            TurkishExamCatalog.matchSubjectHeading(candidate)?.let { return it }
            for ((regex, canonical) in subjectKeywords) {
                if (regex.containsMatchIn(candidate)) {
                    return canonical
                }
            }
        }
        return null
    }

    private fun compareNaturalSegment(a: String, b: String): Int {
        val tokensA = tokenSplitRegex.findAll(a).map { it.value }.toList()
        val tokensB = tokenSplitRegex.findAll(b).map { it.value }.toList()
        val count = minOf(tokensA.size, tokensB.size)
        for (i in 0 until count) {
            val ta = tokensA[i]
            val tb = tokensB[i]
            val isNumA = ta.firstOrNull()?.isDigit() == true
            val isNumB = tb.firstOrNull()?.isDigit() == true
            if (isNumA && isNumB) {
                val strippedA = ta.trimStart('0').ifEmpty { "0" }
                val strippedB = tb.trimStart('0').ifEmpty { "0" }
                val lenCmp = strippedA.length.compareTo(strippedB.length)
                if (lenCmp != 0) return lenCmp
                val valCmp = strippedA.compareTo(strippedB)
                if (valCmp != 0) return valCmp
                val rawLenCmp = ta.length.compareTo(tb.length)
                if (rawLenCmp != 0) return rawLenCmp
            } else {
                val strCmp = ta.lowercase(trLocale).compareTo(tb.lowercase(trLocale))
                if (strCmp != 0) return strCmp
            }
        }
        return tokensA.size.compareTo(tokensB.size)
    }
}
