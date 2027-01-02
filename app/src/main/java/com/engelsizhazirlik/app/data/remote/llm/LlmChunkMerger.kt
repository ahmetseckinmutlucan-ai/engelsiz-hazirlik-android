package com.engelsizhazirlik.app.data.remote.llm

import com.engelsizhazirlik.app.data.local.BookEntity
import com.engelsizhazirlik.app.data.local.QuestionEntity
import com.engelsizhazirlik.app.data.local.SectionEntity
import com.engelsizhazirlik.app.domain.model.BookType
import com.engelsizhazirlik.app.domain.model.MathSpeechStyle
import com.engelsizhazirlik.app.domain.model.QuestionOption
import com.engelsizhazirlik.app.domain.model.SectionType
import com.engelsizhazirlik.app.parser.AnswerKeyParser
import com.engelsizhazirlik.app.parser.BookStructureParser
import com.engelsizhazirlik.app.parser.ExtractedDocumentPage
import com.engelsizhazirlik.app.parser.ParsedAnswerKey
import com.engelsizhazirlik.app.parser.ParsedBookResult
import com.engelsizhazirlik.app.parser.TurkishExamCatalog
import com.engelsizhazirlik.app.parser.TurkishExamTextNormalizer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale
import java.util.UUID

/**
 * Merges sequential chunked LLM parsing results (and any per-chunk local fallback results)
 * into a single normalized ParsedBookResult while preserving Turkish exam subject folders,
 * detecting question-number resets, resolving answer keys, and forbidding STUDY_NOTE for question blocks.
 */
