package com.engelsizhazirlik.app.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.engelsizhazirlik.app.R
import com.engelsizhazirlik.app.data.local.DatabaseTransactionsDao
import com.engelsizhazirlik.app.data.preferences.UserPreferencesRepository
import com.engelsizhazirlik.app.data.remote.llm.LlmError
import com.engelsizhazirlik.app.data.remote.llm.LlmRouter
import com.engelsizhazirlik.app.domain.model.ImportSectionSummary
import com.engelsizhazirlik.app.domain.model.ImportSummaryReport
import com.engelsizhazirlik.app.domain.model.SectionType
import com.engelsizhazirlik.app.parser.AudioZipArchiveExtractor
import com.engelsizhazirlik.app.parser.BookStructureParser
import com.engelsizhazirlik.app.parser.DocxExtractor
import com.engelsizhazirlik.app.parser.EpubExtractor
import com.engelsizhazirlik.app.parser.ExtractedArchiveItem
import com.engelsizhazirlik.app.parser.ExtractedDocumentPage
import com.engelsizhazirlik.app.parser.PdfColumnExtractor
import com.engelsizhazirlik.app.parser.TurkishErrorMapper
import com.engelsizhazirlik.app.parser.TxtExtractor
import com.engelsizhazirlik.app.parser.UriImportCopier
import com.engelsizhazirlik.app.parser.ZipEntryKind
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale

/**
 * Background book importer supporting 200-500 page PDF/DOCX/EPUB/TXT files, audio test books
 * (MP3/M4A/WAV/OGG/AAC/OPUS), and safe ZIP archives reliably on Android 14/15 using
 * FOREGROUND_SERVICE_TYPE_DATA_SYNC, chunked multimodal LLM parsing, smart offline ML Kit OCR,
 * and an accessible ImportSummaryReport.
 */
