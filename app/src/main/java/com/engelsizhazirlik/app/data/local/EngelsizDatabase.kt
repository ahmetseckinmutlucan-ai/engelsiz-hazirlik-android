package com.engelsizhazirlik.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object EngelsizDatabaseMigrations {
    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_books_isSample_updatedAt` ON `books` (`isSample`, `updatedAt`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sections_bookId_orderIndex` ON `sections` (`bookId`, `orderIndex`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_questions_sectionId_questionNumber` ON `questions` (`sectionId`, `questionNumber`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_questions_bookId_questionNumber` ON `questions` (`bookId`, `questionNumber`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_attempts_updatedAt` ON `attempts` (`updatedAt`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_attempts_sectionId_isCustomGenerated_updatedAt` ON `attempts` (`sectionId`, `isCustomGenerated`, `updatedAt`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_answers_attemptId_questionOrder` ON `answers` (`attemptId`, `questionOrder`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_answers_isCorrect_questionId` ON `answers` (`isCorrect`, `questionId`)")
        }
    }

    val ALL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2)
}

@Database(
    entities = [
        BookEntity::class,
        SectionEntity::class,
        QuestionEntity::class,
        AttemptEntity::class,
        AnswerEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class EngelsizDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun sectionDao(): SectionDao
    abstract fun questionDao(): QuestionDao
    abstract fun attemptDao(): AttemptDao
    abstract fun transactionsDao(): DatabaseTransactionsDao

    suspend fun clearAllUserData() {
        attemptDao().deleteAllAnswers()
        attemptDao().deleteAllAttempts()
        questionDao().deleteAllQuestions()
        sectionDao().deleteAllSections()
        bookDao().deleteAllBooks()
    }
}
