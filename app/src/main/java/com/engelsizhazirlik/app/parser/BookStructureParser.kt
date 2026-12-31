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

internal data class RawQuestionDraft(
    val number: Int,
    val stem: String,
    val options: Map<String, String>
)

/**
 * Memory-conscious universal Turkish exam/book parser supporting:
 * - Multi-subject exams (EKPSS, YKS/TYT/AYT/YDT, LGS, KPSS, ALES, DGS, YDS/YÖKDİL)
 * - Automatic question-number reset detection (e.g., 1..30 then 1..30 -> new section)
 * - Question banks & hybrid study+test books (UNIT -> TOPIC -> STUDY_NOTE / TEST / EXAM)
 * - Hard invariant: sections containing >= 2 numbered questions & options are NEVER STUDY_NOTE
 * - Flexible question numbers ("1.", "1)", "1 )", "1-", standalone "1.", "Soru 1")
 * - Single-line inline options ("A) ... B) ... C) ... D) ... E) ...") & vertical options
 * - Split-page question merging & linked shared passages across columns/pages
 * - Multi-section & continuous answer key matching + flat fallback question extractor
 */
object BookStructureParser {

    private val answerKeyInlineRegex = Regex("""(?im)^\s*CEVAP\s+ANAHTARI\b\s*[:\-–]?\s*(.*)$""")
    private val compactAnswerPairRegex = Regex("""(?i)(?<![\p{L}\d])\d{1,3}\s*[\.\-\):]\s*[A-E](?![\p{L}\d])""")
    private val sharedPassageRangeRegex = Regex(
        """(?i)(\d{1,3})\s*\.?\s*(?:(?:,\s*\d{1,3}\s*\.?\s*)*(?:ve|ile)\s*|[-–]\s*)(\d{1,3})\s*\.?\s*sorular[ıi]\s+(?:aşağıdaki|yukarıdaki|verilen)\s+(?:parça|metin|metn|grafik|grafiğ|tablo|bilgi|şekil|şekl|açıklama|öncül)"""
    )

    // Flexible question start patterns: "1.", "1)", "1 )", "1-", "1 -", "Soru 1", "SORU 1:", standalone "1."
    private val questionWordStartRegex = Regex("""(?i)^SORU\s*(\d{1,3})\s*[:\.\)\-–]?\s*(.*)$""")
    private val numericQuestionStartRegex = Regex("""^(\d{1,3})\s*([\.\)\-–])\s*(.*)$""")
    private val standaloneQuestionNumRegex = Regex("""^(\d{1,3})\s*[\.\)\-–]$""")
    private val optionMarkerRegex = Regex("""(?<=^|\s)([A-E])\s*([\).\-])\s*(?=\S)""")
    private val singleOptionLineRegex = Regex("""^([A-E])\s*[\)\.\-]\s*(.+)$""")
    private val visualHintRegex = Regex("""(?i)\b(şekildeki|yukarıdaki\s+şekil|aşağıdaki\s+grafik|tabloda\s+verilen|grafiğe\s+göre|görselde|haritada)\b""")

    private val flatQuestionBlockMarkerRegex = Regex("""(?im)^\s*(?:soru\s*)?\d{1,3}\s*[\.\)\-–](?:\s|$)""")
    private val flatOptionMarkerRegex = Regex("""(?im)(?:^|\s)[A-E]\s*[\)\.\-]\s*\S""")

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

    /**
     * Hard invariant check used across parser and UI to guarantee that no block containing
     * 2 or more numbered questions and options is ever misclassified as STUDY_NOTE.
     */
    fun looksLikeQuestionBlock(text: String): Boolean {
        if (text.isBlank()) return false
        val qMatches = flatQuestionBlockMarkerRegex.findAll(text).count()
        val optMatches = flatOptionMarkerRegex.findAll(text).count()
        return qMatches >= 2 && optMatches >= 2
    }