@HiltWorker
class BookImportWorker @AssistedInject constructor(
    @Assisted private val appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val pdfColumnExtractor: PdfColumnExtractor,
    private val transactionsDao: DatabaseTransactionsDao,
    private val preferencesRepository: UserPreferencesRepository,
    private val llmRouter: LlmRouter
) : CoroutineWorker(appContext, workerParams) {

    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    override suspend fun doWork(): Result {
        val filePath = inputData.getString(KEY_FILE_PATH)
            ?: return failure(appContext.getString(R.string.import_error_path_missing))
        val displayName = inputData.getString(KEY_DISPLAY_NAME)
            ?: appContext.getString(R.string.import_default_book_title)
        val extension = inputData.getString(KEY_EXTENSION)?.lowercase(Locale.ROOT) ?: "pdf"

        val sourceFile = File(filePath)
        if (!sourceFile.exists() || sourceFile.length() == 0L) {
            return failure(appContext.getString(R.string.import_error_empty_file))
        }

        ensureNotificationChannel()
        runCatching { setForeground(createForegroundInfo(progressPercent = 0, currentPage = 0, customText = null)) }

        val tempAudioWorkDir = File(appContext.filesDir, "audio_tmp_${System.nanoTime()}").apply { mkdirs() }

        return try {
            val figuresDir = File(appContext.filesDir, "figures").apply { mkdirs() }

            if (UriImportCopier.isAudioExtension(extension)) {
                val track = LlmRouter.AudioTrackImportInput(
                    file = sourceFile,
                    displayFileName = "$displayName.$extension",
                    extension = extension,
                    sectionHint = displayName,
                    subjectHint = null,
                    isAnswerKeyFile = false
                )
                return importAudioTracksAndSave(
                    title = displayName,
                    sourceFormat = extension.uppercase(Locale.ROOT),
                    tracks = listOf(track),
                    companionPages = emptyList(),
                    companionAnswerKeyText = "",
                    tempAudioWorkDir = tempAudioWorkDir
                )
            }

            if (extension == "zip") {
                return AudioZipArchiveExtractor.extract(sourceFile, tempAudioWorkDir).use { bundle ->
                    val companionPages = extractDocumentItems(bundle.documentItems, figuresDir)
                    val companionKeysText = bundle.answerKeyTextItems.joinToString("\n") { item ->
                        runCatching { TxtExtractor.extract(item.file) }.getOrDefault("")
                    }.trim()

                    if (bundle.audioItems.isNotEmpty()) {
                        val tracks = bundle.audioItems.map { item ->
                            LlmRouter.AudioTrackImportInput(
                                file = item.file,
                                displayFileName = item.displayFileName,
                                extension = item.extension,
                                sectionHint = item.sectionHint,
                                subjectHint = item.subjectHint,
                                isAnswerKeyFile = item.isAnswerKeyFile
                            )
                        }
                        val audioResult = importAudioTracksAndSave(
                            title = displayName,
                            sourceFormat = "ZIP",
                            tracks = tracks,
                            companionPages = companionPages,
                            companionAnswerKeyText = companionKeysText,
                            tempAudioWorkDir = tempAudioWorkDir
                        )
                        // If audio requires API key / failed but ZIP holds valid companion documents, still notify cleanly
                        audioResult
                    } else {
                        val combinedPages = buildList {
                            addAll(companionPages)
                            if (companionKeysText.isNotBlank()) {
                                add(ExtractedDocumentPage(companionPages.size + 1, "CEVAP ANAHTARI\n$companionKeysText"))
                            }
                        }
                        importExtractedDocumentPages(
                            displayName = displayName,
                            extension = "zip",
                            sourcePdfFile = bundle.documentItems.firstOrNull { it.kind == ZipEntryKind.PDF }?.file,
                            pages = combinedPages,
                            totalAudioFilesListened = 0
                        )
                    }
                }
            }

            val pages: List<ExtractedDocumentPage> = when (extension) {
                "pdf" -> pdfColumnExtractor.extractPages(sourceFile, figuresDir) { current, total ->
                    val pct = if (total == 0) 10 else ((current * 55) / total).coerceIn(1, 55)
                    setProgress(
                        workDataOf(
                            PROGRESS_PERCENT to pct,
                            PROGRESS_PAGE to current,
                            PROGRESS_TOTAL_PAGES to total
                        )
                    )
                    runCatching { setForeground(createForegroundInfo(pct, current, customText = null)) }
                }
                "docx" -> {
                    setProgress(workDataOf(PROGRESS_PERCENT to 35, PROGRESS_PAGE to 1))
                    DocxExtractor.extract(sourceFile, figuresDir)
                }
                "epub" -> {
                    setProgress(workDataOf(PROGRESS_PERCENT to 35, PROGRESS_PAGE to 1))
                    EpubExtractor.extract(sourceFile, figuresDir)
                }
                "txt" -> {
                    setProgress(workDataOf(PROGRESS_PERCENT to 35, PROGRESS_PAGE to 1))
                    val raw = TxtExtractor.extract(sourceFile)
                    listOf(ExtractedDocumentPage(pageNumber = 1, text = raw))
                }
                else -> return failure(appContext.getString(R.string.library_unsupported_format))
            }

            importExtractedDocumentPages(
                displayName = displayName,
                extension = extension,
                sourcePdfFile = if (extension == "pdf") sourceFile else null,
                pages = pages,
                totalAudioFilesListened = 0
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure(TurkishErrorMapper.toTurkishMessage(appContext, e))
        } finally {
            runCatching { tempAudioWorkDir.deleteRecursively() }
            runCatching { sourceFile.delete() }
        }
    }

    private suspend fun extractDocumentItems(
        items: List<ExtractedArchiveItem>,
        figuresDir: File
    ): List<ExtractedDocumentPage> {
        val collected = mutableListOf<ExtractedDocumentPage>()
        var pageOffset = 0
        for (item in items) {
            val extracted = when (item.kind) {
                ZipEntryKind.PDF -> pdfColumnExtractor.extractPages(item.file, figuresDir)
                ZipEntryKind.DOCX -> DocxExtractor.extract(item.file, figuresDir)
                ZipEntryKind.EPUB -> EpubExtractor.extract(item.file, figuresDir)
                ZipEntryKind.TEXT -> listOf(ExtractedDocumentPage(1, TxtExtractor.extract(item.file)))
                ZipEntryKind.AUDIO -> emptyList()
            }
            extracted.forEach { p ->
                pageOffset++
                collected.add(p.copy(pageNumber = pageOffset))
            }
        }
        return collected
    }

    private suspend fun importAudioTracksAndSave(
        title: String,
        sourceFormat: String,
        tracks: List<LlmRouter.AudioTrackImportInput>,
        companionPages: List<ExtractedDocumentPage>,
        companionAnswerKeyText: String,
        tempAudioWorkDir: File
    ): Result {
        val settings = preferencesRepository.getSettingsOnce()
        val outcomeResult = llmRouter.parseAudioTracksInChunks(
            title = title,
            sourceFormat = sourceFormat,
            tracks = tracks,
            companionPages = companionPages,
            companionAnswerKeyText = companionAnswerKeyText,
            mathStyle = settings.mathSpeechStyle,
            highlightNegativeStem = settings.negativeStemHighlightEnabled,
            tempWorkDir = tempAudioWorkDir
        ) { oneBasedIdx, totalTracks, fileName, pct ->
            val statusText = "$totalTracks ses dosyasından ${formatTurkishOrdinalSuffix(oneBasedIdx)} dinleniyor: $fileName (%$pct)"
            setProgress(
                workDataOf(
                    PROGRESS_PERCENT to pct,
                    PROGRESS_PAGE to oneBasedIdx,
                    PROGRESS_TOTAL_PAGES to totalTracks,
                    PROGRESS_STATUS_TEXT to statusText
                )
            )
            runCatching { setForeground(createForegroundInfo(pct, oneBasedIdx, customText = statusText)) }
        }

        val outcome = outcomeResult.getOrElse { err ->
            val msg = if (err is LlmError) err.turkishMessage else TurkishErrorMapper.toTurkishMessage(appContext, err)
            return failure(msg)
        }

        val parsed = outcome.parsedBook
        if (parsed.sections.isEmpty() && parsed.questions.isEmpty()) {
            return failure(outcome.warningTurkish ?: appContext.getString(R.string.import_error_unparsable))
        }

        return saveAndBuildSuccessResult(
            parsed = parsed,
            totalPagesScanned = companionPages.size,
            ocrPagesCount = companionPages.count { it.usedOcr },
            totalAudioFilesListened = tracks.size,
            methodUsed = outcome.methodUsedLabel,
            warningMessage = outcome.warningTurkish
        )
    }

    private suspend fun importExtractedDocumentPages(
        displayName: String,
        extension: String,
        sourcePdfFile: File?,
        pages: List<ExtractedDocumentPage>,
        totalAudioFilesListened: Int
    ): Result {
        if (pages.isEmpty() || pages.all { it.text.isBlank() && it.figurePaths.isEmpty() }) {
            return failure(appContext.getString(R.string.import_error_empty_file))
        }

        setProgress(workDataOf(PROGRESS_PERCENT to 60, PROGRESS_PAGE to pages.size))
        runCatching { setForeground(createForegroundInfo(60, pages.size, customText = null)) }

        val settings = preferencesRepository.getSettingsOnce()
        val ocrPagesCount = pages.count { it.usedOcr }
        val parsed: com.engelsizhazirlik.app.parser.ParsedBookResult
        val methodUsed: String
        val warningMessage: String?

        if (llmRouter.hasConfiguredKey()) {
            val llmOutcome = llmRouter.parseBookInChunks(
                title = displayName,
                sourceFormat = extension,
                sourcePdfFile = sourcePdfFile,
                pages = pages,
                mathStyle = settings.mathSpeechStyle,
                highlightNegativeStem = settings.negativeStemHighlightEnabled
            ) { chunkIdx, totalChunks, lastPage ->
                val pct = 60 + (((chunkIdx) * 35) / totalChunks.coerceAtLeast(1))
                setProgress(
                    workDataOf(
                        PROGRESS_PERCENT to pct.coerceAtMost(95),
                        PROGRESS_PAGE to lastPage,
                        PROGRESS_TOTAL_PAGES to pages.size
                    )
                )
                runCatching { setForeground(createForegroundInfo(pct.coerceAtMost(95), lastPage, customText = null)) }
            }
            parsed = llmOutcome.parsedBook
            methodUsed = llmOutcome.methodUsedLabel
            warningMessage = llmOutcome.warningTurkish
        } else {
            parsed = BookStructureParser.parse(
                title = displayName,
                sourceFormat = extension,
                pages = pages,
                mathStyle = settings.mathSpeechStyle,
                highlightNegativeStem = settings.negativeStemHighlightEnabled
            )
            methodUsed = if (ocrPagesCount > 0) {
                appContext.getString(R.string.import_method_local_with_ocr, ocrPagesCount)
            } else {
                appContext.getString(R.string.import_method_local)
            }
            warningMessage = null
        }

        if (parsed.sections.isEmpty() && parsed.questions.isEmpty()) {
            return failure(
                warningMessage ?: appContext.getString(R.string.import_error_unparsable)
            )
        }

        return saveAndBuildSuccessResult(
            parsed = parsed,
            totalPagesScanned = pages.size,
            ocrPagesCount = ocrPagesCount,
            totalAudioFilesListened = totalAudioFilesListened,
            methodUsed = methodUsed,
            warningMessage = warningMessage
        )
    }

    private suspend fun saveAndBuildSuccessResult(
        parsed: com.engelsizhazirlik.app.parser.ParsedBookResult,
        totalPagesScanned: Int,
        ocrPagesCount: Int,
        totalAudioFilesListened: Int,
        methodUsed: String,
        warningMessage: String?
    ): Result {
        transactionsDao.importParsedBookAtomically(
            book = parsed.book,
            sections = parsed.sections,
            questions = parsed.questions
        )

        val sectionSummaries = parsed.sections
            .filter { it.type == SectionType.TEST.name || it.type == SectionType.EXAM.name || it.type == SectionType.STUDY_NOTE.name }
            .map { sec ->
                ImportSectionSummary(
                    title = sec.title,
                    type = sec.type,
                    questionCount = sec.questionCount
                )
            }
        val matchedKeysCount = parsed.questions.count { it.correctOptionIndex != null }
        val answerKeyStatus = when {
            parsed.questions.isEmpty() -> appContext.getString(R.string.import_report_key_not_applicable)
            matchedKeysCount == parsed.questions.size -> appContext.getString(R.string.import_report_key_full, matchedKeysCount)
            matchedKeysCount > 0 -> appContext.getString(R.string.import_report_key_partial, matchedKeysCount, parsed.questions.size)
            else -> appContext.getString(R.string.import_report_key_missing)
        }

        val report = ImportSummaryReport(
            bookId = parsed.book.id,
            bookTitle = parsed.book.title,
            totalPagesScanned = totalPagesScanned,
            ocrPagesCount = ocrPagesCount,
            methodUsed = methodUsed,
            sections = sectionSummaries,
            totalQuestions = parsed.questions.size,
            answerKeyStatus = answerKeyStatus,
            warningMessage = warningMessage,
            totalAudioFilesListened = totalAudioFilesListened
        )

        val reportsDir = File(appContext.filesDir, "import_reports").apply { mkdirs() }
        val reportFile = File(reportsDir, "${parsed.book.id}.json")
        runCatching { reportFile.writeText(json.encodeToString(report)) }

        setProgress(workDataOf(PROGRESS_PERCENT to 100, PROGRESS_PAGE to maxOf(totalPagesScanned, totalAudioFilesListened)))
        return Result.success(
            workDataOf(
                OUTPUT_BOOK_ID to parsed.book.id,
                OUTPUT_BOOK_TITLE to parsed.book.title,
                OUTPUT_QUESTION_COUNT to parsed.questions.size,
                OUTPUT_REPORT_PATH to reportFile.absolutePath,
                OUTPUT_WARNING to (warningMessage ?: "")
            )
        )
    }

    private fun failure(message: String): Result = Result.failure(
        workDataOf(OUTPUT_ERROR to message)
    )

    private fun createForegroundInfo(progressPercent: Int, currentPage: Int, customText: String?): ForegroundInfo {
        val title = appContext.getString(R.string.notification_import_title)
        val text = customText ?: appContext.getString(R.string.notification_import_text, progressPercent, currentPage)
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progressPercent.coerceIn(0, 100), false)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureNotificationChannel() {
        val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                appContext.getString(R.string.notification_channel_import),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = appContext.getString(R.string.notification_channel_import_desc)
            }
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val KEY_FILE_PATH = "file_path"
        const val KEY_DISPLAY_NAME = "display_name"
        const val KEY_EXTENSION = "extension"
        const val PROGRESS_PERCENT = "progress_percent"
        const val PROGRESS_PAGE = "progress_page"
        const val PROGRESS_TOTAL_PAGES = "progress_total_pages"
        const val PROGRESS_STATUS_TEXT = "progress_status_text"
        const val OUTPUT_BOOK_ID = "output_book_id"
        const val OUTPUT_BOOK_TITLE = "output_book_title"
        const val OUTPUT_QUESTION_COUNT = "output_question_count"
        const val OUTPUT_REPORT_PATH = "output_report_path"
        const val OUTPUT_WARNING = "output_warning"
        const val OUTPUT_ERROR = "output_error"
        const val WORK_NAME = "engelsiz_book_import"
        private const val CHANNEL_ID = "book_import_channel"
        private const val NOTIFICATION_ID = 4102

        internal fun formatTurkishOrdinalSuffix(n: Int): String {
            val mod10 = n % 10
            val suffix = when {
                mod10 in setOf(1, 2, 5, 7, 8) -> "si"
                mod10 in setOf(3, 4) -> "sü"
                mod10 == 6 -> "sı"
                mod10 == 9 -> "su"
                n % 100 in setOf(10, 30) -> "su"
                n % 100 in setOf(20, 50, 70, 80) -> "si"
                n % 100 in setOf(40, 60, 90) -> "sı"
                else -> "si"
            }
            return "$n.$suffix"
        }
    }
}
