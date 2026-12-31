package com.engelsizhazirlik.app

import com.engelsizhazirlik.app.parser.TurkishPostOcrCleaner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TurkishPostOcrCleanerTest {

    @Test
    fun repairsCombiningDiacriticsAndDehyphenatesWords() {
        val raw = "Asagıdaki cu\u0308mle-\nlerden hangisi o\u0308zgu\u0308n bir c¸o\u0308zu\u0308mdeg\u0306ildir?"
        val cleaned = TurkishPostOcrCleaner.clean(raw)
        assertTrue("Expected de-hyphenation in: $cleaned", cleaned.contains("cümlelerden"))
        assertTrue("Expected özgün in: $cleaned", cleaned.contains("özgün"))
        assertTrue("Expected çözüm in: $cleaned", cleaned.contains("çözüm"))
    }

    @Test
    fun restoresTurkishExamVocabularyPreservingCapitalization() {
        val raw = "ASAGIDAKILERDEN hangisi yanlistir? Bu parcada soylenemez, ulasilamaz ve cikarilamaz."
        val cleaned = TurkishPostOcrCleaner.clean(raw)
        assertTrue("Expected AŞAĞIDAKİLERDEN: $cleaned", cleaned.contains("AŞAĞIDAKİLERDEN"))
        assertTrue("Expected yanlıştır: $cleaned", cleaned.contains("yanlıştır"))
        assertTrue("Expected parçada: $cleaned", cleaned.contains("parçada"))
        assertTrue("Expected söylenemez: $cleaned", cleaned.contains("söylenemez"))
        assertTrue("Expected ulaşılamaz: $cleaned", cleaned.contains("ulaşılamaz"))
        assertTrue("Expected çıkarılamaz: $cleaned", cleaned.contains("çıkarılamaz"))
    }

    @Test
    fun preservesMathIdentifiersWhileFixingDigitNoiseInsideWords() {
        val raw = "log2 ve x1 ifadesinde yanl1s deg0l cozum"
        val cleaned = TurkishPostOcrCleaner.clean(raw)
        assertTrue("Expected math identifiers preserved: $cleaned", cleaned.contains("log2") && cleaned.contains("x1"))
        assertTrue("Expected çözüm restored: $cleaned", cleaned.contains("çözüm"))
        assertEquals("log2 ve x1 ifadesinde yanlış degol çözüm", cleaned)
    }
}
