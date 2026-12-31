package com.engelsizhazirlik.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    @Query("SELECT * FROM books ORDER BY isSample DESC, updatedAt DESC")
    fun observeAllBooks(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books ORDER BY updatedAt DESC")
    suspend fun getAllBooksOnce(): List<BookEntity>

    @Query("SELECT * FROM books WHERE id = :bookId")
    fun observeBookById(bookId: String): Flow<BookEntity?>

    @Query("SELECT * FROM books WHERE id = :bookId")
    suspend fun getBookById(bookId: String): BookEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBook(book: BookEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBooks(books: List<BookEntity>)

    @Query("UPDATE books SET title = :title, updatedAt = :updatedAt WHERE id = :bookId")
    suspend fun renameBook(bookId: String, title: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE books SET hasAnswerKey = :hasAnswerKey, updatedAt = :updatedAt WHERE id = :bookId")
    suspend fun updateHasAnswerKey(bookId: String, hasAnswerKey: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM books WHERE id = :bookId")
    suspend fun deleteBookById(bookId: String)

    @Query("DELETE FROM books")
    suspend fun deleteAllBooks()
}

@Dao
interface SectionDao {
    @Query("SELECT * FROM sections WHERE bookId = :bookId ORDER BY orderIndex ASC")
    fun observeSectionsForBook(bookId: String): Flow<List<SectionEntity>>

    @Query("SELECT * FROM sections WHERE bookId = :bookId ORDER BY orderIndex ASC")
    suspend fun getSectionsForBookOnce(bookId: String): List<SectionEntity>

    @Query("SELECT * FROM sections ORDER BY orderIndex ASC")
    fun observeAllSections(): Flow<List<SectionEntity>>

    @Query("SELECT * FROM sections ORDER BY orderIndex ASC")
    suspend fun getAllSectionsOnce(): List<SectionEntity>

    @Query("SELECT * FROM sections WHERE id = :sectionId")
    fun observeSectionById(sectionId: String): Flow<SectionEntity?>

    @Query("SELECT * FROM sections WHERE id = :sectionId")
    suspend fun getSectionById(sectionId: String): SectionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSections(sections: List<SectionEntity>)

    @Query("UPDATE sections SET title = :title WHERE id = :sectionId")
    suspend fun renameSection(sectionId: String, title: String)

    @Query("UPDATE sections SET hasAnswerKey = :hasAnswerKey WHERE id = :sectionId")
    suspend fun updateSectionAnswerKey(sectionId: String, hasAnswerKey: Boolean)

    @Query("DELETE FROM sections WHERE id = :sectionId")
    suspend fun deleteSection(sectionId: String)

    @Query("DELETE FROM sections")
    suspend fun deleteAllSections()
}

@Dao
interface QuestionDao {
    @Query("SELECT * FROM questions WHERE sectionId = :sectionId ORDER BY questionNumber ASC")
    fun observeQuestionsForSection(sectionId: String): Flow<List<QuestionEntity>>

    @Query("SELECT * FROM questions WHERE sectionId = :sectionId ORDER BY questionNumber ASC")
    suspend fun getQuestionsForSectionOnce(sectionId: String): List<QuestionEntity>

    @Query("SELECT * FROM questions WHERE bookId = :bookId ORDER BY questionNumber ASC")
    suspend fun getQuestionsForBookOnce(bookId: String): List<QuestionEntity>

    @Query("SELECT * FROM questions WHERE id IN (:ids)")
    suspend fun getQuestionsByIds(ids: List<String>): List<QuestionEntity>

    suspend fun getQuestionsByIdsChunked(ids: List<String>): List<QuestionEntity> {
        if (ids.isEmpty()) return emptyList()
        if (ids.size <= 900) return getQuestionsByIds(ids)
        return ids.chunked(900).flatMap { chunk -> getQuestionsByIds(chunk) }
    }

    @Query("SELECT * FROM questions WHERE id = :questionId")
    suspend fun getQuestionById(questionId: String): QuestionEntity?

    @Query("SELECT * FROM questions WHERE isFavorite = 1 OR userNote != '' ORDER BY questionNumber ASC")
    fun observeFavoriteQuestions(): Flow<List<QuestionEntity>>

    @Query("SELECT * FROM questions WHERE isFavorite = 1 OR userNote != '' ORDER BY questionNumber ASC")
    suspend fun getFavoriteQuestionsOnce(): List<QuestionEntity>

    @Query("SELECT COUNT(*) FROM questions WHERE isFavorite = 1 OR userNote != ''")
    fun observeFavoriteCount(): Flow<Int>

    @Query("SELECT * FROM questions")
    suspend fun getAllQuestionsOnce(): List<QuestionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQuestions(questions: List<QuestionEntity>)

    @Update
    suspend fun updateQuestion(question: QuestionEntity)

    @Query("UPDATE questions SET isFavorite = :isFavorite WHERE id = :questionId")
    suspend fun setFavorite(questionId: String, isFavorite: Boolean)

    @Query("UPDATE questions SET userNote = :note WHERE id = :questionId")
    suspend fun updateUserNote(questionId: String, note: String)

    @Query("UPDATE questions SET visualDescriptionCache = :description WHERE id = :questionId")
    suspend fun cacheVisualDescription(questionId: String, description: String)

    @Query("UPDATE questions SET aiExplanationCache = :explanation WHERE id = :questionId")
    suspend fun cacheAiExplanation(questionId: String, explanation: String)

    @Query("UPDATE questions SET correctOptionIndex = :correctOptionIndex WHERE id = :questionId")
    suspend fun updateCorrectOption(questionId: String, correctOptionIndex: Int)

    @Query("DELETE FROM questions")
    suspend fun deleteAllQuestions()
}

@Dao
interface AttemptDao {
    @Query("SELECT * FROM attempts ORDER BY updatedAt DESC")
    fun observeAllAttempts(): Flow<List<AttemptEntity>>

    @Query("SELECT * FROM attempts ORDER BY updatedAt DESC")
    suspend fun getAllAttemptsOnce(): List<AttemptEntity>

    @Query("SELECT * FROM attempts WHERE bookId = :bookId ORDER BY updatedAt DESC")
    fun observeAttemptsForBook(bookId: String): Flow<List<AttemptEntity>>

    @Query("SELECT * FROM attempts WHERE id = :attemptId")
    fun observeAttemptById(attemptId: String): Flow<AttemptEntity?>

    @Query("SELECT * FROM attempts WHERE id = :attemptId")
    suspend fun getAttemptById(attemptId: String): AttemptEntity?

    @Query("SELECT * FROM attempts WHERE sectionId = :sectionId AND isCustomGenerated = 0 ORDER BY updatedAt DESC LIMIT 1")
    suspend fun getLatestAttemptForSection(sectionId: String): AttemptEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAttempt(attempt: AttemptEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAttempts(attempts: List<AttemptEntity>)

    @Update
    suspend fun updateAttempt(attempt: AttemptEntity)

    @Query("UPDATE attempts SET currentQuestionIndex = :index, updatedAt = :updatedAt WHERE id = :attemptId")
    suspend fun updateCurrentIndex(attemptId: String, index: Int, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE attempts SET remainingSeconds = :remaining, fiveMinWarningPlayed = :warningPlayed, updatedAt = :updatedAt WHERE id = :attemptId")
    suspend fun updateTimer(attemptId: String, remaining: Int, warningPlayed: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM attempts WHERE sectionId = :sectionId AND isCustomGenerated = 0")
    suspend fun resetAttemptsForSection(sectionId: String)

    @Query("DELETE FROM attempts WHERE id = :attemptId")
    suspend fun deleteAttemptById(attemptId: String)

    @Query("DELETE FROM attempts")
    suspend fun deleteAllAttempts()

    @Query("SELECT * FROM answers WHERE attemptId = :attemptId ORDER BY questionOrder ASC")
    fun observeAnswersForAttempt(attemptId: String): Flow<List<AnswerEntity>>

    @Query("SELECT * FROM answers WHERE attemptId = :attemptId ORDER BY questionOrder ASC")
    suspend fun getAnswersForAttemptOnce(attemptId: String): List<AnswerEntity>

    @Query("SELECT * FROM answers")
    suspend fun getAllAnswersOnce(): List<AnswerEntity>

    @Query("SELECT DISTINCT questionId FROM answers WHERE isCorrect = 0")
    fun observeWrongQuestionIds(): Flow<List<String>>

    @Query("SELECT DISTINCT questionId FROM answers WHERE isCorrect = 0")
    suspend fun getWrongQuestionIdsOnce(): List<String>

    @Query(
        """
        SELECT DISTINCT a.questionId FROM answers a
        INNER JOIN questions q ON q.id = a.questionId
        WHERE q.bookId = :bookId AND a.isCorrect = 0
        """
    )
    suspend fun getWrongQuestionIdsForBook(bookId: String): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAnswer(answer: AnswerEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAnswers(answers: List<AnswerEntity>)

    @Query("DELETE FROM answers")
    suspend fun deleteAllAnswers()
}

@Dao
interface DatabaseTransactionsDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBookTx(book: BookEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSectionsTx(sections: List<SectionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQuestionsTx(questions: List<QuestionEntity>)

    @Transaction
    suspend fun importParsedBookAtomically(
        book: BookEntity,
        sections: List<SectionEntity>,
        questions: List<QuestionEntity>
    ) {
        insertBookTx(book)
        if (sections.isNotEmpty()) insertSectionsTx(sections)
        if (questions.isNotEmpty()) insertQuestionsTx(questions)
    }
}
