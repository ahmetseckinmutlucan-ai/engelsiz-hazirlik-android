package com.engelsizhazirlik.app.parser

import java.util.Locale

/**
 * Normalizes Turkish audiobook transcripts into structured exam text:
 * - Isolates spoken tail answer keys ("Cevap anahtarı: bir Adana, iki Ceyhan, üç Bursa...")
 * - Converts verbal question headers ("Birinci soru", "Soru iki", "3. soru") to "\nN. "
 * - Converts verbal/phonetic options ("A şıkkı", "A Adana", "Adana ... Bursa ... Ceyhan ... Denizli ... Edirne")
 *   into clean A) / B) / C) / D) / E) options without mangling city names inside option values
 * - Converts common spoken Turkish math phrases ("x kare artı üç x bölü iki") into clean math notation
 */
object AudioTranscriptNormalizer {

    private val trLocale: Locale = Locale.forLanguageTag("tr-TR")

    private val spokenKeyHeaderRegex = Regex(
        """(?i)(?:^|[\n\r.!?]\s*|\s+)(?:(?:test\s*\d+|deneme\s*\d+|genel\s+yetenek|genel\s+kültür)\s+)?(?:cevap\s+anahtar[ıi]|doğru\s+cevaplar)\s*[:\-–,.]?\s+"""
    )

    private val onesCardinals = mapOf(
        "bir" to 1, "iki" to 2, "üç" to 3, "uc" to 3, "dört" to 4, "dort" to 4,
        "beş" to 5, "bes" to 5, "altı" to 6, "alti" to 6, "yedi" to 7, "sekiz" to 8, "dokuz" to 9
    )
    private val tensCardinals = mapOf(
        "on" to 10, "yirmi" to 20, "otuz" to 30, "kırk" to 40, "kirk" to 40,
        "elli" to 50, "altmış" to 60, "altmis" to 60, "yetmiş" to 70, "yetmis" to 70,
        "seksen" to 80, "doksan" to 90
    )
    private val onesOrdinals = mapOf(
        "birinci" to 1, "ikinci" to 2, "üçüncü" to 3, "ucuncu" to 3,
        "dördüncü" to 4, "dorduncu" to 4, "beşinci" to 5, "besinci" to 5,
        "altıncı" to 6, "altinci" to 6, "yedinci" to 7, "sekizinci" to 8, "dokuzuncu" to 9
    )
    private val tensOrdinals = mapOf(
        "onuncu" to 10, "yirminci" to 20, "otuzuncu" to 30,
        "kırkıncı" to 40, "kirkinci" to 40, "ellinci" to 50,
        "altmışıncı" to 60, "altmisinci" to 60, "yetmişinci" to 70, "yetmisinci" to 70,
        "sekseninci" to 80, "doksanıncı" to 90, "doksaninci" to 90
    )

    private val numberWordGroup =
        """(?:\d{1,3}|(?:(?:on|yirmi|otuz|kırk|kirk|elli|altmış|altmis|yetmiş|yetmis|seksen|doksan)\s+)?(?:birinci|ikinci|üçüncü|ucuncu|dördüncü|dorduncu|beşinci|besinci|altıncı|altinci|yedinci|sekizinci|dokuzuncu)|onuncu|yirminci|otuzuncu|kırkıncı|kirkinci|ellinci|altmışıncı|altmisinci|yetmişinci|yetmisinci|sekseninci|doksanıncı|doksaninci|(?:(?:on|yirmi|otuz|kırk|kirk|elli|altmış|altmis|yetmiş|yetmis|seksen|doksan)\s+)?(?:bir|iki|üç|uc|dört|dort|beş|bes|altı|alti|yedi|sekiz|dokuz)|on|yirmi|otuz|kırk|kirk|elli|altmış|altmis|yetmiş|yetmis|seksen|doksan)"""

    private val ordinalQuestionRegex = Regex(
        """(?i)(?:^|[\n\r.!?]\s*|\s+)($numberWordGroup)\s*\.?\s*(?:numaralı\s+)?soru\s*[:\-–,.]?\s+"""
    )
    private val soruPrefixRegex = Regex(
        """(?i)(?:^|[\n\r.!?]\s*|\s+)soru\s+($numberWordGroup)\s*[:\-–,.]?\s+"""
    )

