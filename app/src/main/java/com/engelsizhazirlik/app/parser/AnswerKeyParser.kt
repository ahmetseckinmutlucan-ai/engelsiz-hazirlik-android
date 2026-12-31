package com.engelsizhazirlik.app.parser

import java.util.Locale

data class ParsedAnswerKey(
    val globalAnswers: Map<Int, Int>,
    val byTestName: Map<String, Map<Int, Int>>,
    val sequentialAnswers: List<Int> = emptyList()
)

/**
 * Parses written answer keys ("1A 2C 3D", "1-A, 2-B", "1) E", multi-subject/multi-test blocks)
 * and Turkish voice dictation transcripts ("bir A, iki C, üç Denizli, on iki Edirne").
 */
object AnswerKeyParser {

    private val turkishLocale: Locale = Locale.forLanguageTag("tr-TR")

    private val testHeaderRegex = Regex("""(?im)^\s*(?:test|deneme)\s*(\d+)\s*[:\-]?\s*$""")
    private val inlineTestPrefixRegex = Regex("""(?i)^\s*([^:]{2,55})\s*:\s*(.+)$""")
    private val inlinePairRegex = Regex("""(?i)(?<![\p{L}\d])(\d{1,3})\s*[\.\-\):]?\s*([A-E])(?![\p{L}\d])""")

    private val optionWordMap = mapOf(
        "a" to 0, "adana" to 0, "ankara" to 0, "ali" to 0,
        "b" to 1, "bursa" to 1, "bolu" to 1,
        "c" to 2, "ceyhan" to 2, "cem" to 2,
        "d" to 3, "denizli" to 3, "diyarbakır" to 3, "diyarbakir" to 3,
        "e" to 4, "edirne" to 4, "eskişehir" to 4, "eskisehir" to 4
    )

    private val onesMap = mapOf(
        "sıfır" to 0, "sifir" to 0,
        "bir" to 1, "iki" to 2, "üç" to 3, "uc" to 3,
        "dört" to 4, "dort" to 4, "beş" to 5, "bes" to 5,
        "altı" to 6, "alti" to 6, "yedi" to 7, "sekiz" to 8, "dokuz" to 9
    )

    private val tensMap = mapOf(
        "on" to 10, "yirmi" to 20, "otuz" to 30, "kırk" to 40, "kirk" to 40,
        "elli" to 50, "altmış" to 60, "altmis" to 60, "yetmiş" to 70, "yetmis" to 70,
        "seksen" to 80, "doksan" to 90
    )