    /**
     * Flat fallback question extractor for raw text blocks lacking clear section headings.
     */
    internal fun extractFlatQuestionsFallback(rawText: String): List<RawQuestionDraft> {
        if (rawText.isBlank()) return emptyList()
        val results = mutableListOf<RawQuestionDraft>()

        var currentNum: Int? = null
        val stemLines = mutableListOf<String>()
        val options = linkedMapOf<String, StringBuilder>()
        var lastOptionLabel: String? = null

        fun emitDraft() {
            val num = currentNum ?: return
            val stem = stemLines.joinToString("\n").trim()
            val cleanOpts = options.mapValues { it.value.toString().trim() }
                .filterValues { it.isNotEmpty() }
            if (stem.isNotEmpty() && cleanOpts.size >= 2) {
                results.add(RawQuestionDraft(number = num, stem = stem, options = cleanOpts))
            }
            currentNum = null
            stemLines.clear()
            options.clear()
            lastOptionLabel = null
        }

        rawText.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach

            val qMatch = parseQuestionStart(
                line = line,
                currentQuestionNumber = currentNum,
                currentOptionsCount = options.size,
                hasStemLines = stemLines.isNotEmpty()
            )
            if (qMatch != null) {
                emitDraft()
                currentNum = qMatch.first
                if (qMatch.second.isNotEmpty()) {
                    val (leadingStem, inlineOpts) = splitStemAndInlineOptions(qMatch.second)
                    if (leadingStem.isNotEmpty()) stemLines.add(leadingStem)
                    inlineOpts.forEach { (lbl, txt) ->
                        options[lbl] = StringBuilder(txt)
                        lastOptionLabel = lbl
                    }
                }
                return@forEach
            }

            if (currentNum != null) {
                val (leading, parsedOpts) = splitStemAndInlineOptions(
                    line,
                    expectedMinLabel = lastOptionLabel?.firstOrNull()?.plus(1)
                )
                if (parsedOpts.isNotEmpty()) {
                    if (leading.isNotEmpty()) {
                        if (lastOptionLabel != null) {
                            options[lastOptionLabel]?.append(' ')?.append(leading)
                        } else {
                            stemLines.add(leading)
                        }
                    }
                    parsedOpts.forEach { (lbl, txt) ->
                        options[lbl] = StringBuilder(txt)
                        lastOptionLabel = lbl
                    }
                } else if (lastOptionLabel != null) {
                    options[lastOptionLabel]?.append(' ')?.append(line)
                } else {
                    stemLines.add(line)
                }
            }
        }
        emitDraft()
        return results
    }

    private fun parseQuestionStart(
        line: String,
        currentQuestionNumber: Int?,
        currentOptionsCount: Int,
        hasStemLines: Boolean
    ): Pair<Int, String>? {
        val wordMatch = questionWordStartRegex.matchEntire(line)
        if (wordMatch != null) {
            val num = wordMatch.groupValues[1].toIntOrNull() ?: return null
            if (num !in 1..400) return null
            return num to wordMatch.groupValues[2].trim()
        }

        val standaloneMatch = standaloneQuestionNumRegex.matchEntire(line)
        if (standaloneMatch != null) {
            val num = standaloneMatch.groupValues[1].toIntOrNull() ?: return null
            if (num !in 1..400) return null
            // Avoid accidentally splitting a math line like "2." when we already have an empty stem
            val canStart = currentQuestionNumber == null ||
                currentOptionsCount >= 2 ||
                !hasStemLines ||
                num == currentQuestionNumber + 1 ||
                (num == 1 && currentQuestionNumber >= 5)
            return if (canStart) num to "" else null
        }

        val numMatch = numericQuestionStartRegex.matchEntire(line) ?: return null
        val num = numMatch.groupValues[1].toIntOrNull() ?: return null
        if (num !in 1..400) return null
        val sep = numMatch.groupValues[2]
        val remainder = numMatch.groupValues[3].trim()
        if (remainder.isEmpty()) return num to ""
        // Reject arithmetic expressions like "2 - 1 = 1" or "3 - x"
        if (sep == "-" || sep == "–") {
            if (Regex("""^[=+*/]""").containsMatchIn(remainder)) return null
            if (Regex("""^\d+\s*[=+\-*/]""").containsMatchIn(remainder)) return null
        }
        // Reject Roman-numeral / decimal / date / sentence continuation when inside an optionless stem
        val looksLikeExpectedContinuation = currentQuestionNumber != null &&
            currentOptionsCount < 2 &&
            hasStemLines &&
            num != currentQuestionNumber + 1 &&
            !(num == 1 && currentQuestionNumber >= 5)
        if (looksLikeExpectedContinuation) return null

        return num to remainder
    }

    /**
     * Splits either pure option lines ("A) x B) y C) z D) w E) t") or lines where stem ends and
     * options start ("Sonuç kaçtır? A) 1 B) 2 C) 3 D) 4"). Preserves ascending label order.
     */
    internal fun splitStemAndInlineOptions(
        line: String,
        expectedMinLabel: Char? = null
    ): Pair<String, List<Pair<String, String>>> {
        val rawMatches = optionMarkerRegex.findAll(line).toList()
        if (rawMatches.isEmpty()) {
            // Check simple standalone single option fallback
            val single = singleOptionLineRegex.matchEntire(line)
            return if (single != null) {
                "" to listOf(single.groupValues[1] to single.groupValues[2].trim())
            } else {
                line to emptyList()
            }
        }

        // Choose valid ascending option label markers starting with 'A' (or continuing expectedMinLabel)
        val validMatches = mutableListOf<MatchResult>()
        val firstLabel = rawMatches.first().groupValues[1].first()
        val startsWithLineStart = rawMatches.first().range.first == 0

        if (startsWithLineStart && (rawMatches.size >= 2 || expectedMinLabel == null || firstLabel >= expectedMinLabel - 1)) {
            var lastChar: Char? = null
            for (m in rawMatches) {
                val ch = m.groupValues[1].first()
                if (lastChar == null || ch > lastChar) {
                    validMatches.add(m)
                    lastChar = ch
                }
            }
        } else {
            // Inline options appended to stem: require at least A) ... B) ... in ascending sequence
            val aIndex = rawMatches.indexOfFirst { it.groupValues[1] == "A" }
            if (aIndex >= 0) {
                var lastChar: Char? = null
                for (i in aIndex until rawMatches.size) {
                    val m = rawMatches[i]
                    val ch = m.groupValues[1].first()
                    if (lastChar == null || ch > lastChar) {
                        validMatches.add(m)
                        lastChar = ch
                    }
                }
                if (validMatches.size < 2) validMatches.clear()
            }
        }

        if (validMatches.isEmpty()) {
            return line to emptyList()
        }

        val leadingStem = line.substring(0, validMatches.first().range.first).trim()
        val opts = validMatches.mapIndexed { idx, m ->
            val label = m.groupValues[1]
            val bodyStart = m.range.last + 1
            val bodyEnd = if (idx < validMatches.lastIndex) validMatches[idx + 1].range.first else line.length
            val body = line.substring(bodyStart, bodyEnd).trim()
            label to body
        }.filter { it.second.isNotEmpty() }

        // If line only matched "A. word" mid-sentence and body is empty, treat as plain text
        if (opts.isEmpty()) return line to emptyList()
        return leadingStem to opts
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
                        val isNewSectionHeading = TurkishExamCatalog.matchUnitHeading(line) != null ||
                            TurkishExamCatalog.matchTopicHeading(line) != null ||
                            TurkishExamCatalog.matchTestHeading(line) != null ||
                            TurkishExamCatalog.matchExamHeading(line) != null
                        val lineContainsPairs = compactAnswerPairRegex.containsMatchIn(line)
                        val isNewQuestion = numericQuestionStartRegex.matches(line) &&
                            !isCompactAnswerStrip(line) &&
                            !lineContainsPairs
                        val isSubjectInKey = TurkishExamCatalog.matchSubjectHeading(line) != null
                        if ((isNewSectionHeading && !lineContainsPairs) || isNewQuestion) {
                            inAnswerKeyBlock = false
                        } else if (isSubjectInKey || lineContainsPairs || Regex("""(?i)^(test|deneme)\s*\d+$""").matches(line)) {
                            answerKeyLineKeys.add(packLineKey(pageIdx, lineIdx))
                            answerKeyBuffer.append('\n').append(line)
                        } else {
                            inAnswerKeyBlock = false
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

        // 2. Second streaming pass: universal state machine directly over pages
        val sections = mutableListOf<SectionEntity>()
        val questions = mutableListOf<QuestionEntity>()

        var currentUnitId: String? = null
        var currentTopicId: String? = null
        var currentSubject = "Genel"
        var currentQuestionContainer: SectionEntity? = null
        var lastFlushedQuestionNumInContainer = 0
        var unnamedTestCounterBySubject = mutableMapOf<String, Int>()
        var orderCounter = 0

        var activePassageLines = mutableListOf<String>()
        var activePassageRange: IntRange? = null
        var awaitingPassageBody = false

        var currentQuestionNumber: Int? = null
        val currentQuestionLines = mutableListOf<String>()
        val currentOptions = linkedMapOf<String, StringBuilder>()
        val currentQuestionPages = linkedSetOf<ExtractedDocumentPage>()
        var lastOptionLabel: String? = null

        val studyBuffer = mutableListOf<String>()
        var studyTitle: String? = null

        var detectedExamCount = 0
        var detectedStudyCount = 0
        var isInsideExplicitExam = false

        fun ensureContainerSection(isExam: Boolean = isInsideExplicitExam): SectionEntity {
            currentQuestionContainer?.let { return it }
            val secId = "sec_${UUID.randomUUID()}"
            val titleForContainer = if (isExam) {
                if (currentSubject != "Genel") currentSubject else "1. Deneme"
            } else if (currentSubject != "Genel") {
                val count = (unnamedTestCounterBySubject[currentSubject] ?: 0) + 1
                unnamedTestCounterBySubject[currentSubject] = count
                if (count == 1) currentSubject else "$currentSubject - Test $count"
            } else {
                val count = (unnamedTestCounterBySubject["Genel"] ?: 0) + 1
                unnamedTestCounterBySubject["Genel"] = count
                "Test $count"
            }
            val section = SectionEntity(
                id = secId,
                bookId = bookId,
                parentSectionId = currentTopicId ?: currentUnitId,
                type = if (isExam) SectionType.EXAM.name else SectionType.TEST.name,
                subjectName = currentSubject,
                title = titleForContainer,
                orderIndex = orderCounter++,
                hasAnswerKey = false,
                questionCount = 0
            )
            sections.add(section)
            currentQuestionContainer = section
            lastFlushedQuestionNumInContainer = 0
            return section
        }

        fun emitQuestionEntity(
            qNum: Int,
            rawQText: String,
            optionsMap: Map<String, String>,
            container: SectionEntity,
            questionPages: Set<ExtractedDocumentPage>,
            sharedTextOverride: String? = null
        ) {
            val normalized = TurkishExamTextNormalizer.normalizeQuestion(
                rawText = rawQText,
                mathStyle = mathStyle,
                highlightNegativeStem = highlightNegativeStem
            )

            val optionList = listOf("A", "B", "C", "D", "E").mapNotNull { label ->
                val rawOpt = optionsMap[label]?.trim()
                if (rawOpt.isNullOrEmpty()) null else {
                    QuestionOption(
                        label = label,
                        displayText = rawOpt,
                        spokenText = TurkishExamTextNormalizer.normalizeOption(rawOpt, mathStyle)
                    )
                }
            }

            val sharedText = sharedTextOverride ?: if (activePassageRange != null && qNum in activePassageRange!! && activePassageLines.isNotEmpty()) {
                activePassageLines.joinToString("\n").trim()
            } else {
                null
            }
            val sharedSpoken = sharedText?.let {
                TurkishExamTextNormalizer.normalizeQuestion(it, mathStyle, false).spokenText
            }

            val pageFigures = questionPages.flatMap { it.figurePaths }.distinct()
            val mentionsVisual = visualHintRegex.containsMatchIn(rawQText)
            val hasFigure = pageFigures.isNotEmpty() || mentionsVisual
            val croppedFigurePath = if (hasFigure) pageFigures.firstOrNull() else null

            val confidence = buildConfidence(
                questionLength = rawQText.length,
                optionCount = optionList.size,
                hasAnswerKey = false, // updated after full answer key resolution pass
                usedOcr = questionPages.any { it.usedOcr }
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
                    correctOptionIndex = null,
                    hasVisualFigure = hasFigure,
                    croppedFigurePath = croppedFigurePath,
                    isNegativeStem = normalized.isNegativeStem,
                    parseConfidence = confidence
                )
            )
            lastFlushedQuestionNumInContainer = qNum
        }

        fun flushStudyNote() {
            val content = studyBuffer.joinToString("\n").trim()
            if (content.length >= 60) {
                // HARD INVARIANT: Never classify a block with >= 2 numbered questions & options as STUDY_NOTE
                if (looksLikeQuestionBlock(content)) {
                    val rescued = extractFlatQuestionsFallback(content)
                    if (rescued.isNotEmpty()) {
                        val container = ensureContainerSection()
                        rescued.forEach { draft ->
                            emitQuestionEntity(
                                qNum = draft.number,
                                rawQText = draft.stem,
                                optionsMap = draft.options,
                                container = container,
                                questionPages = emptySet()
                            )
                        }
                        studyBuffer.clear()
                        studyTitle = null
                        return
                    }
                }

                val noteId = "sec_${UUID.randomUUID()}"
                val spoken = TurkishExamTextNormalizer.normalizeQuestion(
                    rawText = content,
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
                        studyContentDisplay = content,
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
            val optionsMap = currentOptions.mapValues { it.value.toString().trim() }
            emitQuestionEntity(
                qNum = qNum,
                rawQText = rawQText,
                optionsMap = optionsMap,
                container = container,
                questionPages = currentQuestionPages.toSet()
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

                // 1. Exam heading ("1. Deneme", "TYT Deneme 1", "Genel Deneme Sınavı")
                val examTitle = TurkishExamCatalog.matchExamHeading(line)
                if (examTitle != null) {
                    flushQuestion()
                    flushStudyNote()
                    detectedExamCount++
                    isInsideExplicitExam = true
                    currentQuestionContainer = null
                    lastFlushedQuestionNumInContainer = 0
                    activePassageRange = null
                    activePassageLines.clear()
                    awaitingPassageBody = false
                    // Keep the exam header as a container ONLY if subjects don't immediately subdivide it
                    val secId = "sec_${UUID.randomUUID()}"
                    val examSec = SectionEntity(
                        id = secId,
                        bookId = bookId,
                        parentSectionId = currentTopicId ?: currentUnitId,
                        type = SectionType.EXAM.name,
                        subjectName = currentSubject,
                        title = examTitle,
                        orderIndex = orderCounter++
                    )
                    sections.add(examSec)
                    currentQuestionContainer = examSec
                    return@forEach
                }

                // 2. Unit heading ("1. ÜNİTE: ...", "BÖLÜM 1: ...")
                val unitTitle = TurkishExamCatalog.matchUnitHeading(line)
                if (unitTitle != null) {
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
                            title = unitTitle,
                            orderIndex = orderCounter++
                        )
                    )
                    currentUnitId = unitId
                    currentTopicId = null
                    currentQuestionContainer = null
                    lastFlushedQuestionNumInContainer = 0
                    isInsideExplicitExam = false
                    return@forEach
                }

                // 3. Topic heading ("KONU: ...", "KONU ANLATIMI: ...")
                val topicTitle = TurkishExamCatalog.matchTopicHeading(line)
                if (topicTitle != null) {
                    flushQuestion()
                    flushStudyNote()
                    val topicId = "sec_${UUID.randomUUID()}"
                    sections.add(
                        SectionEntity(
                            id = topicId,
                            bookId = bookId,
                            parentSectionId = currentUnitId,
                            type = SectionType.TOPIC.name,
                            subjectName = currentSubject,
                            title = topicTitle,
                            orderIndex = orderCounter++
                        )
                    )
                    currentTopicId = topicId
                    studyTitle = topicTitle
                    currentQuestionContainer = null
                    lastFlushedQuestionNumInContainer = 0
                    return@forEach
                }

                // 4. Test heading ("Test 1", "Kazanım Testi 1", "Tarama Testi", "Ünite Değerlendirme Testi")
                val testTitle = TurkishExamCatalog.matchTestHeading(line)
                if (testTitle != null) {
                    flushQuestion()
                    flushStudyNote()
                    val secId = "sec_${UUID.randomUUID()}"
                    val testSec = SectionEntity(
                        id = secId,
                        bookId = bookId,
                        parentSectionId = currentTopicId ?: currentUnitId,
                        type = SectionType.TEST.name,
                        subjectName = currentSubject,
                        title = testTitle,
                        orderIndex = orderCounter++
                    )
                    sections.add(testSec)
                    currentQuestionContainer = testSec
                    lastFlushedQuestionNumInContainer = 0
                    activePassageRange = null
                    activePassageLines.clear()
                    awaitingPassageBody = false
                    isInsideExplicitExam = false
                    return@forEach
                }

                // 5. Universal Turkish Exam Subject Heading ("Genel Yetenek", "Genel Kültür", "Temel Matematik", etc.)
                val matchedSubject = TurkishExamCatalog.matchSubjectHeading(line)
                if (matchedSubject != null) {
                    val isSameSubjectRepeat = matchedSubject.equals(currentSubject, ignoreCase = true)
                    val sameOrIncompleteSplit = currentQuestionNumber != null &&
                        currentOptions.size < 4 &&
                        (isSameSubjectRepeat || currentSubject == "Genel" || currentOptions.isEmpty())
                    val keepingPassageAlive = awaitingPassageBody &&
                        (isSameSubjectRepeat || currentSubject == "Genel")

                    if (isSameSubjectRepeat && (currentQuestionContainer != null || currentQuestionNumber != null || awaitingPassageBody)) {
                        // Running page header repeating the active subject — do not split or duplicate section
                        return@forEach
                    }

                    if (!sameOrIncompleteSplit && !keepingPassageAlive) {
                        flushQuestion()
                        flushStudyNote()
                        currentQuestionContainer = null
                        lastFlushedQuestionNumInContainer = 0
                        activePassageRange = null
                        activePassageLines.clear()
                        awaitingPassageBody = false
                    }
                    currentSubject = matchedSubject
                    return@forEach
                }

                // 6. Shared passage header ("12. ve 13. soruları aşağıdaki metne göre...")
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

                // 7. Question start (handles standalone "1.", "1 )", "1-", "Soru 1", inline options on same line)
                val qStart = parseQuestionStart(
                    line = line,
                    currentQuestionNumber = currentQuestionNumber,
                    currentOptionsCount = currentOptions.size,
                    hasStemLines = currentQuestionLines.isNotEmpty()
                )
                if (qStart != null) {
                    val (qNum, remainder) = qStart
                    // Flush current question first so lastFlushedQuestionNumInContainer reflects previous question
                    flushQuestion()
                    // Detect question-number reset (e.g. 1..30 -> 1..30) and automatically start a new folder/test
                    if (qNum == 1 && lastFlushedQuestionNumInContainer >= 5) {
                        flushStudyNote()
                        currentQuestionContainer = null
                        lastFlushedQuestionNumInContainer = 0
                        activePassageRange = null
                        activePassageLines.clear()
                    }
                    awaitingPassageBody = false
                    currentQuestionNumber = qNum
                    currentQuestionPages.add(page)
                    if (remainder.isNotEmpty()) {
                        val (leadingStem, inlineOpts) = splitStemAndInlineOptions(remainder)
                        if (leadingStem.isNotEmpty()) {
                            currentQuestionLines.add(leadingStem)
                        }
                        inlineOpts.forEach { (label, body) ->
                            currentOptions[label] = StringBuilder(body)
                            lastOptionLabel = label
                        }
                    }
                    return@forEach
                }

                // 8. Collecting shared passage body before first linked question
                if (awaitingPassageBody) {
                    activePassageLines.add(line)
                    return@forEach
                }

                // 9. Inside active question -> parse vertical or inline options, or append to stem
                if (currentQuestionNumber != null) {
                    currentQuestionPages.add(page)
                    val (leading, parsedOpts) = splitStemAndInlineOptions(
                        line = line,
                        expectedMinLabel = lastOptionLabel?.firstOrNull()?.plus(1)
                    )
                    if (parsedOpts.isNotEmpty()) {
                        if (leading.isNotEmpty()) {
                            if (lastOptionLabel != null) {
                                currentOptions[lastOptionLabel]?.append(' ')?.append(leading)
                            } else {
                                currentQuestionLines.add(leading)
                            }
                        }
                        parsedOpts.forEach { (label, body) ->
                            currentOptions[label] = StringBuilder(body)
                            lastOptionLabel = label
                        }
                    } else if (lastOptionLabel != null) {
                        currentOptions[lastOptionLabel]?.append(' ')?.append(line)
                    } else {
                        currentQuestionLines.add(line)
                    }
                } else {
                    // Outside question -> accumulate study note text (guarded on flushStudyNote!)
                    studyBuffer.add(line)
                }
            }
        }

        flushQuestion()
        flushStudyNote()

        // 3. Flat fallback extractor: if state machine found 0 questions, rescue any valid questions under "Test 1"
        if (questions.isEmpty()) {
            val allNonKeyText = buildString {
                for (pageIdx in pages.indices) {
                    var lineIdx = 0
                    pages[pageIdx].text.lineSequence().forEach { rawLine ->
                        val key = packLineKey(pageIdx, lineIdx)
                        lineIdx++
                        if (key !in answerKeyLineKeys) {
                            appendLine(rawLine)
                        }
                    }
                }
            }
            val rescued = extractFlatQuestionsFallback(allNonKeyText)
            if (rescued.isNotEmpty()) {
                sections.removeAll { it.type == SectionType.STUDY_NOTE.name && looksLikeQuestionBlock(it.studyContentDisplay) }
                val secId = "sec_${UUID.randomUUID()}"
                val fallbackTest = SectionEntity(
                    id = secId,
                    bookId = bookId,
                    parentSectionId = null,
                    type = SectionType.TEST.name,
                    subjectName = if (currentSubject != "Genel") currentSubject else "Genel",
                    title = "Test 1",
                    orderIndex = orderCounter++
                )
                sections.add(fallbackTest)
                rescued.forEach { draft ->
                    emitQuestionEntity(
                        qNum = draft.number,
                        rawQText = draft.stem,
                        optionsMap = draft.options,
                        container = fallbackTest,
                        questionPages = pages.toSet()
                    )
                }
            }
        }

        // 4. Resolve answer keys across sections (section-specific key -> subject key -> continuous/global fallback)
        val sectionsById = sections.associateBy { it.id }
        val sectionOrderOffsets = mutableMapOf<String, Int>()
        var runningOffset = 0
        sections.forEach { sec ->
            val secCount = questions.count { it.sectionId == sec.id }
            if (secCount > 0) {
                sectionOrderOffsets[sec.id] = runningOffset
                runningOffset += secCount
            }
        }
        val hasMultiSectionKeys = parsedAnswerKey.byTestName.size > 1
        val resolvedQuestions = questions.map { q ->
            val sec = sectionsById[q.sectionId]
            val correctIdx = resolveAnswerForQuestion(
                qNum = q.questionNumber,
                section = sec,
                parsedAnswerKey = parsedAnswerKey,
                offsetBeforeSection = sectionOrderOffsets[q.sectionId] ?: 0,
                hasMultiSectionKeys = hasMultiSectionKeys
            )
            val optionCount = runCatching {
                json.decodeFromString<List<QuestionOption>>(q.optionsJson).size
            }.getOrDefault(0)
            val updatedConf = buildConfidence(
                questionLength = q.displayText.length,
                optionCount = optionCount,
                hasAnswerKey = correctIdx != null,
                usedOcr = q.parseConfidence <= 0.86f
            )
            q.copy(
                correctOptionIndex = correctIdx,
                parseConfidence = updatedConf
            )
        }

        // 5. Update section counts & filter empty containers
        val questionCountBySection = resolvedQuestions.groupingBy { it.sectionId }.eachCount()
        val keyPresentBySection = resolvedQuestions.groupBy { it.sectionId }.mapValues { (_, qs) ->
            qs.any { it.correctOptionIndex != null }
        }
        val finalizedSections = sections.map { sec ->
            sec.copy(
                questionCount = questionCountBySection[sec.id] ?: sec.questionCount,
                hasAnswerKey = keyPresentBySection[sec.id] ?: false
            )
        }.filter { sec ->
            when (sec.type) {
                SectionType.STUDY_NOTE.name -> sec.studyContentDisplay.isNotBlank() && !looksLikeQuestionBlock(sec.studyContentDisplay)
                SectionType.TEST.name, SectionType.EXAM.name -> sec.questionCount > 0
                else -> true
            }
        }

        val finalStudyCount = finalizedSections.count { it.type == SectionType.STUDY_NOTE.name }
        val finalExamCount = finalizedSections.count { it.type == SectionType.EXAM.name }
        val bookType = when {
            finalStudyCount > 0 && resolvedQuestions.isNotEmpty() -> BookType.HYBRID_STUDY_TEST
            finalExamCount > 0 || detectedExamCount > 0 -> BookType.PRACTICE_EXAM
            else -> BookType.QUESTION_BANK
        }

        val hasAnyKey = resolvedQuestions.any { it.correctOptionIndex != null }
        val avgConfidence = if (resolvedQuestions.isEmpty()) 1.0f else resolvedQuestions.map { it.parseConfidence }.average().toFloat()

        val book = BookEntity(
            id = bookId,
            title = title.ifBlank { "İçe Aktarılan Kitap" },
            bookType = bookType.name,
            sourceFormat = sourceFormat.uppercase(Locale.ROOT),
            totalPages = pages.size,
            totalQuestions = resolvedQuestions.size,
            hasAnswerKey = hasAnyKey,
            isSample = false,
            averageConfidence = avgConfidence
        )

        return ParsedBookResult(
            book = book,
            sections = finalizedSections,
            questions = resolvedQuestions
        )
    }

    internal fun resolveAnswerForQuestion(
        qNum: Int,
        section: SectionEntity?,
        parsedAnswerKey: ParsedAnswerKey,
        offsetBeforeSection: Int,
        hasMultiSectionKeys: Boolean
    ): Int? {
        if (section != null && parsedAnswerKey.byTestName.isNotEmpty()) {
            val titleKey = AnswerKeyParser.normalizeSectionLookupKey(section.title)
            val subjectKey = AnswerKeyParser.normalizeSectionLookupKey(section.subjectName)
            val exactMap = parsedAnswerKey.byTestName[titleKey]
                ?: parsedAnswerKey.byTestName[subjectKey]
                ?: parsedAnswerKey.byTestName.entries.firstOrNull { (k, _) ->
                    titleKey.contains(k) || k.contains(titleKey) ||
                        (subjectKey.isNotEmpty() && subjectKey != "GENEL" && (subjectKey.contains(k) || k.contains(subjectKey)))
                }?.value
            if (exactMap != null) {
                exactMap[qNum]?.let { return it }
            }
        }
        val continuousKey = offsetBeforeSection + qNum
        if (hasMultiSectionKeys) {
            return parsedAnswerKey.globalAnswers[continuousKey]
                ?: parsedAnswerKey.sequentialAnswers.getOrNull(continuousKey - 1)
        }
        return parsedAnswerKey.globalAnswers[qNum]
            ?: parsedAnswerKey.globalAnswers[continuousKey]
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
