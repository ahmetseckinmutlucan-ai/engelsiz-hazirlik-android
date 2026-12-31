package com.engelsizhazirlik.app.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.engelsizhazirlik.app.domain.model.AttemptStatus
import com.engelsizhazirlik.app.domain.model.BookType
import com.engelsizhazirlik.app.domain.model.SectionType
import com.engelsizhazirlik.app.domain.model.StudyMode
import com.engelsizhazirlik.app.domain.model.TargetExam
import kotlinx.serialization.Serializable

@Serializable
@Entity(
    tableName = "books",
    indices = [Index(value = ["isSample", "updatedAt"])]
)
data class BookEntity(
    @PrimaryKey val id: String,
    val title: String,
    val bookType: String = BookType.QUESTION_BANK.name,
    val sourceFormat: String = "PDF",
    val totalPages: Int = 0,
    val totalQuestions: Int = 0,
    val hasAnswerKey: Boolean = false,
    val isSample: Boolean = false,
    val averageConfidence: Float = 1.0f,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(
    tableName = "sections",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("bookId"),
        Index("parentSectionId"),
        Index(value = ["bookId", "orderIndex"])
    ]
)
data class SectionEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val parentSectionId: String? = null,
    val type: String = SectionType.TEST.name,
    val subjectName: String = "",
    val title: String,
    val orderIndex: Int = 0,
    val studyContentDisplay: String = "",
    val studyContentSpoken: String = "",
    val hasAnswerKey: Boolean = false,
    val questionCount: Int = 0
)

@Serializable
@Entity(
    tableName = "questions",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = SectionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sectionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("bookId"),
        Index("sectionId"),
        Index("isFavorite"),
        Index(value = ["sectionId", "questionNumber"]),
        Index(value = ["bookId", "questionNumber"])
    ]
)
data class QuestionEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val sectionId: String,
    val questionNumber: Int,
    val displayText: String,
    val spokenText: String,
    val sharedPassageText: String? = null,
    val sharedPassageSpoken: String? = null,
    val questionStemOnlySpoken: String = "",
    val optionsJson: String,
    val correctOptionIndex: Int? = null,
    val hasVisualFigure: Boolean = false,
    val croppedFigurePath: String? = null,
    val visualDescriptionCache: String? = null,
    val aiExplanationCache: String? = null,
    val isNegativeStem: Boolean = false,
    val isFavorite: Boolean = false,
    val userNote: String = "",
    val parseConfidence: Float = 1.0f
)

@Serializable
@Entity(
    tableName = "attempts",
    indices = [
        Index("bookId"),
        Index("sectionId"),
        Index("status"),
        Index("updatedAt"),
        Index(value = ["sectionId", "isCustomGenerated", "updatedAt"])
    ]
)
data class AttemptEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val sectionId: String,
    val title: String,
    val isCustomGenerated: Boolean = false,
    val customQuestionIdsJson: String? = null,
    val status: String = AttemptStatus.IN_PROGRESS.name,
    val currentQuestionIndex: Int = 0,
    val totalQuestions: Int = 0,
    val correctCount: Int = 0,
    val wrongCount: Int = 0,
    val blankCount: Int = 0,
    val netScore: Double = 0.0,
    val targetExam: String = TargetExam.EKPSS.name,
    val studyMode: String = StudyMode.EXAM.name,
    val timeLimitSeconds: Int = 0,
    val remainingSeconds: Int = 0,
    val fiveMinWarningPlayed: Boolean = false,
    val startedAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null,
    val updatedAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(
    tableName = "answers",
    primaryKeys = ["attemptId", "questionId"],
    foreignKeys = [
        ForeignKey(
            entity = AttemptEntity::class,
            parentColumns = ["id"],
            childColumns = ["attemptId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("attemptId"),
        Index("questionId"),
        Index(value = ["attemptId", "questionOrder"]),
        Index(value = ["isCorrect", "questionId"])
    ]
)
data class AnswerEntity(
    val attemptId: String,
    val questionId: String,
    val questionOrder: Int = 0,
    val selectedOptionIndex: Int? = null,
    val isFlagged: Boolean = false,
    val isCorrect: Boolean? = null,
    val updatedAt: Long = System.currentTimeMillis()
)
