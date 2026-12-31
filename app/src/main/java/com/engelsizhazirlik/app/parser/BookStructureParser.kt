package com.engelsizhazirlik.app.parser

import com.engelsizhazirlik.app.data.local.BookEntity
import com.engelsizhazirlik.app.data.local.QuestionEntity
import com.engelsizhazirlik.app.data.local.SectionEntity
import com.engelsizhazirlik.app.domain.model.BookType
import com.engelsizhazirlik.app.domain.model.MathSpeechStyle
import com.engelsizhazirlik.app.domain.model.QuestionOption
import com.engelsizhazirlik.app.domain.model.SectionType
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale
import java.util.UUID

data class ParsedBookResult(
    val book: BookEntity,
    val sections: List<SectionEntity>,
    val questions: List<QuestionEntity>
)

/**
 * Memory-conscious state-machine + regex structural parser converting extracted pages into:
 * - Book type (QUESTION_BANK / PRACTICE_EXAM / HYBRID_STUDY_TEST)
 * - Dynamic hierarchy (UNIT -> TOPIC -> STUDY_NOTE / TEST / EXAM)
 * - Linked shared passages ("12. ve 13. soruları aşağıdaki metne göre...", "1, 2 ve 3. soruları...")
 * - Split-page question merging (stem on bottom of page X, options A-E on top of page X+1)
 * - 4 or 5 options (vertical or inline multi-column)
 * - Matched answer keys (page end, test end, or book end)
 * - Per-question confidence scores
 */
object BookStructureParser {

    private val turkishLocale: Locale = Locale.forLanguageTag("tr-TR")

    private val unitHeadingRegex = Regex("""(?im)^\s*(?:(?:(\d+)\.\s*)?ÜNİTE\s*[:\-]?\s*.*|BÖLÜM\s*\d+\s*[:\-]?\s*.*)$""")
    private val topicHeadingRegex = Regex("""(?im)^\s*KONU\s*[:\-]?\s*(.+)$""")
    private val testHeadingRegex = Regex("""(?im)^\s*(?:TEST|KAZANIM\s+TESTİ|TARAMA\s+TESTİ)\s*[:\-]?\s*(\d*.*)$""")
    private val examHeadingRegex = Regex("""(?im)^\s*(?:(\d+)\.\s*)?(?:DENEME|GENEL\s+DENEME)\s*[:\-]?\s*(.*)$""")
    private val subjectRegex = Regex("""(?im)^\s*(TÜRKÇE|MATEMATİK|TARİH|COĞRAFYA|VATANDAŞLIK|FEN\s+BİLİMLERİ|SOSYAL\s+BİLİMLER|GEOMETRİ|FİZİK|KİMYA|BİYOLOJİ|İNGİLİZCE|DİN\s+KÜLTÜRÜ|GÜNCEL\s+BİLGİLER)\s*(?:TESTİ|BÖLÜMÜ)?\s*$""")
    private val answerKeyInlineRegex = Regex("""(?im)^\s*CEVAP\s+ANAHTARI\b\s*[:\-]?\s*(.*)$""")
    private val compactAnswerPairRegex = Regex("""(?i)(?<![\p{L}\d])\d{1,3}\s*[\.\-\):]\s*[A-E](?![\p{L}\d])""")
    private val sharedPassageRangeRegex = Regex(
        """(?i)(\d{1,3})\s*\.?\s*(?:(?:,\s*\d{1,3}\s*\.?\s*)*(?:ve|ile)\s*|[-–]\s*)(\d{1,3})\s*\.?\s*sorular[ıi]\s+(?:aşağıdaki|yukarıdaki|verilen)\s+(?:parça|metin|metn|grafik|grafiğ|tablo|bilgi|şekil|şekl|açıklama|öncül)"""
    )
    private val questionStartRegex = Regex("""^(\d{1,3})\s*[\.\)]\s+(.+)$""")
    private val singleOptionRegex = Regex("""^([A-E])\s*[\)\.\-]\s*(.+)$""")
    private val inlineOptionsSplitRegex = Regex("""(?=(?:^|\s)[A-E]\s*[\)\.\-]\s)""")
    private val visualHintRegex = Regex("""(?i)\b(şekildeki|yukarıdaki\s+şekil|aşağıdaki\s+grafik|tabloda\s+verilen|grafiğe\s+göre|görselde|haritada)\b""")

    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    private fun packLineKey(pageIndex: Int, lineIndex: Int): Long =
        (pageIndex.toLong() shl 32) or (lineIndex.toLong() and 0xFFFFFFFFL)