    private val letterAndCityOptionRegex = Regex(
        """(?i)(?:^|[\s,;.!?])([A-E])\s*[:\-–,\.]?\s*(?:adana|bursa|ceyhan|denizli|edirne)(?![\p{L}])\s*[:\-–,.\)]?\s*"""
    )
    private val letterSikkiOptionRegex = Regex(
        """(?i)(?:^|[\s,;.!?])([A-E])\s*(?:şıkkı|sikki|seçeneği|secenegi)\s*[:\-–,.\)]?\s*"""
    )
    private val citySikkiOptionRegex = Regex(
        """(?i)(?:^|[\s,;.!?])(adana|bursa|ceyhan|denizli|edirne)\s*(?:şıkkı|sikki|seçeneği|secenegi)\s*[:\-–,.\)]?\s*"""
    )

    private val phoneticOptions = listOf(
        "A" to Regex("""(?i)(?<![\p{L}])adana(?![\p{L}])"""),
        "B" to Regex("""(?i)(?<![\p{L}])bursa(?![\p{L}])"""),
        "C" to Regex("""(?i)(?<![\p{L}])ceyhan(?![\p{L}])"""),
        "D" to Regex("""(?i)(?<![\p{L}])denizli(?![\p{L}])"""),
        "E" to Regex("""(?i)(?<![\p{L}])edirne(?![\p{L}])""")
    )

    private val cityToLetter = mapOf(
        "adana" to "A",
        "bursa" to "B",
        "ceyhan" to "C",
        "denizli" to "D",
        "edirne" to "E"
    )

    private val spokenSingleDigitMap = mapOf(
        "sıfır" to "0", "sifir" to "0", "bir" to "1", "iki" to "2", "üç" to "3", "uc" to "3",
        "dört" to "4", "dort" to "4", "beş" to "5", "bes" to "5",
        "altı" to "6", "alti" to "6", "yedi" to "7", "sekiz" to "8", "dokuz" to "9", "on" to "10"
    )

    private val hasExplicitOptionMarkersRegex = Regex("""(?im)(?:^|\s)[A-E]\s*[\)\.\-]\s*\S""")
    private val questionSplitLineRegex = Regex("""(?m)(?=^\s*\d{1,3}\s*[\.\)]\s+)""")
    private val answerPairLineRegex = Regex("""(?i)(?<![\p{L}\d])\d{1,3}\s*[\-\.:]\s*[A-E](?![\p{L}\d])""")

    data class NormalizedAudioTranscript(
        val structuredText: String,
        val extractedAnswerKeyText: String
    )

    fun normalizeTranscript(rawTranscript: String): String {
        return normalizeWithAnswerKeySplit(rawTranscript).structuredText
    }

    fun normalizeWithAnswerKeySplit(rawTranscript: String): NormalizedAudioTranscript {
        if (rawTranscript.isBlank()) {
            return NormalizedAudioTranscript("", "")
        }

        // 1. Isolate spoken answer key tail BEFORE touching question numbers or phonetic options.
        var bodyPart = rawTranscript.trim()
        var keyPart = ""
        val keyMatch = spokenKeyHeaderRegex.findAll(bodyPart).lastOrNull()
        if (keyMatch != null) {
            val candidateTail = bodyPart.substring(keyMatch.range.last + 1).trim()
            val tailPairs = AnswerKeyParser.parseVoiceTranscript(candidateTail)
            if (tailPairs.isNotEmpty() || answerPairLineRegex.containsMatchIn(candidateTail)) {
                bodyPart = bodyPart.substring(0, keyMatch.range.first).trim()
                val headerSnippet = keyMatch.value.trim()
                val prefixSubject = TurkishExamCatalog.matchSubjectHeading(
                    headerSnippet.replace(Regex("""(?i)(cevap\s+anahtar[ıi]|doğru\s+cevaplar).*"""), "").trim()
                )
                keyPart = buildString {
                    if (prefixSubject != null) appendLine(prefixSubject)
                    append(candidateTail)
                }.trim()
            }
        }

        // 2. Convert verbal question headers to "\nN. "
        var text = bodyPart
        text = ordinalQuestionRegex.replace(text) { m ->
            val num = parseSpokenNumberWord(m.groupValues[1])
            if (num != null && num in 1..400) "\n$num. " else m.value
        }
        text = soruPrefixRegex.replace(text) { m ->
            val num = parseSpokenNumberWord(m.groupValues[1])
            if (num != null && num in 1..400) "\n$num. " else m.value
        }

        // 3. Convert explicit spoken options ("A Adana", "A şıkkı", "Adana şıkkı")
        text = letterAndCityOptionRegex.replace(text) { m ->
            "\n${m.groupValues[1].uppercase(Locale.ROOT)}) "
        }
        text = letterSikkiOptionRegex.replace(text) { m ->
            "\n${m.groupValues[1].uppercase(Locale.ROOT)}) "
        }
        text = citySikkiOptionRegex.replace(text) { m ->
            val letter = cityToLetter[m.groupValues[1].lowercase(trLocale)] ?: m.groupValues[1]
            "\n$letter) "
        }

        // 4. Per question block, run ordered ascending phonetic sequence detector (Adana -> Bursa -> Ceyhan -> Denizli [-> Edirne])
        val blocks = text.split(questionSplitLineRegex)
        val processedBlocks = blocks.map { block ->
            val trimmed = block.trim()
            if (trimmed.isEmpty()) return@map ""
            val withPhonetic = if (countExplicitOptions(trimmed) < 3) {
                convertAscendingPhoneticOptions(trimmed)
            } else {
                trimmed
            }
            normalizeSpokenMathPhrases(withPhonetic)
        }.filter { it.isNotEmpty() }

        val normalizedBody = processedBlocks.joinToString("\n")
            .lines()
            .map { it.trim().trimEnd(',') }
            .filter { it.isNotEmpty() }
            .joinToString("\n")

        // 5. Append clean structured answer key block when detected
        val formattedKeyBlock = if (keyPart.isNotBlank()) {
            formatSpokenAnswerKeyBlock(keyPart)
        } else {
            ""
        }

        val combined = buildString {
            append(normalizedBody)
            if (formattedKeyBlock.isNotBlank()) {
                if (isNotEmpty()) append("\n\n")
                append("CEVAP ANAHTARI\n")
                append(formattedKeyBlock)
            }
        }
        return NormalizedAudioTranscript(
            structuredText = combined,
            extractedAnswerKeyText = formattedKeyBlock
        )
    }

