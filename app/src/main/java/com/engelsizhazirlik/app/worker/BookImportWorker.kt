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
import com.engelsizhazirlik.app.data.remote.llm.LlmRouter
import com.engelsizhazirlik.app.domain.model.ImportSectionSummary
import com.engelsizhazirlik.app.domain.model.ImportSummaryReport
import com.engelsizhazirlik.app.domain.model.SectionType
import com.engelsizhazirlik.app.parser.BookStructureParser
import com.engelsizhazirlik.app.parser.DocxExtractor
import com.engelsizhazirlik.app.parser.EpubExtractor
import com.engelsizhazirlik.app.parser.ExtractedDocumentPage
import com.engelsizhazirlik.app.parser.PdfColumnExtractor
import com.engelsizhazirlik.app.parser.TurkishErrorMapper
import com.engelsizhazirlik.app.parser.TxtExtractor
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale

/**
 * Background book importer supporting 200-500 page PDF/DOCX/EPUB/TXT files reliably on Android 14/15
 * using FOREGROUND_SERVICE_TYPE_DATA_SYNC, chunked multimodal LLM parsing across all 5 providers,
 * smart offline ML Kit OCR fallback, and an accessible ImportSummaryReport.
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
        runCatching { setForeground(createForegroundInfo(progressPercent = 0, currentPage = 0)) }

        return try {
            val figuresDir = File(appContext.filesDir, "figures").apply { mkdirs() }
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
                    runCatching { setForeground(createForegroundInfo(pct, current)) }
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

            if (pages.isEmpty() || pages.all { it.text.isBlank() && it.figurePaths.isEmpty() }) {
                return failure(appContext.getString(R.string.import_error_empty_file))
            }

            setProgress(workDataOf(PROGRESS_PERCENT to 60, PROGRESS_PAGE to pages.size))
            runCatching { setForeground(createForegroundInfo(60, pages.size)) }

            val settings = preferencesRepository.getSettingsOnce()
            val ocrPagesCount = pages.count { it.usedOcr }
            val parsed: com.engelsizhazirlik.app.parser.ParsedBookResult
            val methodUsed: String
            val warningMessage: String?

            if (llmRouter.hasConfiguredKey()) {
                val llmOutcome = llmRouter.parseBookInChunks(
                    title = displayName,
                    sourceFormat = extension,
                    sourcePdfFile = if (extension == "pdf") sourceFile else null,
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
                    runCatching { setForeground(createForegroundInfo(pct.coerceAtMost(95), lastPage)) }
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
                totalPagesScanned = pages.size,
                ocrPagesCount = ocrPagesCount,
                methodUsed = methodUsed,
                sections = sectionSummaries,
                totalQuestions = parsed.questions.size,
                answerKeyStatus = answerKeyStatus,
                warningMessage = warningMessage
            )

            val reportsDir = File(appContext.filesDir, "import_reports").apply { mkdirs() }
            val reportFile = File(reportsDir, "${parsed.book.id}.json")
            runCatching { reportFile.writeText(json.encodeToString(report)) }

            setProgress(workDataOf(PROGRESS_PERCENT to 100, PROGRESS_PAGE to pages.size))
            Result.success(
                workDataOf(
                    OUTPUT_BOOK_ID to parsed.book.id,
                    OUTPUT_BOOK_TITLE to parsed.book.title,
                    OUTPUT_QUESTION_COUNT to parsed.questions.size,
                    OUTPUT_REPORT_PATH to reportFile.absolutePath,
                    OUTPUT_WARNING to (warningMessage ?: "")
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure(TurkishErrorMapper.toTurkishMessage(appContext, e))
        } finally {
            runCatching { sourceFile.delete() }
        }
    }

    private fun failure(message: String): Result = Result.failure(
        workDataOf(OUTPUT_ERROR to message)
    )

    private fun createForegroundInfo(progressPercent: Int, currentPage: Int): ForegroundInfo {
        val title = appContext.getString(R.string.notification_import_title)
        val text = appContext.getString(R.string.notification_import_text, progressPercent, currentPage)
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
        const val OUTPUT_BOOK_ID = "output_book_id"
        const val OUTPUT_BOOK_TITLE = "output_book_title"
        const val OUTPUT_QUESTION_COUNT = "output_question_count"
        const val OUTPUT_REPORT_PATH = "output_report_path"
        const val OUTPUT_WARNING = "output_warning"
        const val OUTPUT_ERROR = "output_error"
        const val WORK_NAME = "engelsiz_book_import"
        private const val CHANNEL_ID = "book_import_channel"
        private const val NOTIFICATION_ID = 4102
    }
}
