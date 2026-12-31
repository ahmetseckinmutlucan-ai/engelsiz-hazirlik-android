package com.engelsizhazirlik.app.parser

import com.engelsizhazirlik.app.domain.model.MathSpeechStyle
import com.engelsizhazirlik.app.domain.model.NormalizedExamText
import java.util.Locale

/**
 * Normalizes Turkish exam text for screen readers (TalkBack / Jieshuo):
 * - Preserves underline markers [[U]]...[[/U]] visually while converting to spoken boundaries
 * - Converts Roman numeral premises (I., II., III., IV., V.) and option references
 * - Detects negative question stems and emphasizes them when enabled
 * - Replaces visual fill-in-the-blank markers (----, ____, ....) with "boşluk"
 * - Applies TurkishMathSpeechConverter
 * - Extracts the standalone question stem for "Soru Köküne Atla"
 */
object TurkishExamTextNormalizer {

    const val UNDERLINE_START = "[[U]]"
    const val UNDERLINE_END = "[[/U]]"

    private val turkishLocale: Locale = Locale.forLanguageTag("tr-TR")

    private val underlineTagRegex = Regex("""\[\[U]](.*?)\[\[/U]]""", RegexOption.DOT_MATCHES_ALL)
    private val blankMarkersRegex = Regex("""(?:_{3,}|-{3,}|\.{4,}|…{2,})""")
    private val romanPremiseLineRegex = Regex("""(?m)^(\s*)(I{1,3}|IV|V)\.\s+""")
    private val romanToArabic = mapOf(
        "I" to "1",
        "II" to "2",
        "III" to "3",
        "IV" to "4",
        "V" to "5"
    )
    private val romanStandaloneOptionRegex = Regex("""(?i)\b(yalnız|ve|ile|veya|,)\s+(III|II|IV|V|I)\b""")
    private val romanLeadingListRegex = Regex("""\b(III|II|IV|V|I)(?=\s*(?:,|ve\b|ile\b|veya\b|$))""")
    private val romanPrefixMatch = Regex("""^\s*(III|II|IV|V|I)\s*$""")

    private val negativeStemKeywords = listOf(
        "değildir",
        "yanlıştır",
        "söylenemez",
        "ulaşılamaz",
        "çıkarılamaz",
        "yoktur",
        "olamaz",
        "değinilmemiştir",
        "beklenemez",
        "savunulamaz",
        "kullanılmamıştır",
        "verilmemiştir",
        "bulunmamaktadır",
        "görülemez",
        "rastlanmaz"
    )

    private val multiSpaceRegex = Regex("""[ \t]+""")

    fun normalizeQuestion(
        rawText: String,
        mathStyle: MathSpeechStyle = MathSpeechStyle.DETAILED,
        highlightNegativeStem: Boolean = true
    ): NormalizedExamText {
        val display = rawText.trim()
        val stemOnlyRaw = extractQuestionStem(display)
        val isNegative = detectNegativeStem(stemOnlyRaw)

        var spoken = normalizeCommon(display, mathStyle, convertPremises = true)
        val stemSpokenBase = normalizeCommon(stemOnlyRaw, mathStyle, convertPremises = false)

        if (isNegative && highlightNegativeStem && !spoken.startsWith("Dikkat, olumsuz soru")) {
            spoken = "Dikkat, olumsuz soru: $spoken"
        }
        val stemSpoken = if (isNegative && highlightNegativeStem && !stemSpokenBase.startsWith("Dikkat, olumsuz soru")) {
            "Dikkat, olumsuz soru: $stemSpokenBase"
        } else {
            stemSpokenBase
        }

        return NormalizedExamText(
            displayText = display,
            spokenText = spoken,
            stemOnlySpoken = stemSpoken,
            isNegativeStem = isNegative
        )
    }

    fun normalizeOption(
        rawOption: String,
        mathStyle: MathSpeechStyle = MathSpeechStyle.DETAILED
    ): String {
        val trimmed = rawOption.trim()
        val singleRoman = romanPrefixMatch.matchEntire(trimmed)
        if (singleRoman != null) {
            return romanToArabic[singleRoman.groupValues[1]] ?: trimmed
        }
        return normalizeCommon(trimmed, mathStyle, convertPremises = false)
    }

    fun stripUnderlineTagsForPlainDisplay(text: String): String {
        return underlineTagRegex.replace(text) { it.groupValues[1] }
    }

    fun detectNegativeStem(stem: String): Boolean {
        val lower = stripUnderlineTagsForPlainDisplay(stem).lowercase(turkishLocale)
        return negativeStemKeywords.any { keyword ->
            Regex("""(?<![\p{L}])$keyword(?![\p{L}])""").containsMatchIn(lower)
        }
    }

    fun extractQuestionStem(rawText: String): String {
        val cleaned = rawText.trim()
        if (cleaned.isEmpty()) return cleaned

        val lines = cleaned.lines().map { it.trim() }.filter { it.isNotEmpty() }
        // If there is a trailing question line ending with '?' or ':' take it directly
        val lastQuestionIdx = lines.indexOfLast { it.endsWith("?") }
        if (lastQuestionIdx >= 0) {
            val line = lines[lastQuestionIdx]
            // If that line is long, take its final sentence
            val sentenceParts = line.split(Regex("""(?<=[.!;])\s+"""))
            return sentenceParts.lastOrNull()?.trim().orEmpty().ifEmpty { line }
        }
        return lines.lastOrNull() ?: cleaned
    }

    private fun normalizeCommon(
        raw: String,
        mathStyle: MathSpeechStyle,
        convertPremises: Boolean
    ): String {
        var text = raw

        // 1. Convert underline markup to spoken boundaries
        text = underlineTagRegex.replace(text) { match ->
            "altı çizili ifade başı ${match.groupValues[1].trim()} altı çizili ifade sonu"
        }

        // 2. Replace blank fill-in placeholders
        text = blankMarkersRegex.replace(text, " boşluk ")

        // 3. Convert Roman numeral premise lines (I., II., III., IV., V.)
        if (convertPremises) {
            text = romanPremiseLineRegex.replace(text) { match ->
                val indent = match.groupValues[1]
                val arabic = romanToArabic[match.groupValues[2]] ?: match.groupValues[2]
                "$indent$arabic. öncül: "
            }
        }

        // 4. Convert Roman numeral references (e.g. "Yalnız I", "I ve II", "I, II ve III")
        text = convertRomanReferences(text)

        // 5. Apply Turkish math speech conversion
        text = TurkishMathSpeechConverter.convert(text, mathStyle)

        return text.lines()
            .joinToString("\n") { line ->
                multiSpaceRegex.replace(line, " ").trim()
            }
            .trim()
    }

    private fun convertRomanReferences(input: String): String {
        var result = input
        // Handle leading/comma-separated Roman sequences when adjacent to Yalnız / ve / ile / comma / öncül
        val contextRegex = Regex(
            """(?:[Yy]alnız\s+(?:III|II|IV|V|I)\b|\b(?:III|II|IV|V|I)(?:\s*,\s*(?:III|II|IV|V|I))*(?:\s+(?:ve|ile|veya)\s+(?:III|II|IV|V|I))\b)"""
        )
        result = contextRegex.replace(result) { match ->
            romanLeadingListRegex.replace(match.value) { num ->
                romanToArabic[num.value] ?: num.value
            }
        }
        result = romanStandaloneOptionRegex.replace(result) { match ->
            val prefix = match.groupValues[1]
            val arabic = romanToArabic[match.groupValues[2]] ?: match.groupValues[2]
            "$prefix $arabic"
        }
        return result
    }
}
