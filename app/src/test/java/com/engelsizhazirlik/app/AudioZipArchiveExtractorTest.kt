package com.engelsizhazirlik.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.engelsizhazirlik.app.parser.AudioZipArchiveExtractor
import com.engelsizhazirlik.app.parser.ZipEntryKind
import com.engelsizhazirlik.app.parser.ZipSlipSecurityException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AudioZipArchiveExtractorTest {

    private lateinit var context: Context
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        tempDir = File(context.cacheDir, "audio_zip_test_${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun sortPathsNaturally_ordersNumericTracksCorrectly() {
        val shuffled = listOf("10.mp3", "2.mp3", "1.mp3", "20.mp3", "3.mp3")
        assertEquals(
            listOf("1.mp3", "2.mp3", "3.mp3", "10.mp3", "20.mp3"),
            AudioZipArchiveExtractor.sortPathsNaturally(shuffled)
        )

        val nested = listOf(
            "Genel_Yetenek/10.mp3",
            "Genel_Yetenek/2.mp3",
            "Genel_Yetenek/1.mp3",
            "Genel_Kultur/2.mp3",
            "Genel_Kultur/1.mp3"
        )
        assertEquals(
            listOf(
                "Genel_Kultur/1.mp3",
                "Genel_Kultur/2.mp3",
                "Genel_Yetenek/1.mp3",
                "Genel_Yetenek/2.mp3",
                "Genel_Yetenek/10.mp3"
            ),
            AudioZipArchiveExtractor.sortPathsNaturally(nested)
        )
    }

    @Test
    fun extract_rejectsZipSlipTraversalAndWritesNothingOutsideDest() {
        val traversalCases = listOf("../../zararli.mp3", "alt/../../../zararli.mp3")
        traversalCases.forEachIndexed { idx, badEntryName ->
            val zipFile = File(tempDir, "evil_$idx.zip")
            ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
                zos.putNextEntry(ZipEntry(badEntryName))
                zos.write(byteArrayOf(0x49, 0x44, 0x33, 0x03))
                zos.closeEntry()
            }

            val extractRoot = File(tempDir, "dest_$idx").apply { mkdirs() }
            try {
                AudioZipArchiveExtractor.extract(zipFile, extractRoot)
                fail("Expected ZipSlipSecurityException for $badEntryName")
            } catch (_: ZipSlipSecurityException) {
                // Expected security rejection
            }
            assertFalse("Escaped file must never exist", File(tempDir, "zararli.mp3").exists())
            assertFalse("Escaped file must never exist at cacheDir", File(context.cacheDir, "zararli.mp3").exists())
        }
    }

    @Test
    fun extract_derivesTurkishHintsHandlesMixedZipAndCleansUpOnClose() {
        val zipFile = File(tempDir, "ekpss_audio_mixed.zip")
        val dummyMp3 = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x00)
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            fun addEntry(name: String, bytes: ByteArray) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
            addEntry("Genel_Yetenek/01_Turkce_Test1.mp3", dummyMp3)
            addEntry("Genel_Yetenek/10.mp3", dummyMp3)
            addEntry("Genel_Yetenek/2.mp3", dummyMp3)
            addEntry("Genel_Yetenek/1.mp3", dummyMp3)
            addEntry("Cevap_Anahtari.mp3", dummyMp3)
            addEntry("Cevap_Anahtari.txt", "1A 2C 3D".toByteArray(Charsets.UTF_8))
            addEntry("Ek_Not.txt", "Kısa ek açıklama metni.".toByteArray(Charsets.UTF_8))
            addEntry("__MACOSX/._1.mp3", dummyMp3)
        }

        val extractRoot = File(tempDir, "extract_ok").apply { mkdirs() }
        val bundleRoot: File
        AudioZipArchiveExtractor.extract(zipFile, extractRoot).use { bundle ->
            bundleRoot = bundle.rootDir
            assertTrue(bundleRoot.exists())
            assertEquals(5, bundle.audioItems.size)
            assertEquals(
                listOf("Cevap_Anahtari.mp3", "Genel_Yetenek/1.mp3", "Genel_Yetenek/01_Turkce_Test1.mp3", "Genel_Yetenek/2.mp3", "Genel_Yetenek/10.mp3"),
                bundle.audioItems.map { it.relativePath }
            )

            val answerAudio = bundle.audioItems.first { it.displayFileName == "Cevap_Anahtari.mp3" }
            assertTrue(answerAudio.isAnswerKeyFile)

            val turkceTest1 = bundle.audioItems.first { it.displayFileName == "01_Turkce_Test1.mp3" }
            assertEquals("Türkçe", turkceTest1.subjectHint)
            assertNotNull(turkceTest1.sectionHint)
            assertTrue("Hint should mention Test 1: ${turkceTest1.sectionHint}", turkceTest1.sectionHint!!.contains("Test 1"))

            val pureTrack = bundle.audioItems.first { it.displayFileName == "2.mp3" }
            assertEquals("Genel Yetenek", pureTrack.subjectHint)
            assertEquals("Genel Yetenek", pureTrack.sectionHint)

            assertEquals(1, bundle.answerKeyTextItems.size)
            assertEquals(1, bundle.documentItems.size)
            assertEquals(ZipEntryKind.TEXT, bundle.documentItems.first().kind)
        }

        assertFalse("Temp bundle root directory must be deleted on close()", bundleRoot.exists())
    }
}