    private fun isCompactAnswerStrip(line: String): Boolean {
        val matches = compactAnswerPairRegex.findAll(line).toList()
        if (matches.size < 3) return false
        val stripped = compactAnswerPairRegex.replace(line, "")
            .replace(Regex("""[\s,;|/\\\-–\.]+"""), "")
        return stripped.isEmpty()
    }

    fun parse(
        title: String,
        sourceFormat: String,
        pages: List<ExtractedDocumentPage>,
        mathStyle: MathSpeechStyle = MathSpeechStyle.DETAILED,
        highlightNegativeStem: Boolean = true
    ): ParsedBookResult {
        val bookId = "book_${UUID.randomUUID()}"

        // 1. First streaming pass: collect answer keys and mark their line indices (zero line-list duplication)
        val answerKeyLineKeys = HashSet<Long>()
        val answerKeyBuffer = StringBuilder()
        var inAnswerKeyBlock = false

        for (pageIdx in pages.indices) {
            val page = pages[pageIdx]
            var lineIdx = 0
            page.text.lineSequence().forEach { rawLine ->
                val line = rawLine.trim()
                if (line.isNotEmpty()) {
                    val inlineKeyMatch = answerKeyInlineRegex.matchEntire(line)
                    if (inlineKeyMatch != null) {
                        inAnswerKeyBlock = true
                        answerKeyLineKeys.add(packLineKey(pageIdx, lineIdx))
                        val trailing = inlineKeyMatch.groupValues[1].trim()
                        if (trailing.isNotEmpty()) {
                            answerKeyBuffer.append('\n').append(trailing)
                        }
                    } else if (inAnswerKeyBlock) {
                        val isNewSectionHeading = unitHeadingRegex.matches(line) ||
                            topicHeadingRegex.matches(line) ||
                            subjectRegex.matches(line) ||
                            testHeadingRegex.matches(line) ||
                            examHeadingRegex.matches(line)
                        val lineContainsPairs = compactAnswerPairRegex.containsMatchIn(line)
                        val isNewQuestion = questionStartRegex.matches(line) && !isCompactAnswerStrip(line)
                        if ((isNewSectionHeading && !lineContainsPairs) || isNewQuestion) {
                            inAnswerKeyBlock = false
                        } else {
                            answerKeyLineKeys.add(packLineKey(pageIdx, lineIdx))
                            answerKeyBuffer.append('\n').append(line)
                        }
                    } else if (isCompactAnswerStrip(line)) {
                        answerKeyLineKeys.add(packLineKey(pageIdx, lineIdx))
                        answerKeyBuffer.append('\n').append(line)
                    }
                }
                lineIdx++
            }
        }

        val parsedAnswerKey = AnswerKeyParser.parse(answerKeyBuffer.toString())

        // 2. Second streaming pass: state machine directly over pages
        val sections = mutableListOf<SectionEntity>()
        val questions = mutableListOf<QuestionEntity>()

        var currentUnitId: String? = null
        var currentTopicId: String? = null
        var currentSubject = "Genel"
        var currentQuestionContainer: SectionEntity? = null
        var orderCounter = 0

        var activePassageLines = mutableListOf<String>()
        var activePassageRange: IntRange? = null
        var awaitingPassageBody = false

        var currentQuestionNumber: Int? = null
        var currentQuestionLines = mutableListOf<String>()
        val currentOptions = linkedMapOf<String, StringBuilder>()
        val currentQuestionPages = linkedSetOf<ExtractedDocumentPage>()
        var lastOptionLabel: String? = null

        val studyBuffer = mutableListOf<String>()
        var studyTitle: String? = null

        var detectedExamCount = 0
        var detectedStudyCount = 0

        fun flushStudyNote() {
            val content = studyBuffer.joinToString("\n").trim()
            if (content.length >= 60) {
                val noteId = "sec_${UUID.randomUUID()}"
                val display = content
                val spoken = TurkishExamTextNormalizer.normalizeQuestion(
                    rawText = display,
                    mathStyle = mathStyle,
                    highlightNegativeStem = false
                ).spokenText
                sections.add(
                    SectionEntity(
                        id = noteId,
                        bookId = bookId,
                        parentSectionId = currentTopicId ?: currentUnitId,
                        type = SectionType.STUDY_NOTE.name,
                        subjectName = currentSubject,
                        title = studyTitle ?: "$currentSubject Konu Anlatımı",
                        orderIndex = orderCounter++,
                        studyContentDisplay = display,
                        studyContentSpoken = spoken,
                        hasAnswerKey = false,
                        questionCount = 0
                    )
                )
                detectedStudyCount++
            }
            studyBuffer.clear()
            studyTitle = null
        }

        fun ensureContainerSection(isExam: Boolean = false): SectionEntity {
            currentQuestionContainer?.let { return it }
            val secId = "sec_${UUID.randomUUID()}"
            val section = SectionEntity(
                id = secId,
                bookId = bookId,
                parentSectionId = currentTopicId ?: currentUnitId,
                type = if (isExam) SectionType.EXAM.name else SectionType.TEST.name,
                subjectName = currentSubject,
                title = if (isExam) "1. Deneme" else "Test 1",
                orderIndex = orderCounter++,
                hasAnswerKey = false,
                questionCount = 0
            )
            sections.add(section)
            currentQuestionContainer = section
            return section
        }

        fun flushQuestion() {
            val qNum = currentQuestionNumber ?: return
            val rawQText = currentQuestionLines.joinToString("\n").trim()
            if (rawQText.isEmpty()) {
                currentQuestionNumber = null
                currentQuestionLines.clear()
                currentOptions.clear()
                currentQuestionPages.clear()
                lastOptionLabel = null
                return
            }

            val container = ensureContainerSection()
            val normalized = TurkishExamTextNormalizer.normalizeQuestion(
                rawText = rawQText,
                mathStyle = mathStyle,
                highlightNegativeStem = highlightNegativeStem
            )

            val optionList = listOf("A", "B", "C", "D", "E").mapNotNull { label ->
                val rawOpt = currentOptions[label]?.toString()?.trim()
                if (rawOpt.isNullOrEmpty()) null else {
                    QuestionOption(
                        label = label,
                        displayText = rawOpt,
                        spokenText = TurkishExamTextNormalizer.normalizeOption(rawOpt, mathStyle)
                    )
                }
            }

            val sharedText = if (activePassageRange != null && qNum in activePassageRange!! && activePassageLines.isNotEmpty()) {
                activePassageLines.joinToString("\n").trim()
            } else {
                null
            }
            val sharedSpoken = sharedText?.let {
                TurkishExamTextNormalizer.normalizeQuestion(it, mathStyle, false).spokenText
            }

            // Collect cropped figures across all pages spanned by this question
            val pageFigures = currentQuestionPages.flatMap { it.figurePaths }.distinct()
            val mentionsVisual = visualHintRegex.containsMatchIn(rawQText)
            val hasFigure = pageFigures.isNotEmpty() || mentionsVisual
            val croppedFigurePath = if (hasFigure) pageFigures.firstOrNull() else null

            // Resolve answer key (container-specific first, then global)
            val containerKeyUpper = container.title.uppercase(turkishLocale)
            val specificKey = parsedAnswerKey.byTestName.entries
                .firstOrNull { containerKeyUpper.contains(it.key) }?.value
            val correctIndex = specificKey?.get(qNum) ?: parsedAnswerKey.globalAnswers[qNum]

            val confidence = buildConfidence(
                questionLength = rawQText.length,
                optionCount = optionList.size,
                hasAnswerKey = correctIndex != null,
                usedOcr = currentQuestionPages.any { it.usedOcr }
            )

            questions.add(
                QuestionEntity(
                    id = "q_${UUID.randomUUID()}",
                    bookId = bookId,
                    sectionId = container.id,
                    questionNumber = qNum,
                    displayText = normalized.displayText,
                    spokenText = normalized.spokenText,
                    sharedPassageText = sharedText,
                    sharedPassageSpoken = sharedSpoken,
                    questionStemOnlySpoken = normalized.stemOnlySpoken,
                    optionsJson = json.encodeToString(optionList),
                    correctOptionIndex = correctIndex,
                    hasVisualFigure = hasFigure,
                    croppedFigurePath = croppedFigurePath,
                    isNegativeStem = normalized.isNegativeStem,
                    parseConfidence = confidence
                )
            )

            currentQuestionNumber = null
            currentQuestionLines.clear()
            currentOptions.clear()
            currentQuestionPages.clear()
            lastOptionLabel = null
        }

        for (pageIdx in pages.indices) {
            val page = pages[pageIdx]
            var lineIdx = 0
            page.text.lineSequence().forEach { rawLine ->
                val line = rawLine.trim()
                val key = packLineKey(pageIdx, lineIdx)
                lineIdx++

                if (line.isEmpty() || key in answerKeyLineKeys) {
                    return@forEach
                }

                // Check unit heading
                if (unitHeadingRegex.matches(line)) {
                    flushQuestion()
                    flushStudyNote()
                    val unitId = "sec_${UUID.randomUUID()}"
                    sections.add(
                        SectionEntity(
                            id = unitId,
                            bookId = bookId,
                            parentSectionId = null,
                            type = SectionType.UNIT.name,
                            subjectName = currentSubject,
                            title = line,
                            orderIndex = orderCounter++
                        )
                    )
                    currentUnitId = unitId
                    currentTopicId = null
                    currentQuestionContainer = null
                    return@forEach
                }

                // Check topic heading
                val topicMatch = topicHeadingRegex.matchEntire(line)
                if (topicMatch != null) {
                    flushQuestion()
                    flushStudyNote()
                    val topicId = "sec_${UUID.randomUUID()}"
                    val tTitle = topicMatch.groupValues[1].trim().ifEmpty { line }
                    sections.add(
                        SectionEntity(
                            id = topicId,
                            bookId = bookId,
                            parentSectionId = currentUnitId,
                            type = SectionType.TOPIC.name,
                            subjectName = currentSubject,
                            title = tTitle,
                            orderIndex = orderCounter++
                        )
                    )
                    currentTopicId = topicId
                    studyTitle = tTitle
                    currentQuestionContainer = null
                    return@forEach
                }

                // Check subject header — do NOT flush an incomplete split question if the same subject repeats at top of next page
                if (subjectRegex.matches(line)) {
                    val newSubject = line.replace(Regex("""(?i)\s*(TESTİ|BÖLÜMÜ)\s*$"""), "").trim()
                    val sameOrIncompleteSplit = currentQuestionNumber != null &&
                        currentOptions.size < 4 &&
                        (newSubject.equals(currentSubject, ignoreCase = true) ||
                            currentSubject == "Genel" ||
                            currentOptions.isEmpty())
                    val keepingPassageAlive = awaitingPassageBody &&
                        (newSubject.equals(currentSubject, ignoreCase = true) || currentSubject == "Genel")
                    if (!sameOrIncompleteSplit && !keepingPassageAlive) {
                        flushQuestion()
                    }
                    currentSubject = newSubject
                    return@forEach
                }

                // Check exam heading
                val examMatch = examHeadingRegex.matchEntire(line)
                if (examMatch != null) {
                    flushQuestion()
                    flushStudyNote()
                    detectedExamCount++
                    val secId = "sec_${UUID.randomUUID()}"
                    val examSec = SectionEntity(
                        id = secId,
                        bookId = bookId,
                        parentSectionId = currentTopicId ?: currentUnitId,
                        type = SectionType.EXAM.name,
                        subjectName = currentSubject,
                        title = line,
                        orderIndex = orderCounter++
                    )
                    sections.add(examSec)
                    currentQuestionContainer = examSec
                    activePassageRange = null
                    activePassageLines.clear()
                    awaitingPassageBody = false
                    return@forEach
                }

                // Check test heading
                if (testHeadingRegex.matches(line)) {
                    flushQuestion()
                    flushStudyNote()
                    val secId = "sec_${UUID.randomUUID()}"
                    val testSec = SectionEntity(
                        id = secId,
                        bookId = bookId,
                        parentSectionId = currentTopicId ?: currentUnitId,
                        type = SectionType.TEST.name,
                        subjectName = currentSubject,
                        title = line,
                        orderIndex = orderCounter++
                    )
                    sections.add(testSec)
                    currentQuestionContainer = testSec
                    activePassageRange = null
                    activePassageLines.clear()
                    awaitingPassageBody = false
                    return@forEach
                }

                // Check shared passage header ("12. ve 13. soruları aşağıdaki metne göre...")
                val passageMatch = sharedPassageRangeRegex.find(line)
                if (passageMatch != null) {
                    flushQuestion()
                    val startQ = passageMatch.groupValues[1].toIntOrNull() ?: 1
                    val endQ = passageMatch.groupValues[2].toIntOrNull() ?: startQ
                    activePassageRange = minOf(startQ, endQ)..maxOf(startQ, endQ)
                    activePassageLines = mutableListOf(line)
                    awaitingPassageBody = true
                    return@forEach
                }

                // Check start of numbered question
                val qStartMatch = questionStartRegex.matchEntire(line)
                if (qStartMatch != null) {
                    val qNum = qStartMatch.groupValues[1].toIntOrNull()
                    if (qNum != null && qNum in 1..400) {
                        flushQuestion()
                        awaitingPassageBody = false
                        currentQuestionNumber = qNum
                        currentQuestionPages.add(page)
                        val remainder = qStartMatch.groupValues[2].trim()
                        if (remainder.isNotEmpty()) {
                            currentQuestionLines.add(remainder)
                        }
                        return@forEach
                    }
                }

                // If collecting a shared passage before its first question
                if (awaitingPassageBody) {
                    activePassageLines.add(line)
                    return@forEach
                }

                // If inside an active question, check for single or inline multi-column options
                if (currentQuestionNumber != null) {
                    currentQuestionPages.add(page)
                    val inlineParts = inlineOptionsSplitRegex.split(line)
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }

                    val allMatchOptions = inlineParts.isNotEmpty() &&
                        inlineParts.all { singleOptionRegex.matches(it) }

                    if (allMatchOptions) {
                        for (part in inlineParts) {
                            val optMatch = singleOptionRegex.matchEntire(part) ?: continue
                            val label = optMatch.groupValues[1]
                            val body = optMatch.groupValues[2].trim()
                            currentOptions[label] = StringBuilder(body)
                            lastOptionLabel = label
                        }
                        return@forEach
                    }

                    val optMatch = singleOptionRegex.matchEntire(line)
                    if (optMatch != null) {
                        val label = optMatch.groupValues[1]
                        val body = optMatch.groupValues[2].trim()
                        currentOptions[label] = StringBuilder(body)
                        lastOptionLabel = label
                    } else if (lastOptionLabel != null) {
                        currentOptions[lastOptionLabel]?.append(' ')?.append(line)
                    } else {
                        currentQuestionLines.add(line)
                    }
                } else {
                    // Outside question -> accumulate study note text
                    studyBuffer.add(line)
                }
            }
        }

