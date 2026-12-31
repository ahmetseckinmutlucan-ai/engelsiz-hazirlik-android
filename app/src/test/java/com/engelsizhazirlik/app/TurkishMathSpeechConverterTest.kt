package com.engelsizhazirlik.app

import com.engelsizhazirlik.app.domain.model.MathSpeechStyle
import com.engelsizhazirlik.app.parser.TurkishMathSpeechConverter
import org.junit.Assert.assertTrue
import org.junit.Test

class TurkishMathSpeechConverterTest {

    @Test
    fun convertsExponentsAndSubscriptsNaturally() {
        val result = TurkishMathSpeechConverter.convert("x² + x³ - xⁿ + a₁", MathSpeechStyle.CONCISE)
        assertTrue("Expected x kare in: $result", result.contains("x kare"))
        assertTrue("Expected x küp in: $result", result.contains("x küp"))
        assertTrue("Expected x üssü n in: $result", result.contains("x üssü n"))
        assertTrue("Expected a alt indis 1 in: $result", result.contains("a alt indis 1"))
    }

    @Test
    fun convertsFractionsInDetailedAndConciseStyles() {
        val detailed = TurkishMathSpeechConverter.convert("(2x + 4)/(x - 1) ≤ 6", MathSpeechStyle.DETAILED)
        assertTrue("Expected kesir başı in: $detailed", detailed.contains("kesir başı"))
        assertTrue("Expected bölü in: $detailed", detailed.contains("bölü"))
        assertTrue("Expected kesir sonu in: $detailed", detailed.contains("kesir sonu"))
        assertTrue("Expected küçük eşittir in: $detailed", detailed.contains("küçük eşittir"))

        val concise = TurkishMathSpeechConverter.convert("3/4", MathSpeechStyle.CONCISE)
        assertTrue("Expected concise fraction in: $concise", concise.contains("3 bölü 4"))
        assertTrue("Should omit kesir başı in concise mode: $concise", !concise.contains("kesir başı"))
    }

    @Test
    fun convertsRootsAbsoluteValueAndCalculus() {
        val input = "√(x² + 16) + |x - 3| + f'(x) + ∫_{0}^{1} + lim_{x→0} + log₂(8)"
        val detailed = TurkishMathSpeechConverter.convert(input, MathSpeechStyle.DETAILED)
        assertTrue("Expected karekök başı: $detailed", detailed.contains("karekök başı"))
        assertTrue("Expected mutlak değer başı: $detailed", detailed.contains("mutlak değer başı"))
        assertTrue("Expected türevi: $detailed", detailed.contains("türevi"))
        assertTrue("Expected integral: $detailed", detailed.contains("integral"))
        assertTrue("Expected limit: $detailed", detailed.contains("limit"))
        assertTrue("Expected logaritma 2 tabanında: $detailed", detailed.contains("logaritma 2 tabanında"))
    }

    @Test
    fun convertsTrigSetGeometryAndInequalitySymbols() {
        val input = "sin(30°) + cos(x) ∈ A ∪ B ⊥ △ABC"
        val spoken = TurkishMathSpeechConverter.convert(input, MathSpeechStyle.CONCISE)
        assertTrue("Expected sinüs: $spoken", spoken.contains("sinüs"))
        assertTrue("Expected derece: $spoken", spoken.contains("derece"))
        assertTrue("Expected kosinüs: $spoken", spoken.contains("kosinüs"))
        assertTrue("Expected elemanıdır: $spoken", spoken.contains("elemanıdır"))
        assertTrue("Expected birleşim: $spoken", spoken.contains("birleşim"))
        assertTrue("Expected diktir: $spoken", spoken.contains("diktir"))
        assertTrue("Expected üçgeni: $spoken", spoken.contains("üçgeni"))
    }
}
