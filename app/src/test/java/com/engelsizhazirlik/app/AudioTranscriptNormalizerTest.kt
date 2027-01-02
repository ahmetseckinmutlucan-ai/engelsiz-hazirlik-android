package com.engelsizhazirlik.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.engelsizhazirlik.app.domain.model.QuestionOption
import com.engelsizhazirlik.app.domain.model.SectionType
import com.engelsizhazirlik.app.parser.AnswerKeyParser
import com.engelsizhazirlik.app.parser.AudioChunker
import com.engelsizhazirlik.app.parser.AudioTranscriptNormalizer
import com.engelsizhazirlik.app.parser.BookStructureParser
import com.engelsizhazirlik.app.parser.ExtractedDocumentPage
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AudioTranscriptNormalizerTest {

    private lateinit var context: Context
    private lateinit var tempDir: File
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        tempDir = File(context.cacheDir, "audio_norm_test_${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun normalizesVerbalHeadersPhoneticCityOptionsMathAndTailAnswerKey() {
        val rawTranscript = """
            Birinci soru: Türkiye'de en çok göl bulunan bölgemiz hangisidir?
            Adana İç Anadolu, Bursa Doğu Anadolu, Ceyhan Ege, Denizli Bursa, Edirne Marmara.
            Soru iki: x kare artı üç x bölü iki eşittir beş ise denklem nasıl yazılır?
            A Adana x kare, B Bursa x küp, C Ceyhan karekök x, D Denizli x üssü dört, E Edirne beş.
            3. soru: Aşağıdaki ifadelerden hangisi yanlıştır?
            A şıkkı Birinci ifade, B şıkkı İkinci ifade, C şıkkı Üçüncü ifade, D şıkkı Dördüncü ifade, E şıkkı Beşinci ifade.
            Cevap anahtarı: bir Ceyhan, iki Adana, üçüncü soru Bursa.
        """.trimIndent()

        val split = AudioTranscriptNormalizer.normalizeWithAnswerKeySplit(rawTranscript)
        assertTrue("Expected extracted tail answer key: ${split.extractedAnswerKeyText}", split.extractedAnswerKeyText.isNotBlank())

        val parsed = BookStructureParser.parse(
            title = "Sesli Deneme",
            sourceFormat = "mp3",
            pages = listOf(ExtractedDocumentPage(1, split.structuredText))
        )

        assertTrue("Questions must NEVER become STUDY_NOTE", parsed.sections.none { it.type == SectionType.STUDY_NOTE.name })
        assertEquals(3, parsed.questions.size)

        val q1Opts = json.decodeFromString<List<QuestionOption>>(parsed.questions[0].optionsJson)
        assertEquals(5, q1Opts.size)
        // Verify city name as option D's answer value ("Denizli Bursa") is preserved!
        assertEquals("Bursa", q1Opts.first { it.label == "D" }.displayText)

        val q2 = parsed.questions[1]
        assertTrue("Spoken math display should contain x²: ${q2.displayText}", q2.displayText.contains("x²"))
        assertTrue("Spoken math display should contain / 2: ${q2.displayText}", q2.displayText.contains("/ 2"))
        assertTrue("Spoken math speech should contain x kare: ${q2.spokenText}", q2.spokenText.contains("x kare"))

        val q3 = parsed.questions[2]
        assertTrue("Negative stem should be flagged", q3.isNegativeStem)

        // Verify spoken answer key matches: 1->C(2), 2->A(0), 3->B(1)
        assertEquals(2, parsed.questions[0].correctOptionIndex)
        assertEquals(0, parsed.questions[1].correctOptionIndex)
        assertEquals(1, parsed.questions[2].correctOptionIndex)
    }

    @Test
    fun answerKeyParser_parsesOrdinalSpokenAndMultiSubjectKeys() {
        val singleVoice = AnswerKeyParser.parseVoiceTranscript("bir Ceyhan, iki Adana, üçüncü soru cevabı Bursa, dördüncü Edirne")
        assertEquals(mapOf(1 to 2, 2 to 0, 3 to 1, 4 to 4), singleVoice)

        val multiSubject = AnswerKeyParser.parse("Genel Yetenek bir Adana iki Ceyhan Genel Kültür bir Denizli iki Bursa")
        assertEquals(0, multiSubject.byTestName["GENEL YETENEK"]?.get(1))
        assertEquals(2, multiSubject.byTestName["GENEL YETENEK"]?.get(2))
        assertEquals(3, multiSubject.byTestName["GENEL KÜLTÜR"]?.get(1))
        assertEquals(1, multiSubject.byTestName["GENEL KÜLTÜR"]?.get(2))
    }

    @Test
    fun audioChunker_splitsOversizedWavAndMp3Below8MbAndDeletesTempSlices() = runBlocking {
        // 1. Create a valid 8.6 MB PCM WAV file
        val wavDataBytes = 8_600_000
        val wavFile = File(tempDir, "long_recording.wav")
        FileOutputStream(wavFile).use { out ->
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray(Charsets.US_ASCII))
            header.putInt(wavDataBytes + 36)
            header.put("WAVE".toByteArray(Charsets.US_ASCII))
            header.put("fmt ".toByteArray(Charsets.US_ASCII))
            header.putInt(16)
            header.putShort(1) // PCM
            header.putShort(1) // Mono
            header.putInt(16000)
            header.putInt(32000)
            header.putShort(2) // blockAlign
            header.putShort(16) // bitsPerSample
            header.put("data".toByteArray(Charsets.US_ASCII))
            header.putInt(wavDataBytes)
            out.write(header.array())
            val block = ByteArray(64 * 1024)
            var remaining = wavDataBytes
            while (remaining > 0) {
                val n = minOf(block.size, remaining)
                out.write(block, 0, n)
                remaining -= n
            }
        }

        val workDirWav = File(tempDir, "wav_chunks").apply { mkdirs() }
        val seenWavSlices = mutableListOf<File>()
        val wavSizes = AudioChunker.processChunksSequentially(wavFile, "wav", workDirWav) { slice ->
            assertTrue(slice.isTemporarySlice)
            assertTrue("WAV chunk must start with RIFF", slice.file.inputStream().use { ins ->
                val b = ByteArray(4)
                ins.read(b) == 4 && String(b, Charsets.US_ASCII) == "RIFF"
            })
            assertTrue("WAV chunk must be < 8 MB, was ${slice.file.length()}", slice.file.length() < 8L * 1024 * 1024)
            seenWavSlices.add(slice.file)
            slice.file.length()
        }
        assertTrue("Expected >= 2 WAV chunks, got ${wavSizes.size}", wavSizes.size >= 2)
        assertTrue("All temporary WAV chunks must be deleted", seenWavSlices.none { it.exists() })

        // 2. Create a synthetic 8.6 MB MP3 stream with ID3 header and sync frames (0xFF 0xFB)
        val mp3File = File(tempDir, "long_recording.mp3")
        FileOutputStream(mp3File).use { out ->
            val id3 = ByteArray(10)
            id3[0] = 'I'.code.toByte()
            id3[1] = 'D'.code.toByte()
            id3[2] = '3'.code.toByte()
            out.write(id3)
            val frame = ByteArray(417)
            frame[0] = 0xFF.toByte()
            frame[1] = 0xFB.toByte()
            frame[2] = 0x90.toByte()
            repeat(20_650) { out.write(frame) }
        }
        val workDirMp3 = File(tempDir, "mp3_chunks").apply { mkdirs() }
        val seenMp3Slices = mutableListOf<File>()
        val mp3Sizes = AudioChunker.processChunksSequentially(mp3File, "mp3", workDirMp3) { slice ->
            assertTrue(slice.isTemporarySlice)
            assertTrue("MP3 chunk must be < 8 MB, was ${slice.file.length()}", slice.file.length() < 8L * 1024 * 1024)
            seenMp3Slices.add(slice.file)
            slice.file.length()
        }
        assertTrue("Expected >= 2 MP3 chunks, got ${mp3Sizes.size}", mp3Sizes.size >= 2)
        assertTrue("All temporary MP3 chunks must be deleted", seenMp3Slices.none { it.exists() })
        assertFalse("Empty dummy check for unused flag warning", workDirMp3.listFiles().orEmpty().isNotEmpty())
    }
}