        flushQuestion()
        flushStudyNote()

        // Update section questionCount & hasAnswerKey stats
        val questionCountBySection = questions.groupingBy { it.sectionId }.eachCount()
        val keyPresentBySection = questions.groupBy { it.sectionId }.mapValues { (_, qs) ->
            qs.any { it.correctOptionIndex != null }
        }
        val finalizedSections = sections.map { sec ->
            sec.copy(
                questionCount = questionCountBySection[sec.id] ?: sec.questionCount,
                hasAnswerKey = keyPresentBySection[sec.id] ?: false
            )
        }.filter { sec ->
            when (sec.type) {
                SectionType.STUDY_NOTE.name -> sec.studyContentDisplay.isNotBlank()
                SectionType.TEST.name, SectionType.EXAM.name -> sec.questionCount > 0
                else -> true
            }
        }

        val bookType = when {
            detectedStudyCount > 0 && questions.isNotEmpty() -> BookType.HYBRID_STUDY_TEST
            detectedExamCount > 0 -> BookType.PRACTICE_EXAM
            else -> BookType.QUESTION_BANK
        }

        val hasAnyKey = questions.any { it.correctOptionIndex != null }
        val avgConfidence = if (questions.isEmpty()) 1.0f else questions.map { it.parseConfidence }.average().toFloat()

        val book = BookEntity(
            id = bookId,
            title = title.ifBlank { "İçe Aktarılan Kitap" },
            bookType = bookType.name,
            sourceFormat = sourceFormat.uppercase(Locale.ROOT),
            totalPages = pages.size,
            totalQuestions = questions.size,
            hasAnswerKey = hasAnyKey,
            isSample = false,
            averageConfidence = avgConfidence
        )

        return ParsedBookResult(
            book = book,
            sections = finalizedSections,
            questions = questions
        )
    }

    private fun buildConfidence(
        questionLength: Int,
        optionCount: Int,
        hasAnswerKey: Boolean,
        usedOcr: Boolean
    ): Float {
        var score = 1.0f
        if (usedOcr) score -= 0.15f
        if (optionCount < 4) score -= 0.30f
        if (questionLength < 15) score -= 0.25f
        if (!hasAnswerKey) score -= 0.05f
        return score.coerceIn(0.1f, 1.0f)
    }
}
