package com.engelsizhazirlik.app.data.local

import com.engelsizhazirlik.app.data.preferences.UserPreferencesRepository
import com.engelsizhazirlik.app.domain.model.BookType
import com.engelsizhazirlik.app.domain.model.MathSpeechStyle
import com.engelsizhazirlik.app.domain.model.QuestionOption
import com.engelsizhazirlik.app.domain.model.SectionType
import com.engelsizhazirlik.app.parser.TurkishExamTextNormalizer
import com.engelsizhazirlik.app.parser.TurkishMathSpeechConverter
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Seeds a 5-question interactive demo book ("Örnek Tanıtım Testi (Türkçe ve Matematik)")
 * once on initial launch so users can test screen-reader math, Roman numeral premises,
 * underlined tokens, negative stems, linked shared passages, and TTS immediately.
 */
@Singleton
class SampleBookSeeder @Inject constructor(
    private val transactionsDao: DatabaseTransactionsDao,
    private val preferencesRepository: UserPreferencesRepository,
    private val json: Json
) {
    suspend fun seedIfNeeded() {
        if (preferencesRepository.isInitialSampleSeeded()) return

        val settings = preferencesRepository.getSettingsOnce()
        val mathStyle = settings.mathSpeechStyle
        val highlightNeg = settings.negativeStemHighlightEnabled

        val book = BookEntity(
            id = SAMPLE_BOOK_ID,
            title = "Örnek Tanıtım Testi (Türkçe ve Matematik)",
            bookType = BookType.HYBRID_STUDY_TEST.name,
            sourceFormat = "DAHİLİ",
            totalPages = 3,
            totalQuestions = 5,
            hasAnswerKey = true,
            isSample = true,
            averageConfidence = 1.0f
        )

        val unit = SectionEntity(
            id = SAMPLE_UNIT_ID,
            bookId = SAMPLE_BOOK_ID,
            parentSectionId = null,
            type = SectionType.UNIT.name,
            subjectName = "Türkçe ve Matematik",
            title = "Başlangıç Ünitesi: Erişilebilir Soru Örnekleri",
            orderIndex = 0,
            hasAnswerKey = true,
            questionCount = 5
        )

        val studyDisplay = """
            Erişilebilir Sınav Hazırlığı ve Temel Üslü İfadeler Özeti

            Bu kısa konu anlatımını ekranın üstündeki "Baştan Sona Dinle" düğmesiyle eller serbest dinleyebilirsiniz. Konuşma odağı değiştiğinde oynatıcı otomatik olarak duraklatılır.

            1. Paragraf ve Öncüllü Sorular
            Soru metinlerindeki I, II ve III gibi Romen rakamlı öncüller ekran okuyucuda "1. öncül, 2. öncül, 3. öncül" olarak okunur. Altı çizili ifadeler "altı çizili ifade başı" ve "altı çizili ifade sonu" belirteçleriyle vurgulanır. Olumsuz soru köklerinde "Dikkat, olumsuz soru" uyarısı duyulur.

            2. Polinomlar ve Üslü İfadeler
            Bir P(x) = x² - 4x + 3 polinomunda x = 2 değerini bulmak için x yerine 2 yazılır: P(2) = 2² - 4·2 + 3 = 4 - 8 + 3 = -1 bulunur.
            Eşitsizlik çözerken payı ve paydayı sıfır yapan kritik değerler işaret tablosunda incelenir.
        """.trimIndent()

        val studyNote = SectionEntity(
            id = SAMPLE_STUDY_NOTE_ID,
            bookId = SAMPLE_BOOK_ID,
            parentSectionId = SAMPLE_UNIT_ID,
            type = SectionType.STUDY_NOTE.name,
            subjectName = "Türkçe ve Matematik",
            title = "Kısa Konu Özeti: Erişilebilir Sınav İpuçları ve Üslü İfadeler",
            orderIndex = 1,
            studyContentDisplay = studyDisplay,
            studyContentSpoken = TurkishMathSpeechConverter.convert(studyDisplay, mathStyle),
            hasAnswerKey = false,
            questionCount = 0
        )

        val testSection = SectionEntity(
            id = SAMPLE_TEST_ID,
            bookId = SAMPLE_BOOK_ID,
            parentSectionId = SAMPLE_UNIT_ID,
            type = SectionType.TEST.name,
            subjectName = "Türkçe ve Matematik",
            title = "Tanıtım Testi 1 (5 Soru)",
            orderIndex = 2,
            hasAnswerKey = true,
            questionCount = 5
        )

        val sharedPassageDisplay =
            "1. ve 2. soruları aşağıdaki parçaya göre cevaplayınız.\n\n" +
                "Edebiyatta kalıcılığı sağlayan en önemli unsur, yazarın yaşadıklarını [[U]]özgün[[/U]] bir dille anlatabilmesidir. " +
                "Başkasının sesini taklit eden eserler kısa sürede unutulur; oysa kendi bakış açısını kurabilen sanatçı, her çağda yeni okurlar bulur."

        val sharedPassageSpoken = TurkishExamTextNormalizer.normalizeQuestion(
            rawText = sharedPassageDisplay,
            mathStyle = mathStyle,
            highlightNegativeStem = false
        ).spokenText

        val q1Raw = "Bu parçada altı çizili \"[[U]]özgün[[/U]]\" sözcüğünün cümleye kattığı anlam aşağıdakilerden hangisidir?"
        val q2Raw = "Bu parçadan aşağıdakilerden hangisi söylenemez?"
        val q3Raw = "Etkili sınav hazırlığı hakkında aşağıda verilen ifadelerden hangileri doğrudur?\n" +
            "I. Düzenli tekrar kalıcılığı artırır.\n" +
            "II. Yanlış yapılan sorulara dönüp incelemek gelişim sağlar.\n" +
            "III. Yalnızca süre tutarak çözmek konu eksiklerini giderir."
        val q4Raw = "P(x) = x² - 4x + 3 polinomu veriliyor. Buna göre x = 3 için P(3) + √(x² + 16) işleminin sonucu kaçtır?"
        val q5Raw = "Gerçek sayılar kümesinde (2x + 4)/(x - 1) ≤ 6 eşitsizliğini sağlayan en küçük doğal sayı değeri için aşağıdaki seçeneklerden hangisi doğrudur?"

        val questions = listOf(
            buildQuestion(
                id = "sample_q1",
                number = 1,
                rawText = q1Raw,
                options = listOf(
                    "A" to "Taklit edilmeyen, kendine özgü olan",
                    "B" to "Çok eski dönemlerden kalmış olan",
                    "C" to "Herkesin kolayca taklit edebildiği",
                    "D" to "Yalnızca bilimsel terimler içeren",
                    "E" to "Kısa sürede unutulan"
                ),
                correctOptionIndex = 0,
                sharedPassageDisplay = sharedPassageDisplay,
                sharedPassageSpoken = sharedPassageSpoken,
                mathStyle = mathStyle,
                highlightNegativeStem = highlightNeg
            ),
            buildQuestion(
                id = "sample_q2",
                number = 2,
                rawText = q2Raw,
                options = listOf(
                    "A" to "Kalıcı eserler özgün bir anlatımla oluşur.",
                    "B" to "Taklitçi metinler uzun ömürlü değildir.",
                    "C" to "Kendi bakış açısına sahip yazarlar yeni okurlara ulaşır.",
                    "D" to "Sanatçının başarısında üslup belirleyicidir.",
                    "E" to "Tüm yazarlar aynı dili kullanırsa daha çok okunur."
                ),
                correctOptionIndex = 4,
                sharedPassageDisplay = sharedPassageDisplay,
                sharedPassageSpoken = sharedPassageSpoken,
                mathStyle = mathStyle,
                highlightNegativeStem = highlightNeg
            ),
            buildQuestion(
                id = "sample_q3",
                number = 3,
                rawText = q3Raw,
                options = listOf(
                    "A" to "Yalnız I",
                    "B" to "I ve II",
                    "C" to "II ve III",
                    "D" to "I, II ve III",
                    "E" to "Yalnız III"
                ),
                correctOptionIndex = 1,
                sharedPassageDisplay = null,
                sharedPassageSpoken = null,
                mathStyle = mathStyle,
                highlightNegativeStem = highlightNeg
            ),
            buildQuestion(
                id = "sample_q4",
                number = 4,
                rawText = q4Raw,
                options = listOf(
                    "A" to "3",
                    "B" to "4",
                    "C" to "5",
                    "D" to "6",
                    "E" to "9"
                ),
                correctOptionIndex = 2,
                sharedPassageDisplay = null,
                sharedPassageSpoken = null,
                mathStyle = mathStyle,
                highlightNegativeStem = highlightNeg
            ),
            buildQuestion(
                id = "sample_q5",
                number = 5,
                rawText = q5Raw,
                options = listOf(
                    "A" to "x = 0",
                    "B" to "x = 2",
                    "C" to "x = 3",
                    "D" to "x = 4",
                    "E" to "x = 5"
                ),
                correctOptionIndex = 0,
                sharedPassageDisplay = null,
                sharedPassageSpoken = null,
                mathStyle = mathStyle,
                highlightNegativeStem = highlightNeg
            )
        )

        transactionsDao.importParsedBookAtomically(
            book = book,
            sections = listOf(unit, studyNote, testSection),
            questions = questions
        )
        preferencesRepository.markInitialSampleSeeded()
    }

    private fun buildQuestion(
        id: String,
        number: Int,
        rawText: String,
        options: List<Pair<String, String>>,
        correctOptionIndex: Int,
        sharedPassageDisplay: String?,
        sharedPassageSpoken: String?,
        mathStyle: MathSpeechStyle,
        highlightNegativeStem: Boolean
    ): QuestionEntity {
        val normalized = TurkishExamTextNormalizer.normalizeQuestion(
            rawText = rawText,
            mathStyle = mathStyle,
            highlightNegativeStem = highlightNegativeStem
        )
        val optionModels = options.map { (label, text) ->
            QuestionOption(
                label = label,
                displayText = text,
                spokenText = TurkishExamTextNormalizer.normalizeOption(text, mathStyle)
            )
        }
        return QuestionEntity(
            id = id,
            bookId = SAMPLE_BOOK_ID,
            sectionId = SAMPLE_TEST_ID,
            questionNumber = number,
            displayText = normalized.displayText,
            spokenText = normalized.spokenText,
            sharedPassageText = sharedPassageDisplay,
            sharedPassageSpoken = sharedPassageSpoken,
            questionStemOnlySpoken = normalized.stemOnlySpoken,
            optionsJson = json.encodeToString(optionModels),
            correctOptionIndex = correctOptionIndex,
            hasVisualFigure = false,
            isNegativeStem = normalized.isNegativeStem,
            parseConfidence = 1.0f
        )
    }

    companion object {
        const val SAMPLE_BOOK_ID = "sample_intro_book_v1"
        const val SAMPLE_UNIT_ID = "sample_intro_unit_v1"
        const val SAMPLE_STUDY_NOTE_ID = "sample_intro_study_v1"
        const val SAMPLE_TEST_ID = "sample_intro_test_v1"
    }
}