    fun normalizeSectionLookupKey(rawName: String): String {
        val canonical = TurkishExamCatalog.canonicalizeSectionOrSubject(rawName)
        return canonical
            .uppercase(turkishLocale)
            .replace(Regex("""[^\p{L}\d]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    fun parse(rawInput: String): ParsedAnswerKey {
        if (rawInput.isBlank()) {
            return ParsedAnswerKey(emptyMap(), emptyMap(), emptyList())
        }

        val byTest = linkedMapOf<String, MutableMap<Int, Int>>()
        val global = linkedMapOf<Int, Int>()
        val sequential = mutableListOf<Int>()
        var activeTestKey: String? = null

        val lines = rawInput.lines()
        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            val headerMatch = testHeaderRegex.matchEntire(line)
            if (headerMatch != null) {
                activeTestKey = normalizeSectionLookupKey("TEST ${headerMatch.groupValues[1]}")
                byTest.getOrPut(activeTestKey) { linkedMapOf() }
                continue
            }

            // Standalone subject / rich test / exam header (e.g., "GENEL YETENEK", "KAZANIM TESTİ 1")
            val standaloneSection = TurkishExamCatalog.matchSubjectHeading(line)
                ?: TurkishExamCatalog.matchTestHeading(line)
                ?: TurkishExamCatalog.matchExamHeading(line)
            if (standaloneSection != null && !inlinePairRegex.containsMatchIn(line)) {
                activeTestKey = normalizeSectionLookupKey(standaloneSection)
                byTest.getOrPut(activeTestKey) { linkedMapOf() }
                continue
            }

            // Inline prefix like "Genel Yetenek: 1A 2B" or "Test 1: 1A 2B"
            val inlinePrefixMatch = inlineTestPrefixRegex.matchEntire(line)
            val workingText = if (inlinePrefixMatch != null) {
                val prefix = inlinePrefixMatch.groupValues[1].trim()
                val trailing = inlinePrefixMatch.groupValues[2].trim()
                val isKnownHeading = TurkishExamCatalog.matchSubjectHeading(prefix) != null ||
                    TurkishExamCatalog.matchTestHeading(prefix) != null ||
                    TurkishExamCatalog.matchExamHeading(prefix) != null ||
                    Regex("""(?i)^(?:test|deneme)\s*\d+$""").matches(prefix)
                if (isKnownHeading && inlinePairRegex.containsMatchIn(trailing)) {
                    val key = normalizeSectionLookupKey(prefix)
                    activeTestKey = key
                    byTest.getOrPut(key) { linkedMapOf() }
                    trailing
                } else {
                    line
                }
            } else {
                line
            }

            val linePairs = parsePairs(workingText)
            if (linePairs.isNotEmpty()) {
                if (activeTestKey != null) {
                    val target = byTest.getOrPut(activeTestKey) { linkedMapOf() }
                    target.putAll(linePairs)
                }
                linePairs.forEach { (num, ans) ->
                    if (!global.containsKey(num)) {
                        global[num] = ans
                    }
                    sequential.add(ans)
                }
            }
        }

        // If structured lines gave nothing, try parsing full string as spoken/mixed transcript
        if (global.isEmpty() && byTest.isEmpty()) {
            val voiceMap = parseVoiceTranscript(rawInput)
            global.putAll(voiceMap)
            sequential.addAll(voiceMap.entries.sortedBy { it.key }.map { it.value })
        }

        return ParsedAnswerKey(
            globalAnswers = global,
            byTestName = byTest,
            sequentialAnswers = sequential
        )
    }

    fun parsePairs(text: String): Map<Int, Int> {
        val result = linkedMapOf<Int, Int>()
        inlinePairRegex.findAll(text).forEach { match ->
            val number = match.groupValues[1].toIntOrNull() ?: return@forEach
            val optionChar = match.groupValues[2].uppercase(Locale.ROOT).first()
            val optionIndex = optionChar - 'A'
            if (number in 1..500 && optionIndex in 0..4) {
                result[number] = optionIndex
            }
        }
        if (result.isEmpty()) {
            result.putAll(parseVoiceTranscript(text))
        }
        return result
    }

    fun parseVoiceTranscript(transcript: String): Map<Int, Int> {
        val result = linkedMapOf<Int, Int>()
        val normalized = transcript
            .lowercase(turkishLocale)
            .replace(Regex("""[,;.\n\r/]+"""), " ")
            .trim()
        if (normalized.isEmpty()) return result

        val tokens = normalized.split(Regex("""\s+""")).filter { it.isNotBlank() }
        var i = 0
        while (i < tokens.size) {
            val numericConsume = parseTurkishNumber(tokens, i)
            if (numericConsume != null) {
                val (questionNumber, consumed) = numericConsume
                val optionIdxPos = i + consumed
                if (optionIdxPos < tokens.size) {
                    val optToken = tokens[optionIdxPos]
                    val optionIndex = optionWordMap[optToken]
                    if (optionIndex != null && questionNumber in 1..500) {
                        result[questionNumber] = optionIndex
                        i = optionIdxPos + 1
                        continue
                    }
                }
            }
            i++
        }
        return result
    }

    private fun parseTurkishNumber(tokens: List<String>, startIndex: Int): Pair<Int, Int>? {
        val first = tokens[startIndex]
        val directDigit = first.toIntOrNull()
        if (directDigit != null) {
            return directDigit to 1
        }

        var total = 0
        var idx = startIndex
        var consumedAny = false

        // Optional hundreds ("yüz", "iki yüz")
        if (idx < tokens.size && tokens[idx] == "yüz" || (idx < tokens.size && tokens[idx] == "yuz")) {
            total += 100
            idx++
            consumedAny = true
        } else if (idx + 1 < tokens.size && onesMap.containsKey(tokens[idx]) &&
            (tokens[idx + 1] == "yüz" || tokens[idx + 1] == "yuz")
        ) {
            total += (onesMap[tokens[idx]] ?: 0) * 100
            idx += 2
            consumedAny = true
        }

        if (idx < tokens.size && tensMap.containsKey(tokens[idx])) {
            total += tensMap[tokens[idx]] ?: 0
            idx++
            consumedAny = true
        }

        if (idx < tokens.size && onesMap.containsKey(tokens[idx])) {
            total += onesMap[tokens[idx]] ?: 0
            idx++
            consumedAny = true
        }

        return if (consumedAny && total > 0) total to (idx - startIndex) else null
    }
}
