package com.engelsizhazirlik.app.data.backup

import android.content.Context
import android.net.Uri
import com.engelsizhazirlik.app.data.local.AnswerEntity
import com.engelsizhazirlik.app.data.local.AttemptDao
import com.engelsizhazirlik.app.data.local.AttemptEntity
import com.engelsizhazirlik.app.data.local.BookDao
import com.engelsizhazirlik.app.data.local.BookEntity
import com.engelsizhazirlik.app.data.local.QuestionDao
import com.engelsizhazirlik.app.data.local.QuestionEntity
import com.engelsizhazirlik.app.data.local.SectionDao
import com.engelsizhazirlik.app.data.local.SectionEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class AppBackupPayload(
    val version: Int = 1,
    val exportedAt: Long = System.currentTimeMillis(),
    val books: List<BookEntity> = emptyList(),
    val sections: List<SectionEntity> = emptyList(),
    val questions: List<QuestionEntity> = emptyList(),
    val attempts: List<AttemptEntity> = emptyList(),
    val answers: List<AnswerEntity> = emptyList()
)

/**
 * Exports and imports all books, sections, questions, notes, favorites, and exam progress
 * as a single portable JSON file. API keys are strictly excluded for security.
 */
@Singleton
class JsonBackupManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val bookDao: BookDao,
    private val sectionDao: SectionDao,
    private val questionDao: QuestionDao,
    private val attemptDao: AttemptDao,
    private val json: Json
) {
    suspend fun exportPayload(): AppBackupPayload = withContext(Dispatchers.IO) {
        AppBackupPayload(
            version = 1,
            exportedAt = System.currentTimeMillis(),
            books = bookDao.getAllBooksOnce(),
            sections = sectionDao.getAllSectionsOnce(),
            questions = questionDao.getAllQuestionsOnce(),
            attempts = attemptDao.getAllAttemptsOnce(),
            answers = attemptDao.getAllAnswersOnce()
        )
    }

    suspend fun exportToUri(destinationUri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = exportPayload()
            val encoded = json.encodeToString(payload)
            val stream = context.contentResolver.openOutputStream(destinationUri)
                ?: throw IllegalStateException(context.getString(com.engelsizhazirlik.app.R.string.library_backup_read_error))
            stream.use { it.write(encoded.toByteArray(Charsets.UTF_8)) }
            payload.books.size
        }
    }

    suspend fun importFromUri(sourceUri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val stream = context.contentResolver.openInputStream(sourceUri)
                ?: throw IllegalStateException(context.getString(com.engelsizhazirlik.app.R.string.library_backup_read_error))
            val raw = stream.use { it.readBytes().toString(Charsets.UTF_8) }
            val payload = json.decodeFromString<AppBackupPayload>(raw)
            restorePayload(payload)
        }
    }

    suspend fun restorePayload(payload: AppBackupPayload): Int = withContext(Dispatchers.IO) {
        if (payload.books.isNotEmpty()) bookDao.insertBooks(payload.books)
        if (payload.sections.isNotEmpty()) sectionDao.insertSections(payload.sections)
        if (payload.questions.isNotEmpty()) questionDao.insertQuestions(payload.questions)
        if (payload.attempts.isNotEmpty()) attemptDao.insertAttempts(payload.attempts)
        if (payload.answers.isNotEmpty()) attemptDao.insertAnswers(payload.answers)
        payload.books.size
    }
}
