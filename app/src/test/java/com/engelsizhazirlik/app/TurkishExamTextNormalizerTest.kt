package com.engelsizhazirlik.app

import com.engelsizhazirlik.app.domain.model.MathSpeechStyle
import com.engelsizhazirlik.app.parser.TurkishExamTextNormalizer
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TurkishExamTextNormalizerTest {

    @Test
    fun convertsRomanNumeralPremisesAndOptions() {
        val question = """
            Aşağıdakilerden hangileri doğrudur?
            I. Düzenli tekrar kalıcılığı artırır.
            II. Hata analizi gelişim sağlar.
            III. Plansız çalışma yeterlidir.
        """.trimIndent()
        val normalized = TurkishExamTextNormalizer.normalizeQuestion(question, MathSpeechStyle.CONCISE, true)
        assertTrue(normalized.spokenText.contains("1. öncül:"))
        assertTrue(normalized.spokenText.contains("2. öncül:"))
        assertTrue(normalized.spokenText.contains("3. öncül:"))

        val opt1 = TurkishExamTextNormalizer.normalizeOption("Yalnız I")
        val opt2 = TurkishExamTextNormalizer.normalizeOption("I ve II")
        val opt3 = TurkishExamTextNormalizer.normalizeOption("I, II ve III")
        assertTrue("Got: $opt1", opt1.contains("Yalnız 1"))
        assertTrue("Got: $opt2", opt2.contains("1 ve 2"))
        assertTrue("Got: $opt3", opt3.contains("1, 2 ve 3"))
    }

    @Test
    fun emphasizesNegativeStemWhenEnabledAndRespectsDisableToggle() {
        val raw = "Bu parçadan aşağıdakilerden hangisi söylenemez?"
        val enabled = TurkishExamTextNormalizer.normalizeQuestion(raw, MathSpeechStyle.DETAILED, highlightNegativeStem = true)
        assertTrue(enabled.isNegativeStem)
        assertTrue(enabled.spokenText.startsWith("Dikkat, olumsuz soru:"))

        val disabled = TurkishExamTextNormalizer.normalizeQuestion(raw, MathSpeechStyle.DETAILED, highlightNegativeStem = false)
        assertTrue(disabled.isNegativeStem)
        assertFalse(disabled.spokenText.startsWith("Dikkat, olumsuz soru:"))
    }

    @Test
    fun convertsUnderlinedWordsAndBlankMarkersAndExtractsStem() {
        val raw = "İlk cümle oldukça uzundur ---- devam eder.\nBu cümledeki [[U]]özgün[[/U]] sözcüğü ne anlama gelir?"
        val normalized = TurkishExamTextNormalizer.normalizeQuestion(raw, MathSpeechStyle.DETAILED, true)
        assertTrue("Missing blank: ${normalized.spokenText}", normalized.spokenText.contains("boşluk"))
        assertTrue(
            "Missing underline boundaries: ${normalized.spokenText}",
            normalized.spokenText.contains("altı çizili ifade başı özgün altı çizili ifade sonu")
        )
        assertTrue(
            "Expected stem-only to isolate final question: ${normalized.stemOnlySpoken}",
            normalized.stemOnlySpoken.contains("sözcüğü ne anlama gelir?")
        )
        assertFalse(normalized.stemOnlySpoken.contains("İlk cümle"))
    }
}
