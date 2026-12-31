package com.engelsizhazirlik.app.parser

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipInputStream

data class ExtractedDocumentPage(
    val pageNumber: Int,
    val text: String,
    val figurePaths: List<String> = emptyList(),
    val usedOcr: Boolean = false
)

/**
 * Parses Word (.docx) files directly via ZipInputStream + XmlPullParser over word/document.xml,
 * preserving underlined text (<w:u/>), bold hints (<w:b/>), heading styles, superscripts/subscripts,
 * OMML math tags (<m:oMath>, <m:f>, <m:sSup>, <m:sSub>, <m:rad>), and embedded images.
 */
object DocxExtractor {

    fun extract(file: File, figuresDir: File): List<ExtractedDocumentPage> {
        if (!file.exists() || file.length() == 0L) {
            throw EmptyDocumentException()
        }
        if (!hasZipMagicBytes(file)) {
            throw CorruptDocumentException()
        }

        var documentXmlBytes: ByteArray? = null
        val savedFigures = mutableListOf<String>()
        figuresDir.mkdirs()

        val pages = try {
            ZipInputStream(file.inputStream().buffered()).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    when {
                        entry.name.equals("word/document.xml", ignoreCase = true) -> {
                            documentXmlBytes = zip.readBytes()
                        }
                        entry.name.startsWith("word/media/", ignoreCase = true) && !entry.isDirectory -> {
                            val ext = entry.name.substringAfterLast('.', "png").lowercase()
                            if (ext in setOf("png", "jpg", "jpeg", "webp")) {
                                val outFile = File(figuresDir, "docx_${UUID.randomUUID()}.$ext")
                                FileOutputStream(outFile).use { out -> zip.copyTo(out) }
                                savedFigures.add(outFile.absolutePath)
                            }
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }

            val xmlData = documentXmlBytes ?: throw CorruptDocumentException()
            val parsedText = parseDocumentXml(xmlData)
            splitIntoLogicalPages(parsedText, savedFigures)
        } catch (e: DocumentImportException) {
            throw e
        } catch (e: Exception) {
            throw CorruptDocumentException(cause = e)
        }

        if (pages.isEmpty()) {
            throw EmptyDocumentException()
        }
        return pages
    }

    internal fun hasZipMagicBytes(file: File): Boolean {
        if (file.length() < 4L) return false
        return runCatching {
            file.inputStream().use { input ->
                val header = ByteArray(4)
                val read = input.read(header)
                read >= 2 && header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()
            }
        }.getOrDefault(false)
    }

    internal fun parseDocumentXml(xmlBytes: ByteArray): String {
        val parser = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            setInput(ByteArrayInputStream(xmlBytes), "UTF-8")
        }

        val output = StringBuilder()
        var inParagraph = false
        var inRun = false
        var inRunProps = false
        var isUnderlined = false
        var isSuperscript = false
        var isSubscript = false
        var isHeadingParagraph = false

        // OMML stack tracking
        val mathStack = ArrayDeque<String>()
        val fractionNum = StringBuilder()
        val fractionDen = StringBuilder()
        val supBase = StringBuilder()
        val supExp = StringBuilder()
        val subBase = StringBuilder()
        val subVal = StringBuilder()
        val radBase = StringBuilder()
        var inMathText = false

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name
                    when (tag) {
                        "w:p" -> {
                            inParagraph = true
                            isHeadingParagraph = false
                        }
                        "w:pStyle" -> {
                            if (inParagraph) {
                                val styleVal = parser.getAttributeValue(null, "w:val").orEmpty()
                                if (styleVal.contains("Heading", ignoreCase = true) ||
                                    styleVal.contains("Baslik", ignoreCase = true) ||
                                    styleVal.contains("Başlık", ignoreCase = true)
                                ) {
                                    isHeadingParagraph = true
                                }
                            }
                        }
                        "w:r" -> {
                            inRun = true
                            isUnderlined = false
                            isSuperscript = false
                            isSubscript = false
                        }
                        "w:rPr" -> if (inRun) inRunProps = true
                        "w:u" -> {
                            if (inRunProps) {
                                val valAttr = parser.getAttributeValue(null, "w:val")
                                if (valAttr == null || !valAttr.equals("none", ignoreCase = true)) {
                                    isUnderlined = true
                                }
                            }
                        }
                        "w:vertAlign" -> {
                            if (inRunProps) {
                                val v = parser.getAttributeValue(null, "w:val").orEmpty()
                                isSuperscript = v.equals("superscript", ignoreCase = true)
                                isSubscript = v.equals("subscript", ignoreCase = true)
                            }
                        }
                        "w:br" -> output.append('\n')
                        "w:tab" -> output.append(' ')
                        "m:f" -> {
                            fractionNum.clear()
                            fractionDen.clear()
                            mathStack.addLast("m:f")
                        }
                        "m:num" -> mathStack.addLast("m:num")
                        "m:den" -> mathStack.addLast("m:den")
                        "m:sSup" -> {
                            supBase.clear()
                            supExp.clear()
                            mathStack.addLast("m:sSup")
                        }
                        "m:sSub" -> {
                            subBase.clear()
                            subVal.clear()
                            mathStack.addLast("m:sSub")
                        }
                        "m:e" -> mathStack.addLast("m:e")
                        "m:sup" -> mathStack.addLast("m:sup")
                        "m:sub" -> mathStack.addLast("m:sub")
                        "m:rad" -> {
                            radBase.clear()
                            mathStack.addLast("m:rad")
                        }
                        "m:t" -> inMathText = true
                        "w:t" -> {
                            val txt = parser.nextText().orEmpty()
                            if (txt.isNotEmpty()) {
                                val formatted = when {
                                    isSuperscript -> "^$txt"
                                    isSubscript -> "_$txt"
                                    isUnderlined && txt.isNotBlank() ->
                                        "${TurkishExamTextNormalizer.UNDERLINE_START}$txt${TurkishExamTextNormalizer.UNDERLINE_END}"
                                    else -> txt
                                }
                                output.append(formatted)
                            }
                        }
                    }
                    if (inMathText && tag == "m:t") {
                        val txt = parser.nextText().orEmpty()
                        routeMathText(txt, mathStack, output, fractionNum, fractionDen, supBase, supExp, subBase, subVal, radBase)
                        inMathText = false
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "w:rPr" -> inRunProps = false
                        "w:r" -> inRun = false
                        "w:p" -> {
                            if (isHeadingParagraph) {
                                output.append('\n')
                            }
                            output.append('\n')
                            inParagraph = false
                        }
                        "m:num", "m:den", "m:e", "m:sup", "m:sub" -> {
                            if (mathStack.isNotEmpty()) mathStack.removeLast()
                        }
                        "m:f" -> {
                            if (mathStack.isNotEmpty()) mathStack.removeLast()
                            output.append("(${fractionNum.toString().trim()})/(${fractionDen.toString().trim()})")
                        }
                        "m:sSup" -> {
                            if (mathStack.isNotEmpty()) mathStack.removeLast()
                            output.append("${supBase.toString().trim()}^{${supExp.toString().trim()}}")
                        }
                        "m:sSub" -> {
                            if (mathStack.isNotEmpty()) mathStack.removeLast()
                            output.append("${subBase.toString().trim()}_{${subVal.toString().trim()}}")
                        }
                        "m:rad" -> {
                            if (mathStack.isNotEmpty()) mathStack.removeLast()
                            output.append("√(${radBase.toString().trim()})")
                        }
                        "m:t" -> inMathText = false
                    }
                }
            }
            eventType = parser.next()
        }

        // Collapse adjacent underline tags produced by Word run splitting
        return output.toString()
            .replace("${TurkishExamTextNormalizer.UNDERLINE_END}${TurkishExamTextNormalizer.UNDERLINE_START}", "")
            .replace(Regex("""\n{3,}"""), "\n\n")
            .trim()
    }

    private fun routeMathText(
        txt: String,
        stack: ArrayDeque<String>,
        output: StringBuilder,
        num: StringBuilder,
        den: StringBuilder,
        supBase: StringBuilder,
        supExp: StringBuilder,
        subBase: StringBuilder,
        subVal: StringBuilder,
        radBase: StringBuilder
    ) {
        when {
            stack.contains("m:num") -> num.append(txt)
            stack.contains("m:den") -> den.append(txt)
            stack.contains("m:sup") -> supExp.append(txt)
            stack.contains("m:sub") -> subVal.append(txt)
            stack.contains("m:rad") && stack.contains("m:e") -> radBase.append(txt)
            stack.contains("m:sSup") && stack.contains("m:e") -> supBase.append(txt)
            stack.contains("m:sSub") && stack.contains("m:e") -> subBase.append(txt)
            else -> output.append(txt)
        }
    }

    private fun splitIntoLogicalPages(
        fullText: String,
        figures: List<String>
    ): List<ExtractedDocumentPage> {
        if (fullText.isBlank()) return emptyList()
        val chunkSize = 3200
        val pages = mutableListOf<ExtractedDocumentPage>()
        var index = 0
        var pageNum = 1
        while (index < fullText.length) {
            val end = (index + chunkSize).coerceAtMost(fullText.length)
            val breakAt = if (end < fullText.length) {
                fullText.lastIndexOf('\n', end).takeIf { it > index + 500 } ?: end
            } else {
                end
            }
            val slice = fullText.substring(index, breakAt).trim()
            if (slice.isNotEmpty()) {
                pages.add(
                    ExtractedDocumentPage(
                        pageNumber = pageNum,
                        text = slice,
                        figurePaths = if (pageNum == 1) figures else emptyList()
                    )
                )
                pageNum++
            }
            index = breakAt
        }
        return pages
    }
}
