package com.engelsizhazirlik.app.parser

import java.util.Locale

/**
 * Cleans common Turkish OCR artifacts produced by bundled ML Kit / PDF text extraction:
 * - Combines detached diacritics (e.g. g˘ -> ğ, s¸ -> ş, c¸ -> ç, o¨ -> ö, u¨ -> ü, I˙ -> İ)
 * - De-hyphenates line-wrapped Turkish words
 * - Fixes digit-inside-word confusion (1 -> ı/l, 0 -> o) while preserving math identifiers
 * - Restores stripped Turkish diacritics on high-frequency exam vocabulary
 */
object TurkishPostOcrCleaner {

    private val turkishLocale: Locale = Locale.forLanguageTag("tr-TR")

    private val combiningReplacements: List<Pair<Regex, String>> = listOf(
        Regex("g[˘ˇ\\u0306]") to "ğ",
        Regex("G[˘ˇ\\u0306]") to "Ğ",
        Regex("s[¸,\\u0327]") to "ş",
        Regex("S[¸,\\u0327]") to "Ş",
        Regex("c[¸,\\u0327]") to "ç",
        Regex("C[¸,\\u0327]") to "Ç",
        Regex("I[˙\\u0307]") to "İ",
        Regex("i[˙\\u0307]") to "i",
        Regex("o[¨\\u0308]") to "ö",
        Regex("O[¨\\u0308]") to "Ö",
        Regex("u[¨\\u0308]") to "ü",
        Regex("U[¨\\u0308]") to "Ü",
        Regex("\\u0069\\u0307") to "i",
        Regex("\\u0049\\u0307") to "İ"
    )

    private val examVocabularyFixes: Map<String, String> = mapOf(
        "asagidakilerden" to "aşağıdakilerden",
        "asagidaki" to "aşağıdaki",
        "asagida" to "aşağıda",
        "yukaridaki" to "yukarıdaki",
        "yukarida" to "yukarıda",
        "yanlistir" to "yanlıştır",
        "yanlis" to "yanlış",
        "dogrudur" to "doğrudur",
        "dogru" to "doğru",
        "degildir" to "değildir",
        "degil" to "değil",
        "soylenemez" to "söylenemez",
        "soylenebilir" to "söylenebilir",
        "ulasilamaz" to "ulaşılamaz",
        "ulasilabilir" to "ulaşılabilir",
        "cikarilamaz" to "çıkarılamaz",
        "cikarilabilir" to "çıkarılabilir",
        "deginilmemistir" to "değinilmemiştir",
        "deginilmistir" to "değinilmiştir",
        "parcada" to "parçada",
        "parcadan" to "parçadan",
        "parcaya" to "parçaya",
        "cumle" to "cümle",
        "cumlede" to "cümlede",
        "cumlenin" to "cümlenin",
        "cumlelerin" to "cümlelerin",
        "oncul" to "öncül",
        "oncullerden" to "öncüllerden",
        "onculu" to "öncülü",
        "cozum" to "çözüm",
        "cozumu" to "çözümü",
        "ogrenci" to "öğrenci",
        "ogrencilerin" to "öğrencilerin",
        "ogretmen" to "öğretmen",
        "bolum" to "bölüm",
        "bolumu" to "bölümü",
        "unite" to "ünite",
        "unitesi" to "ünitesi",
        "sorulari" to "soruları",
        "soruyu" to "soruyu",
        "soruda" to "soruda",
        "sorunun" to "sorunun",
        "cevaplayiniz" to "cevaplayınız",
        "isaretleyiniz" to "işaretleyiniz",
        "seceneklerden" to "seçeneklerden",
        "secenek" to "seçenek",
        "secenegi" to "seçeneği",
        "siklardan" to "şıklardan",
        "sikki" to "şıkkı",
        "yalniz" to "yalnız",
        "ozgun" to "özgün",
        "ozellik" to "özellik",
        "ozellikleri" to "özellikleri",
        "iliski" to "ilişki",
        "iliskisi" to "ilişkisi",
        "durumda" to "durumda",
        "gore" to "göre",
        "icin" to "için",
        "cunku" to "çünkü",
        "oyle" to "öyle",
        "boyle" to "böyle",
        "butun" to "bütün",
        "turkce" to "Türkçe",
        "turkiye" to "Türkiye",
        "cografya" to "Coğrafya",
        "vatandaslik" to "Vatandaşlık",
        "guncel" to "Güncel",
        "esittir" to "eşittir",
        "buyuktur" to "büyüktür",
        "kucuktur" to "küçüktür",
        "uslu" to "üslü",
        "koklu" to "köklü",
        "islem" to "işlem",
        "isleminin" to "işleminin",
        "sonucu" to "sonucu",
        "kactir" to "kaçtır",
        "olmalidir" to "olmalıdır",
        "olduguna" to "olduğuna",
        "bulunmaktadir" to "bulunmaktadır",
        "verilmistir" to "verilmiştir",
        "verilen" to "verilen",
        "anlamina" to "anlamına",
        "anlamli" to "anlamlı",
        "sozcuk" to "sözcük",
        "sozcugun" to "sözcüğün",
        "alticizili" to "altı çizili",
        "cizili" to "çizili",
        "bosluk" to "boşluk",
        "bosluga" to "boşluğa",
        "deneme" to "deneme",
        "savunulamaz" to "savunulamaz",
        "beklenemez" to "beklenemez",
        "kullanilmamistir" to "kullanılmamıştır",
        "kullanilmistir" to "kullanılmıştır"
    )

