package com.engelsizhazirlik.app.parser

import com.engelsizhazirlik.app.domain.model.MathSpeechStyle

/**
 * Converts mathematical notation into natural Turkish speech tailored for blind and low-vision
 * students preparing for EKPSS, YKS, LGS, and KPSS.
 */
object TurkishMathSpeechConverter {

    private val superscriptMap = mapOf(
        '⁰' to '0', '¹' to '1', '²' to '2', '³' to '3', '⁴' to '4',
        '⁵' to '5', '⁶' to '6', '⁷' to '7', '⁸' to '8', '⁹' to '9',
        '⁺' to '+', '⁻' to '-', 'ⁿ' to 'n', 'ᵐ' to 'm', 'ˣ' to 'x',
        'ʸ' to 'y', 'ᵃ' to 'a', 'ᵇ' to 'b'
    )

    private val subscriptMap = mapOf(
        '₀' to '0', '₁' to '1', '₂' to '2', '₃' to '3', '₄' to '4',
        '₅' to '5', '₆' to '6', '₇' to '7', '₈' to '8', '₉' to '9',
        '₊' to '+', '₋' to '-', 'ₙ' to 'n', 'ₘ' to 'm', 'ₓ' to 'x',
        'ᵢ' to 'i', 'ⱼ' to 'j'
    )

    private val latexFracRegex = Regex("""\\frac\{([^{}]+)\}\{([^{}]+)\}""")
    private val latexSqrtIndexRegex = Regex("""\\sqrt\[([^\]]+)\]\{([^{}]+)\}""")
    private val latexSqrtRegex = Regex("""\\sqrt\{([^{}]+)\}""")
    private val parenFractionRegex = Regex("""\(([^()]+)\)\s*/\s*\(([^()]+)\)""")
    private val derivativeRatioRegex = Regex("""\bd([a-zA-Z])\s*/\s*d([a-zA-Z])\b""")
    private val numericFractionRegex = Regex("""(?<![\p{L}\d])(-?\d+)\s*/\s*(\d+)(?![\p{L}\d])""")
    private val unicodeSuperRunRegex = Regex("""([a-zA-Z0-9\)\]])([⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻ⁿᵐˣʸᵃᵇ]+)""")
    private val unicodeSubRunRegex = Regex("""([a-zA-Z])([₀₁₂₃₄₅₆₇₈₉₊₋ₙₘₓᵢⱼ]+)""")
    private val caretBracedRegex = Regex("""([a-zA-Z0-9\)\]])\^\{([^{}]+)\}""")
    private val caretSimpleRegex = Regex("""([a-zA-Z0-9\)\]])\^(-?[a-zA-Z0-9]+)""")
    private val underscoreBracedRegex = Regex("""([a-zA-Z])_\{([^{}]+)\}""")
    private val underscoreSimpleRegex = Regex("""([a-zA-Z])_([a-zA-Z0-9]+)""")
    private val rootParenRegex = Regex("""√\(([^()]+)\)""")
    private val rootSimpleRegex = Regex("""√([a-zA-Z0-9]+)""")
    private val cubeRootParenRegex = Regex("""∛\(([^()]+)\)""")
    private val cubeRootSimpleRegex = Regex("""∛([a-zA-Z0-9]+)""")
    private val fourthRootRegex = Regex("""∜\(?([a-zA-Z0-9+\- ]+)\)?""")
    private val absValueRegex = Regex("""\|([^|\n]+)\|""")
    private val secondDerivativeRegex = Regex("""([fghPQ])''\(([a-zA-Z0-9+\- ]+)\)""")
    private val firstDerivativeRegex = Regex("""([fghPQ])'\(([a-zA-Z0-9+\- ]+)\)""")
    private val functionCallRegex = Regex("""\b([fghPQ])\(([a-zA-Z0-9+\- ]+)\)""")
    private val limitBracedRegex = Regex("""\\?lim_?\{?([a-zA-Z])\s*(?:→|->|\\to)\s*([^\s}]+)\}?""")
    private val integralBoundsRegex = Regex("""∫_?\{?([^\s^}]+)\}\^\{?([^\s}]+)\}""")
    private val sumBoundsRegex = Regex("""∑_?\{?([a-zA-Z]=[^\s^}]+)\}\^\{?([^\s}]+)\}""")
    private val logSubBaseRegex = Regex("""\blog([₀₁₂₃₄₅₆₇₈₉0-9]+)\(([^()]+)\)""")
    private val logBaseUnderscoreRegex = Regex("""\blog_(\d+)\(([^()]+)\)""")
    private val lnRegex = Regex("""\bln\(([^()]+)\)""")
    private val angleMeasureRegex = Regex("""m\(∠([A-Z]{1,3})\)""")
    private val angleRegex = Regex("""∠([A-Z]{1,3})""")
    private val triangleRegex = Regex("""△([A-Z]{3})""")
    private val trigPowerRegex = Regex("""\b(sin|cos|tan|cot)(²|³|\^2|\^3)\(?([a-zA-Z0-9°]+)\)?""")
    private val trigRegex = Regex("""\b(sin|cos|tan|cot)\(([^()]+)\)""")
    private val trigWordRegex = Regex("""\b(sin|cos|tan|cot)\s+([a-zA-Z0-9°]+)""")
    private val degreeRegex = Regex("""(\d+(?:,\d+)?)\s*°""")
    private val negativeSignBeforeNumberRegex = Regex("""(?:(?<=^)|(?<=[\s=(]))-(\d)""")
    private val minusBetweenTermsRegex = Regex("""(?<=[\p{L}\d\)\]])\s*-\s*(?=[\p{L}\d\(\[√])""")
    private val plusBetweenTermsRegex = Regex("""(?<=[\p{L}\d\)\]])\s*\+\s*(?=[\p{L}\d\(\[√])""")
    private val multiSpaceRegex = Regex("""\s+""")

