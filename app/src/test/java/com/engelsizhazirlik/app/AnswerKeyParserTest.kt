package com.engelsizhazirlik.app

import com.engelsizhazirlik.app.parser.AnswerKeyParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnswerKeyParserTest {

    @Test
    fun parsesCompactAndPunctuatedAnswerKeys() {
        val parsed = AnswerKeyParser.parse("1A 2C 3D 4B 5E")
        assertEquals(0, parsed.globalAnswers[1])
        assertEquals(2, parsed.globalAnswers[2])
        assertEquals(3, parsed.globalAnswers[3])
        assertEquals(1, parsed.globalAnswers[4])
        assertEquals(4, parsed.globalAnswers[5])

        val punctuated = AnswerKeyParser.parse("1-B, 2.E, 3) A")
        assertEquals(1, punctuated.globalAnswers[1])
        assertEquals(4, punctuated.globalAnswers[2])
        assertEquals(0, punctuated.globalAnswers[3])
    }

    @Test
    fun parsesMultiTestBlocks() {
        val raw = """
            Test 1
            1A 2B
            Test 2
            1C 2D
        """.trimIndent()
        val parsed = AnswerKeyParser.parse(raw)
        assertTrue(parsed.byTestName.containsKey("TEST 1"))
        assertTrue(parsed.byTestName.containsKey("TEST 2"))
        assertEquals(0, parsed.byTestName["TEST 1"]?.get(1))
        assertEquals(3, parsed.byTestName["TEST 2"]?.get(2))
    }

    @Test
    fun parsesTurkishVoiceDictationTranscript() {
        val parsed = AnswerKeyParser.parse("bir A, iki C, üç Denizli, on iki Edirne, yirmi bir Bursa")
        assertEquals(0, parsed.globalAnswers[1])
        assertEquals(2, parsed.globalAnswers[2])
        assertEquals(3, parsed.globalAnswers[3])
        assertEquals(4, parsed.globalAnswers[12])
        assertEquals(1, parsed.globalAnswers[21])
    }
}