object LlmChunkMerger {

    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    fun merge(
        title: String,
        sourceFormat: String,
        rawPages: List<ExtractedDocumentPage>,
        chunkOutcomes: List<Result<LlmChunkParseResult>>,
        chunkPageGroups: List<List<ExtractedDocumentPage>>,
        mathStyle: MathSpeechStyle,
        highlightNegativeStem: Boolean
    ): ParsedBookResult {
        val bookId = "book_${UUID.randomUUID()}"

        val unitIdByTitle = linkedMapOf<String, String>()
        val topicIdByKey = linkedMapOf<String, String>()
        val sections = mutableListOf<SectionEntity>()
        val sectionById = linkedMapOf<String, SectionEntity>()
        val sectionIdByKey = linkedMapOf<String, String>()
        val lastNumberBySectionId = mutableMapOf<String, Int>()
        val resetSplitCountByBaseKey = mutableMapOf<String, Int>()
        val questions = mutableListOf<QuestionEntity>()
        val studyNotes = mutableListOf<SectionEntity>()
        var orderCounter = 0

        val mergedSectionKeys = linkedMapOf<String, MutableMap<Int, Int>>()
        val mergedGlobalKeys = linkedMapOf<Int, Int>()
        val transcriptBuffersBySectionId = linkedMapOf<String, StringBuilder>()

        // Seed answer keys from raw extracted pages first (reliable cross-check)
        val rawAnswerKeyBuffer = rawPages.joinToString("\n") { it.text }
        val rawParsedKey = AnswerKeyParser.parse(rawAnswerKeyBuffer)
        rawParsedKey.byTestName.forEach { (secKey, answers) ->
            mergedSectionKeys.getOrPut(secKey) { linkedMapOf() }.putAll(answers)
        }
        mergedGlobalKeys.putAll(rawParsedKey.globalAnswers)

        fun appendTranscript(sectionId: String, text: String) {
            val clean = text.trim()
            if (clean.isEmpty()) return
            val sb = transcriptBuffersBySectionId.getOrPut(sectionId) { StringBuilder() }
            if (sb.isNotEmpty()) sb.append("\n\n")
            sb.append(clean)
        }

        fun ensureUnit(unitTitle: String?, subject: String): String? {
            val clean = unitTitle?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val key = clean.uppercase(Locale.forLanguageTag("tr-TR"))
            unitIdByTitle[key]?.let { return it }
            val id = "sec_${UUID.randomUUID()}"
            val entity = SectionEntity(
                id = id,
                bookId = bookId,
                parentSectionId = null,
                type = SectionType.UNIT.name,
                subjectName = subject,
                title = clean,
                orderIndex = orderCounter++
            )
            sections.add(entity)
            sectionById[id] = entity
            unitIdByTitle[key] = id
            return id
        }

        fun ensureTopic(topicTitle: String?, unitId: String?, subject: String): String? {
            val clean = topicTitle?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val key = "${unitId.orEmpty()}|${clean.uppercase(Locale.forLanguageTag("tr-TR"))}"
            topicIdByKey[key]?.let { return it }
            val id = "sec_${UUID.randomUUID()}"
            val entity = SectionEntity(
                id = id,
                bookId = bookId,
                parentSectionId = unitId,
                type = SectionType.TOPIC.name,
                subjectName = subject,
                title = clean,
                orderIndex = orderCounter++
            )
            sections.add(entity)
            sectionById[id] = entity
            topicIdByKey[key] = id
            return id
        }

        fun resolveContainer(
            rawTitle: String?,
            rawSubject: String?,
            rawType: String?,
            unitId: String?,
            topicId: String?,
            questionNumber: Int
        ): SectionEntity {
            val canonicalSubject = TurkishExamCatalog.canonicalizeSectionOrSubject(
                rawSubject?.takeIf { it.isNotBlank() }
                    ?: rawTitle?.takeIf { TurkishExamCatalog.matchSubjectHeading(it) != null }
                    ?: "Genel"
            )
            val resolvedTitle = rawTitle?.trim()?.takeIf { it.isNotEmpty() }
                ?: if (canonicalSubject != "Genel") canonicalSubject else "Test 1"
            val sectionType = if (rawType.equals("EXAM", ignoreCase = true) ||
                TurkishExamCatalog.matchExamHeading(resolvedTitle) != null
            ) {
                SectionType.EXAM.name
            } else {
                SectionType.TEST.name
            }

            val baseKey = "${unitId.orEmpty()}|${topicId.orEmpty()}|${AnswerKeyParser.normalizeSectionLookupKey(resolvedTitle)}"
            var currentSplit = resetSplitCountByBaseKey[baseKey] ?: 1
            var effectiveKey = if (currentSplit == 1) baseKey else "$baseKey#$currentSplit"
            var existingId = sectionIdByKey[effectiveKey]
            val prevNum = existingId?.let { lastNumberBySectionId[it] } ?: 0

            // Split cleanly into a new test folder when numbering resets (e.g. 30 -> 1)
            if (existingId != null && questionNumber == 1 && prevNum >= 5) {
                currentSplit += 1
                resetSplitCountByBaseKey[baseKey] = currentSplit
                effectiveKey = "$baseKey#$currentSplit"
                existingId = null
            }

            if (existingId != null) {
                sectionById[existingId]?.let { return it }
            }

            val finalTitle = if (currentSplit == 1) resolvedTitle else "$resolvedTitle - Test $currentSplit"
            val id = "sec_${UUID.randomUUID()}"
            val entity = SectionEntity(
                id = id,
                bookId = bookId,
                parentSectionId = topicId ?: unitId,
                type = sectionType,
                subjectName = canonicalSubject,
                title = finalTitle,
                orderIndex = orderCounter++
            )
            sections.add(entity)
            sectionById[id] = entity
            sectionIdByKey[effectiveKey] = id
            return entity
        }

        fun addQuestionFromLlm(
            q: LlmStructuredQuestion,
            defaultSectionTitle: String?,
            defaultSubject: String?,
            defaultType: String?,
            defaultUnit: String?,
            defaultTopic: String?,
            chunkPages: List<ExtractedDocumentPage>
        ): String? {
            val stem = q.questionText.trim()
            if (stem.isEmpty()) return null

            val subject = TurkishExamCatalog.canonicalizeSectionOrSubject(
                q.subjectName ?: defaultSubject ?: "Genel"
            )
            val unitId = ensureUnit(q.unitTitle ?: defaultUnit, subject)
            val topicId = ensureTopic(q.topicTitle ?: defaultTopic, unitId, subject)
            val container = resolveContainer(
                rawTitle = q.sectionTitle ?: defaultSectionTitle,
                rawSubject = subject,
                rawType = q.sectionType ?: defaultType,
                unitId = unitId,
                topicId = topicId,
                questionNumber = q.number
            )

            val normalized = TurkishExamTextNormalizer.normalizeQuestion(
                rawText = stem,
                mathStyle = mathStyle,
                highlightNegativeStem = highlightNegativeStem
            )
            val optionList = listOf("A", "B", "C", "D", "E").mapNotNull { label ->
                val rawOpt = q.options.entries
                    .firstOrNull { it.key.trim().uppercase(Locale.ROOT).startsWith(label) }
                    ?.value?.trim()
                if (rawOpt.isNullOrEmpty()) null else {
                    QuestionOption(
                        label = label,
                        displayText = rawOpt,
                        spokenText = TurkishExamTextNormalizer.normalizeOption(rawOpt, mathStyle)
                    )
                }
            }
            val llmCorrect = q.correctOption?.trim()?.uppercase(Locale.ROOT)
                ?.firstOrNull()?.takeIf { it in 'A'..'E' }?.let { it - 'A' }
            val sharedText = q.sharedPassageText?.trim()?.takeIf { it.isNotEmpty() }
            val sharedSpoken = sharedText?.let {
                TurkishExamTextNormalizer.normalizeQuestion(it, mathStyle, false).spokenText
            }
            val figurePath = chunkPages.flatMap { it.figurePaths }.firstOrNull()

            questions.add(
                QuestionEntity(
                    id = "q_${UUID.randomUUID()}",
                    bookId = bookId,
                    sectionId = container.id,
                    questionNumber = q.number.coerceAtLeast(1),
                    displayText = normalized.displayText,
                    spokenText = normalized.spokenText,
                    sharedPassageText = sharedText,
                    sharedPassageSpoken = sharedSpoken,
                    questionStemOnlySpoken = normalized.stemOnlySpoken,
                    optionsJson = json.encodeToString(optionList),
                    correctOptionIndex = llmCorrect,
                    hasVisualFigure = q.hasVisualFigure || figurePath != null,
                    croppedFigurePath = if (q.hasVisualFigure) figurePath else null,
                    isNegativeStem = normalized.isNegativeStem,
                    parseConfidence = if (optionList.size >= 4) 0.96f else 0.72f
                )
            )
            lastNumberBySectionId[container.id] = q.number
            return container.id
        }

        // Process each chunk in page order; fallback to Tier 1 parser for any failed/empty chunk
        chunkOutcomes.forEachIndexed { idx, outcome ->
            val chunkPages = chunkPageGroups.getOrElse(idx) { emptyList() }
            val chunkResult = outcome.getOrNull()
            val touchedSectionIds = linkedSetOf<String>()

            if (chunkResult != null &&
                (chunkResult.sections.isNotEmpty() ||
                    chunkResult.questions.isNotEmpty() ||
                    chunkResult.studyNotes.isNotEmpty() ||
                    !chunkResult.transcript.isNullOrBlank() ||
                    chunkResult.answerKeys.isNotEmpty() ||
                    chunkResult.globalAnswerKeys.isNotEmpty())
            ) {
                // Collect answer keys returned by LLM
                chunkResult.answerKeys.forEach { (rawSec, map) ->
                    val key = AnswerKeyParser.normalizeSectionLookupKey(rawSec)
                    val target = mergedSectionKeys.getOrPut(key) { linkedMapOf() }
                    map.forEach { (num, letter) ->
                        letter.trim().uppercase(Locale.ROOT).firstOrNull()?.takeIf { it in 'A'..'E' }?.let {
                            target[num] = it - 'A'
                        }
                    }
                }
                chunkResult.globalAnswerKeys.forEach { (num, letter) ->
                    letter.trim().uppercase(Locale.ROOT).firstOrNull()?.takeIf { it in 'A'..'E' }?.let {
                        mergedGlobalKeys.putIfAbsent(num, it - 'A')
                    }
                }

                // Extract spoken answer keys from chunk transcript when present
                val chunkTranscript = chunkResult.transcript?.trim().orEmpty()
                val normalizedTranscript = if (chunkTranscript.isNotEmpty()) {
                    com.engelsizhazirlik.app.parser.AudioTranscriptNormalizer.normalizeWithAnswerKeySplit(chunkTranscript)
                } else null
                if (normalizedTranscript != null && normalizedTranscript.extractedAnswerKeyText.isNotBlank()) {
                    val parsedFromTranscript = AnswerKeyParser.parse(normalizedTranscript.extractedAnswerKeyText)
                    parsedFromTranscript.byTestName.forEach { (secKey, answers) ->
                        mergedSectionKeys.getOrPut(secKey) { linkedMapOf() }.putAll(answers)
                    }
                    parsedFromTranscript.globalAnswers.forEach { (num, idxAns) ->
                        mergedGlobalKeys.putIfAbsent(num, idxAns)
                    }
                }

                // Study notes (strictly reject any note that actually contains 2+ questions & options)
                chunkResult.studyNotes.forEach { note ->
                    val content = note.content.trim()
                    if (content.length < 40) return@forEach
                    if (BookStructureParser.looksLikeQuestionBlock(content)) {
                        val rescued = BookStructureParser.extractFlatQuestionsFallback(content)
                        rescued.forEach { draft ->
                            addQuestionFromLlm(
                                q = LlmStructuredQuestion(
                                    number = draft.number,
                                    questionText = draft.stem,
                                    options = draft.options,
                                    sectionTitle = note.title,
                                    subjectName = note.subjectName
                                ),
                                defaultSectionTitle = note.title,
                                defaultSubject = note.subjectName,
                                defaultType = "TEST",
                                defaultUnit = note.unitTitle,
                                defaultTopic = note.topicTitle,
                                chunkPages = chunkPages
                            )?.let { touchedSectionIds.add(it) }
                        }
                    } else {
                        val subject = TurkishExamCatalog.canonicalizeSectionOrSubject(note.subjectName ?: "Genel")
                        val unitId = ensureUnit(note.unitTitle, subject)
                        val topicId = ensureTopic(note.topicTitle, unitId, subject)
                        val spoken = TurkishExamTextNormalizer.normalizeQuestion(
                            rawText = content,
                            mathStyle = mathStyle,
                            highlightNegativeStem = false
                        ).spokenText
                        val sec = SectionEntity(
                            id = "sec_${UUID.randomUUID()}",
                            bookId = bookId,
                            parentSectionId = topicId ?: unitId,
                            type = SectionType.STUDY_NOTE.name,
                            subjectName = subject,
                            title = note.title.ifBlank { "$subject Konu Anlatımı" },
                            orderIndex = orderCounter++,
                            studyContentDisplay = content,
                            studyContentSpoken = spoken
                        )
                        sections.add(sec)
                        sectionById[sec.id] = sec
                        studyNotes.add(sec)
                    }
                }

                // Structured sections
                chunkResult.sections.forEach { sec ->
                    sec.questions.forEach { q ->
                        addQuestionFromLlm(
                            q = q,
                            defaultSectionTitle = sec.title,
                            defaultSubject = sec.subjectName ?: sec.title,
                            defaultType = sec.type,
                            defaultUnit = sec.unitTitle,
                            defaultTopic = sec.topicTitle,
                            chunkPages = chunkPages
                        )?.let { touchedSectionIds.add(it) }
                    }
                }

                // Top-level questions
                chunkResult.questions.forEach { q ->
                    addQuestionFromLlm(
                        q = q,
                        defaultSectionTitle = q.sectionTitle,
                        defaultSubject = q.subjectName,
                        defaultType = q.sectionType,
                        defaultUnit = q.unitTitle,
                        defaultTopic = q.topicTitle,
                        chunkPages = chunkPages
                    )?.let { touchedSectionIds.add(it) }
                }

                // Rescue questions locally if model returned raw transcript only
                if (touchedSectionIds.isEmpty() && normalizedTranscript != null && normalizedTranscript.structuredText.isNotBlank()) {
                    val localFromTranscript = BookStructureParser.parse(
                        title = title,
                        sourceFormat = sourceFormat,
                        pages = listOf(ExtractedDocumentPage(idx + 1, normalizedTranscript.structuredText)),
                        mathStyle = mathStyle,
                        highlightNegativeStem = highlightNegativeStem
                    )
                    val localSecMap = localFromTranscript.sections.associateBy { it.id }
                    localFromTranscript.questions.forEach { q ->
                        val localSec = localSecMap[q.sectionId]
                        val container = resolveContainer(
                            rawTitle = localSec?.title,
                            rawSubject = localSec?.subjectName,
                            rawType = localSec?.type,
                            unitId = null,
                            topicId = null,
                            questionNumber = q.questionNumber
                        )
                        questions.add(q.copy(bookId = bookId, sectionId = container.id))
                        lastNumberBySectionId[container.id] = q.questionNumber
                        touchedSectionIds.add(container.id)
                    }
                }

                // Attach audio transcript to the touched TEST/EXAM section(s) for "Ses Transkriptini Oku"
                if (chunkTranscript.isNotEmpty() && touchedSectionIds.isNotEmpty()) {
                    touchedSectionIds.forEach { secId ->
                        appendTranscript(secId, chunkTranscript)
                    }
                }
            } else if (chunkPages.isNotEmpty()) {
                // Local fallback strictly for this failed chunk
                val localChunk = BookStructureParser.parse(
                    title = title,
                    sourceFormat = sourceFormat,
                    pages = chunkPages,
                    mathStyle = mathStyle,
                    highlightNegativeStem = highlightNegativeStem
                )
                val localSecMap = localChunk.sections.associateBy { it.id }
                localChunk.sections.filter { it.type == SectionType.STUDY_NOTE.name }.forEach { note ->
                    if (!BookStructureParser.looksLikeQuestionBlock(note.studyContentDisplay)) {
                        val copy = note.copy(bookId = bookId, orderIndex = orderCounter++)
                        sections.add(copy)
                        sectionById[copy.id] = copy
                        studyNotes.add(copy)
                    }
                }
                localChunk.questions.forEach { q ->
                    val localSec = localSecMap[q.sectionId]
                    val container = resolveContainer(
                        rawTitle = localSec?.title,
                        rawSubject = localSec?.subjectName,
                        rawType = localSec?.type,
                        unitId = null,
                        topicId = null,
                        questionNumber = q.questionNumber
                    )
                    questions.add(q.copy(bookId = bookId, sectionId = container.id))
                    lastNumberBySectionId[container.id] = q.questionNumber
                }
            }
        }

        // Cross-check answer keys across all questions lacking an inline key from LLM
        val mergedParsedAnswerKey = ParsedAnswerKey(
            globalAnswers = mergedGlobalKeys,
            byTestName = mergedSectionKeys,
            sequentialAnswers = rawParsedKey.sequentialAnswers
        )
        val hasMultiSectionKeys = mergedSectionKeys.size > 1
        val offsets = mutableMapOf<String, Int>()
        var running = 0
        sections.forEach { sec ->
            val cnt = questions.count { it.sectionId == sec.id }
            if (cnt > 0) {
                offsets[sec.id] = running
                running += cnt
            }
        }
        val finalQuestions = questions.map { q ->
            if (q.correctOptionIndex != null) q else {
                val resolved = BookStructureParser.resolveAnswerForQuestion(
                    qNum = q.questionNumber,
                    section = sectionById[q.sectionId],
                    parsedAnswerKey = mergedParsedAnswerKey,
                    offsetBeforeSection = offsets[q.sectionId] ?: 0,
                    hasMultiSectionKeys = hasMultiSectionKeys
                )
                q.copy(correctOptionIndex = resolved)
            }
        }

        val countBySec = finalQuestions.groupingBy { it.sectionId }.eachCount()
        val keyBySec = finalQuestions.groupBy { it.sectionId }.mapValues { (_, qs) ->
            qs.any { it.correctOptionIndex != null }
        }
        val finalizedSections = sections.map { sec ->
            val transcriptText = transcriptBuffersBySectionId[sec.id]?.toString()?.trim().orEmpty()
            val updatedDisplay = if (transcriptText.isNotEmpty() && sec.studyContentDisplay.isBlank()) {
                transcriptText
            } else {
                sec.studyContentDisplay
            }
            val updatedSpoken = if (transcriptText.isNotEmpty() && sec.studyContentSpoken.isBlank()) {
                TurkishExamTextNormalizer.normalizeQuestion(
                    rawText = transcriptText,
                    mathStyle = mathStyle,
                    highlightNegativeStem = false
                ).spokenText
            } else {
                sec.studyContentSpoken
            }
            sec.copy(
                questionCount = countBySec[sec.id] ?: sec.questionCount,
                hasAnswerKey = keyBySec[sec.id] ?: false,
                studyContentDisplay = updatedDisplay,
                studyContentSpoken = updatedSpoken
            )
        }.filter { sec ->
            when (sec.type) {
                SectionType.STUDY_NOTE.name -> sec.studyContentDisplay.isNotBlank() && !BookStructureParser.looksLikeQuestionBlock(sec.studyContentDisplay)
                SectionType.TEST.name, SectionType.EXAM.name -> sec.questionCount > 0
                else -> true
            }
        }

        val finalStudyCount = finalizedSections.count { it.type == SectionType.STUDY_NOTE.name }
        val finalExamCount = finalizedSections.count { it.type == SectionType.EXAM.name }
        val bookType = when {
            finalStudyCount > 0 && finalQuestions.isNotEmpty() -> BookType.HYBRID_STUDY_TEST
            finalExamCount > 0 -> BookType.PRACTICE_EXAM
            else -> BookType.QUESTION_BANK
        }

        val book = BookEntity(
            id = bookId,
            title = title.ifBlank { "İçe Aktarılan Kitap" },
            bookType = bookType.name,
            sourceFormat = sourceFormat.uppercase(Locale.ROOT),
            totalPages = rawPages.size,
            totalQuestions = finalQuestions.size,
            hasAnswerKey = finalQuestions.any { it.correctOptionIndex != null },
            isSample = false,
            averageConfidence = if (finalQuestions.isEmpty()) 1.0f else finalQuestions.map { it.parseConfidence }.average().toFloat()
        )
        return ParsedBookResult(
            book = book,
            sections = finalizedSections,
            questions = finalQuestions
        )
    }
}