    /**
     * Converts spoken Turkish algebraic expressions ("x kare artı üç x bölü iki eşittir beş")
     * into compact readable notation without modifying unrelated Turkish prose.
     */
    fun normalizeSpokenMathPhrases(input: String): String {
        var text = input

        // Square root: "karekök x", "karekök 16", "kök içinde x artı bir"
        text = Regex("""(?i)(?<![\p{L}])karekök\s+([a-zA-Z]|\d+)(?![\p{L}])""").replace(text) { m ->
            "√${m.groupValues[1]}"
        }

        // Exponents: "x kare", "a küp", "x üssü dört", "x üzeri 4"
        text = Regex("""(?i)(?<![\p{L}])([a-zA-Z])\s+kare(?![\p{L}])""").replace(text) { m ->
            "${m.groupValues[1]}²"
        }
        text = Regex("""(?i)(?<![\p{L}])([a-zA-Z])\s+küp(?![\p{L}])""").replace(text) { m ->
            "${m.groupValues[1]}³"
        }
        text = Regex("""(?i)(?<![\p{L}])([a-zA-Z]|\d+)\s+(?:üssü|üzeri)\s+(\d+|bir|iki|üç|dört|beş|altı|yedi|sekiz|dokuz|on)(?![\p{L}])""")
            .replace(text) { m ->
                val base = m.groupValues[1]
                val expRaw = m.groupValues[2].lowercase(trLocale)
                val exp = spokenSingleDigitMap[expRaw] ?: expRaw
                when (exp) {
                    "2" -> "$base²"
                    "3" -> "$base³"
                    else -> "$base^$exp"
                }
            }

        // Only replace spoken arithmetic operators when in a mathematical expression context
        val hasMathSignal = Regex("""(?i)(?:[a-zA-Z][²³^]|√|\b(?:artı|eksi|eşittir|bölü|çarpı)\b)""").containsMatchIn(text)
        if (hasMathSignal) {
            text = Regex("""(?i)(?<![\p{L}])(bir|iki|üç|dört|beş|altı|yedi|sekiz|dokuz|on)\s+([xyzabmn])(?![\p{L}])""")
                .replace(text) { m ->
                    val digit = spokenSingleDigitMap[m.groupValues[1].lowercase(trLocale)] ?: m.groupValues[1]
                    "$digit${m.groupValues[2]}"
                }
            text = Regex("""(?i)(?<![\p{L}])([xyzabmn]|\d+[xyzabmn]?|[xyzabmn][²³]|\d+)\s+(artı|eksi|eşittir|bölü|çarpı)\s+(bir|iki|üç|dört|beş|altı|yedi|sekiz|dokuz|on|[xyzabmn]|\d+)""")
                .replace(text) { m ->
                    val left = m.groupValues[1]
                    val op = when (m.groupValues[2].lowercase(trLocale)) {
                        "artı" -> "+"
                        "eksi" -> "-"
                        "eşittir" -> "="
                        "bölü" -> "/"
                        "çarpı" -> "×"
                        else -> m.groupValues[2]
                    }
                    val rightRaw = m.groupValues[3]
                    val right = spokenSingleDigitMap[rightRaw.lowercase(trLocale)] ?: rightRaw
                    "$left $op $right"
                }
            // Second pass handles chained operators ("+ 3x / 2 = 5")
            text = Regex("""(?i)(?<![\p{L}])(artı|eksi|eşittir|bölü|çarpı)\s+(bir|iki|üç|dört|beş|altı|yedi|sekiz|dokuz|on|\d+|[xyzabmn])(?![\p{L}])""")
                .replace(text) { m ->
                    val op = when (m.groupValues[1].lowercase(trLocale)) {
                        "artı" -> "+"
                        "eksi" -> "-"
                        "eşittir" -> "="
                        "bölü" -> "/"
                        "çarpı" -> "×"
                        else -> m.groupValues[1]
                    }
                    val rightRaw = m.groupValues[2]
                    val right = spokenSingleDigitMap[rightRaw.lowercase(trLocale)] ?: rightRaw
                    "$op $right"
                }
        }
        return text.replace(Regex("""[ \t]+"""), " ").trim()
    }

