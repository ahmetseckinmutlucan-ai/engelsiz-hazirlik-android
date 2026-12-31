package com.engelsizhazirlik.app

import com.engelsizhazirlik.app.domain.model.TargetExam
import com.engelsizhazirlik.app.domain.usecase.NetScoreCalculator
import org.junit.Assert.assertEquals
import org.junit.Test

class NetScoreCalculatorTest {

    @Test
    fun lgsUsesThreeWrongsPerRight() {
        val res = NetScoreCalculator.calculate(correctCount = 15, wrongCount = 3, blankCount = 2, targetExam = TargetExam.LGS)
        assertEquals(3, res.penaltyDivisor)
        assertEquals(14.0, res.netScore, 0.001)
        assertEquals("14", res.formatTurkish())

        val frac = NetScoreCalculator.calculate(correctCount = 10, wrongCount = 2, blankCount = 0, targetExam = TargetExam.LGS)
        assertEquals(9.33, frac.netScore, 0.001)
        assertEquals("9,33", frac.formatTurkish())
    }

    @Test
    fun ekpssYksKpssOtherUseFourWrongsPerRight() {
        for (exam in listOf(TargetExam.EKPSS, TargetExam.YKS, TargetExam.KPSS, TargetExam.OTHER)) {
            val res = NetScoreCalculator.calculate(correctCount = 16, wrongCount = 3, blankCount = 1, targetExam = exam)
            assertEquals(4, res.penaltyDivisor)
            assertEquals(15.25, res.netScore, 0.001)
            assertEquals("15,25", res.formatTurkish())
        }
    }

    @Test
    fun handlesZeroAndNegativeNetScoresCleanly() {
        val negative = NetScoreCalculator.calculate(correctCount = 0, wrongCount = 4, blankCount = 6, targetExam = TargetExam.KPSS)
        assertEquals(-1.0, negative.netScore, 0.001)
        assertEquals("-1", negative.formatTurkish())

        val zero = NetScoreCalculator.calculate(correctCount = 1, wrongCount = 4, blankCount = 0, targetExam = TargetExam.EKPSS)
        assertEquals(0.0, zero.netScore, 0.001)
        assertEquals("0", zero.formatTurkish())
    }
}