    private val hyphenLineWrapRegex = Regex("([\\p{L}]+)-\\s*[\\r\\n]+\\s*([\\p{L}]+)")
    private val wordTokenRegex = Regex("[\\p{L}\\d]+")
    private val alphaOnlyWithDigitNoiseRegex = Regex("^(?=.*[\\p{L}]{2,})(?=.*[01])([\\p{L}01]{4,})$")
    private val mathIdentifierGuard = Regex("^(?:log|sin|cos|tan|cot|lim|x|y|z|a|b|c|n|k|m|f|g|p)\\d+$", RegexOption.IGNORE_CASE)
    private val multiSpaceRegex = Regex("[ \\t]+")

    fun clean(rawText: String): String {
        if (rawText.isBlank()) return rawText

        var text = rawText.replace("\r\n", "\n").replace("\r", "\n")

        // 1. De-hyphenate words broken across lines (e.g., "açık-\nlama" -> "açıklama")
        text = hyphenLineWrapRegex.replace(text) { match ->
            match.groupValues[1] + match.groupValues[2]
        }

        // 2. Merge detached combining diacritics
        for ((regex, replacement) in combiningReplacements) {
            text = regex.replace(text, replacement)
        }

        // 3. Disambiguate OCR digit noise inside alphabetical words and restore exam diacritics
        text = wordTokenRegex.replace(text) { match ->
            val token = match.value
            if (mathIdentifierGuard.matches(token)) {
                token
            } else {
                val denoised = if (alphaOnlyWithDigitNoiseRegex.matches(token)) {
                    fixDigitNoiseInsideWord(token)
                } else {
                    token
                }
                restoreVocabularyDiacritic(denoised)
            }
        }

        // 4. Normalize horizontal whitespace while keeping newlines
        return text.lines()
            .joinToString("\n") { line ->
                multiSpaceRegex.replace(line, " ").trim()
            }
            .trim()
    }

    private fun fixDigitNoiseInsideWord(token: String): String {
        val sb = StringBuilder(token.length)
        for (i in token.indices) {
            val ch = token[i]
            val prev = if (i > 0) token[i - 1] else ' '
            val next = if (i < token.lastIndex) token[i + 1] else ' '
            when (ch) {
                '0' -> sb.append(if (prev.isUpperCase() && next.isUpperCase()) 'O' else 'o')
                '1' -> {
                    val lowerPrev = prev.lowercaseChar()
                    val lowerNext = next.lowercaseChar()
                    val isVowelNeighbor = lowerPrev in "aeıioöuü" && lowerNext in "aeıioöuü"
                    if (prev.isUpperCase() && next.isUpperCase()) {
                        sb.append('I')
                    } else if (isVowelNeighbor || lowerPrev == 't' || lowerNext == 'r') {
                        sb.append('l')
                    } else {
                        sb.append('ı')
                    }
                }
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun restoreVocabularyDiacritic(word: String): String {
        val key = word.lowercase(Locale.ROOT).replace('ı', 'i')
        val fixed = examVocabularyFixes[key] ?: return word

        // Preserve original capitalization pattern
        return when {
            word.length > 1 && word.all { !it.isLetter() || it.isUpperCase() } -> {
                fixed.uppercase(turkishLocale)
            }
            word.firstOrNull()?.isUpperCase() == true -> {
                val first = fixed.first().uppercaseChar().toString()
                val replacedFirst = if (fixed.startsWith("i")) "İ" else first
                replacedFirst + fixed.substring(1)
            }
            else -> fixed
        }
    }
}
