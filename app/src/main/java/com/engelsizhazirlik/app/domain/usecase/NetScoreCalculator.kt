package com.engelsizhazirlik.app.domain.usecase

import com.engelsizhazirlik.app.domain.model.TargetExam
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

data class NetScoreResult(
    val correctCount: Int,
    val wrongCount: Int,
    val blankCount: Int,
    val penaltyDivisor: Int,
    val netScore: Double
) {
    fun formatTurkish(): String = NetScoreCalculator.formatTurkishDecimal(netScore)
}

object NetScoreCalculator {
    private val turkishLocale: Locale = Locale.forLanguageTag("tr-TR")

    fun calculate(
        correctCount: Int,
        wrongCount: Int,
        blankCount: Int,
        targetExam: TargetExam
    ): NetScoreResult {
        val safeCorrect = correctCount.coerceAtLeast(0)
        val safeWrong = wrongCount.coerceAtLeast(0)
        val safeBlank = blankCount.coerceAtLeast(0)
        val divisor = targetExam.wrongPerRight
        val rawNet = if (divisor <= 0) {
            safeCorrect.toDouble()
        } else {
            safeCorrect - (safeWrong.toDouble() / divisor.toDouble())
        }
        val rounded = round(rawNet * 100.0) / 100.0
        return NetScoreResult(
            correctCount = safeCorrect,
            wrongCount = safeWrong,
            blankCount = safeBlank,
            penaltyDivisor = divisor,
            netScore = if (abs(rounded) < 0.0001) 0.0 else rounded
        )
    }

    fun formatTurkishDecimal(value: Double): String {
        val rounded = round(value * 100.0) / 100.0
        val normalized = if (abs(rounded) < 0.0001) 0.0 else rounded
        val formatted = String.format(turkishLocale, "%.2f", normalized)
        return formatted
            .replace(".", ",")
            .trimEnd('0')
            .trimEnd(',')
            .ifEmpty { "0" }
    }
}