    internal fun convertAscendingPhoneticOptions(block: String): String {
        val selectedMatches = mutableListOf<Pair<String, MatchResult>>()
        var searchFrom = 0
        for ((letter, regex) in phoneticOptions) {
            val match = regex.find(block, startIndex = searchFrom) ?: break
            selectedMatches.add(letter to match)
            searchFrom = match.range.last + 1
        }
        // Require at least A..D (Adana, Bursa, Ceyhan, Denizli) in ascending order to avoid false positives
        if (selectedMatches.size < 4) return block

        val sb = StringBuilder()
        var cursor = 0
        for ((letter, match) in selectedMatches) {
            val before = block.substring(cursor, match.range.first)
                .trimEnd(',', ';', ' ', '-', '–', ':')
            sb.append(before)
            sb.append('\n').append(letter).append(") ")
            var afterStart = match.range.last + 1
            // Skip trailing punctuation/colon right after phonetic code word ("Adana, 12")
            while (afterStart < block.length && block[afterStart] in charArrayOf(' ', ':', '-', '–', ',', ')')) {
                afterStart++
            }
            cursor = afterStart
        }
        if (cursor < block.length) {
            sb.append(block.substring(cursor))
        }
        return sb.toString().trim()
    }

    private fun countExplicitOptions(block: String): Int {
        return hasExplicitOptionMarkersRegex.findAll(block).count()
    }

    private fun formatSpokenAnswerKeyBlock(rawKeyText: String): String {
        val parsed = AnswerKeyParser.parse(rawKeyText)
        if (parsed.byTestName.isNotEmpty()) {
            return buildString {
                parsed.byTestName.forEach { (secKey, map) ->
                    appendLine(secKey)
                    appendLine(map.entries.sortedBy { it.key }.joinToString(" ") { (n, idx) -> "$n-${'A' + idx}" })
                }
            }.trim()
        }
        if (parsed.globalAnswers.isNotEmpty()) {
            return parsed.globalAnswers.entries.sortedBy { it.key }
                .joinToString(" ") { (n, idx) -> "$n-${'A' + idx}" }
        }
        return rawKeyText.trim()
    }

    internal fun parseSpokenNumberWord(raw: String): Int? {
        val cleaned = raw.trim().lowercase(trLocale).replace(Regex("""\s+"""), " ")
        cleaned.toIntOrNull()?.let { return it }
        onesOrdinals[cleaned]?.let { return it }
        tensOrdinals[cleaned]?.let { return it }
        onesCardinals[cleaned]?.let { return it }
        tensCardinals[cleaned]?.let { return it }

        val parts = cleaned.split(" ")
        if (parts.size == 2) {
            val tens = tensCardinals[parts[0]] ?: return null
            val ones = onesOrdinals[parts[1]] ?: onesCardinals[parts[1]] ?: return null
            return tens + ones
        }
        return null
    }
}