    fun convert(input: String, style: MathSpeechStyle = MathSpeechStyle.DETAILED): String {
        if (input.isBlank()) return input
        var text = input

        // 1. LaTeX fractions and parenthesized fractions
        text = latexFracRegex.replace(text) { m ->
            formatFraction(m.groupValues[1].trim(), m.groupValues[2].trim(), style)
        }
        text = derivativeRatioRegex.replace(text) { m ->
            "d ${m.groupValues[1]} bölü d ${m.groupValues[2]}"
        }
        text = parenFractionRegex.replace(text) { m ->
            formatFraction(m.groupValues[1].trim(), m.groupValues[2].trim(), style)
        }

        // 2. Limits, integrals, sums
        text = limitBracedRegex.replace(text) { m ->
            "limit ${m.groupValues[1]} giderken ${m.groupValues[2]} değerine"
        }
        text = integralBoundsRegex.replace(text) { m ->
            "integral alt sınır ${m.groupValues[1]} üst sınır ${m.groupValues[2]}"
        }
        text = text.replace("∫", " integral ")
        text = sumBoundsRegex.replace(text) { m ->
            "toplam ${m.groupValues[1]} değerinden ${m.groupValues[2]} değerine kadar"
        }
        text = text.replace("∑", " toplam sembolü ")

        // 3. Logs & trigonometry
        text = logBaseUnderscoreRegex.replace(text) { m ->
            "logaritma ${m.groupValues[1]} tabanında ${m.groupValues[2]}"
        }
        text = logSubBaseRegex.replace(text) { m ->
            val base = decodeSubscripts(m.groupValues[1])
            "logaritma $base tabanında ${m.groupValues[2]}"
        }
        text = lnRegex.replace(text) { m ->
            "doğal logaritma ${m.groupValues[1]}"
        }
        text = trigPowerRegex.replace(text) { m ->
            val fn = trigName(m.groupValues[1])
            val pow = if (m.groupValues[2].contains('2') || m.groupValues[2].contains('²')) "kare" else "küp"
            "$fn $pow ${m.groupValues[3]}"
        }
        text = trigRegex.replace(text) { m ->
            "${trigName(m.groupValues[1])} ${m.groupValues[2]}"
        }
        text = trigWordRegex.replace(text) { m ->
            "${trigName(m.groupValues[1])} ${m.groupValues[2]}"
        }

        // 4. Derivatives and polynomial functions
        text = secondDerivativeRegex.replace(text) { m ->
            "${m.groupValues[1]} nin ikinci türevi ${m.groupValues[2]}"
        }
        text = firstDerivativeRegex.replace(text) { m ->
            "${m.groupValues[1]} nin türevi ${m.groupValues[2]}"
        }
        text = functionCallRegex.replace(text) { m ->
            "${m.groupValues[1]} ${m.groupValues[2]}"
        }

        // 5. Roots (before superscript/subscript stripping)
        text = latexSqrtIndexRegex.replace(text) { m ->
            "${m.groupValues[1]}. dereceden kök ${m.groupValues[2]}"
        }
        text = latexSqrtRegex.replace(text) { m ->
            formatRoot(m.groupValues[1].trim(), style)
        }
        text = cubeRootParenRegex.replace(text) { m ->
            "küp kök ${m.groupValues[1].trim()}"
        }
        text = cubeRootSimpleRegex.replace(text) { m ->
            "küp kök ${m.groupValues[1].trim()}"
        }
        text = fourthRootRegex.replace(text) { m ->
            "dördüncü dereceden kök ${m.groupValues[1].trim()}"
        }
        text = rootParenRegex.replace(text) { m ->
            formatRoot(m.groupValues[1].trim(), style)
        }
        text = rootSimpleRegex.replace(text) { m ->
            "karekök ${m.groupValues[1]}"
        }

        // 6. Geometry symbols
        text = angleMeasureRegex.replace(text) { m ->
            "${m.groupValues[1]} açısının ölçüsü"
        }
        text = angleRegex.replace(text) { m ->
            "${m.groupValues[1]} açısı"
        }
        text = triangleRegex.replace(text) { m ->
            "${m.groupValues[1]} üçgeni"
        }
        text = degreeRegex.replace(text) { m ->
            "${m.groupValues[1]} derece"
        }

        // 7. Absolute value
        text = absValueRegex.replace(text) { m ->
            val inner = m.groupValues[1].trim()
            if (style == MathSpeechStyle.DETAILED) {
                "mutlak değer başı $inner mutlak değer sonu"
            } else {
                "mutlak değer $inner"
            }
        }

        // 8. Numeric fractions (e.g., 3/4, -2/5)
        text = numericFractionRegex.replace(text) { m ->
            formatFraction(m.groupValues[1], m.groupValues[2], style)
        }

        // 9. Superscripts and subscripts
        text = unicodeSuperRunRegex.replace(text) { m ->
            val base = m.groupValues[1]
            val exp = decodeSuperscripts(m.groupValues[2])
            formatExponent(base, exp)
        }
        text = caretBracedRegex.replace(text) { m ->
            formatExponent(m.groupValues[1], m.groupValues[2].trim())
        }
        text = caretSimpleRegex.replace(text) { m ->
            formatExponent(m.groupValues[1], m.groupValues[2].trim())
        }
        text = unicodeSubRunRegex.replace(text) { m ->
            val base = m.groupValues[1]
            val sub = decodeSubscripts(m.groupValues[2])
            "$base alt indis $sub"
        }
        text = underscoreBracedRegex.replace(text) { m ->
            "${m.groupValues[1]} alt indis ${m.groupValues[2].trim()}"
        }
        text = underscoreSimpleRegex.replace(text) { m ->
            "${m.groupValues[1]} alt indis ${m.groupValues[2].trim()}"
        }

        // 10. Inequalities, set symbols, geometry, constants, operators
        text = text
            .replace("≤", " küçük eşittir ")
            .replace("≥", " büyük eşittir ")
            .replace("≠", " eşit değildir ")
            .replace("≈", " yaklaşık eşittir ")
            .replace("⇒", " ise ")
            .replace("⇔", " ancak ve ancak ")
            .replace("→", " giderken ")
            .replace("∈", " elemanıdır ")
            .replace("∉", " elemanı değildir ")
            .replace("⊆", " alt kümesidir veya eşittir ")
            .replace("⊂", " alt kümesidir ")
            .replace("∪", " birleşim ")
            .replace("∩", " kesişim ")
            .replace("∅", " boş küme ")
            .replace("∖", " fark ")
            .replace("⊥", " diktir ")
            .replace("∥", " paraleldir ")
            .replace("∞", " sonsuz ")
            .replace("π", " pi ")
            .replace("±", " artı eksi ")
            .replace("×", " çarpı ")
            .replace("·", " çarpı ")
            .replace("÷", " bölü ")
            .replace("=", " eşittir ")
            .replace("<", " küçüktür ")
            .replace(">", " büyüktür ")

        // 11. Arithmetic signs
        text = negativeSignBeforeNumberRegex.replace(text) { m ->
            "eksi ${m.groupValues[1]}"
        }
        text = minusBetweenTermsRegex.replace(text, " eksi ")
        text = plusBetweenTermsRegex.replace(text, " artı ")

        // 12. Detailed parentheses boundaries if requested
        if (style == MathSpeechStyle.DETAILED) {
            text = text
                .replace("(", " parantez aç ")
                .replace(")", " parantez kapa ")
        } else {
            text = text.replace("(", " ").replace(")", " ")
        }

        // Clean extra spaces and spaces before punctuation
        return multiSpaceRegex.replace(text, " ")
            .replace(" ,", ",")
            .replace(" .", ".")
            .replace(" ?", "?")
            .trim()
    }

    private fun formatFraction(numerator: String, denominator: String, style: MathSpeechStyle): String {
        return if (style == MathSpeechStyle.DETAILED) {
            "kesir başı $numerator bölü $denominator kesir sonu"
        } else {
            "$numerator bölü $denominator"
        }
    }

    private fun formatRoot(inside: String, style: MathSpeechStyle): String {
        return if (style == MathSpeechStyle.DETAILED) {
            "karekök başı $inside karekök sonu"
        } else {
            "karekök $inside"
        }
    }

    private fun formatExponent(base: String, exp: String): String {
        return when (exp) {
            "2" -> "$base kare"
            "3" -> "$base küp"
            else -> "$base üssü $exp"
        }
    }

    private fun trigName(raw: String): String = when (raw.lowercase()) {
        "sin" -> "sinüs"
        "cos" -> "kosinüs"
        "tan" -> "tanjant"
        "cot" -> "kotanjant"
        else -> raw
    }

    private fun decodeSuperscripts(raw: String): String = buildString {
        raw.forEach { append(superscriptMap[it] ?: it) }
    }

    private fun decodeSubscripts(raw: String): String = buildString {
        raw.forEach { append(subscriptMap[it] ?: it) }
    }
}
