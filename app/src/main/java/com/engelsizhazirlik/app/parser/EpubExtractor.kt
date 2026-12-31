package com.engelsizhazirlik.app.parser

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipInputStream

/**
 * Parses EPUB (.epub) archives in OPF spine reading order using Jsoup, preserving
 * <h1>-<h3> headings, <sup>/<sub> math scripts, <u> underlined exam expressions, and images.
 */
object EpubExtractor {

    fun extract(file: File, figuresDir: File): List<ExtractedDocumentPage> {
        if (!file.exists() || file.length() == 0L) {
            throw EmptyDocumentException()
        }
        if (!DocxExtractor.hasZipMagicBytes(file)) {
            throw CorruptDocumentException()
        }

        figuresDir.mkdirs()
        val entries = linkedMapOf<String, ByteArray>()
        val imagePaths = mutableMapOf<String, String>()

        val pages = try {
            ZipInputStream(file.inputStream().buffered()).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val lower = entry.name.lowercase()
                        val ext = lower.substringAfterLast('.', "")
                        if (ext in setOf("png", "jpg", "jpeg", "webp")) {
                            val outFile = File(figuresDir, "epub_${UUID.randomUUID()}.$ext")
                            FileOutputStream(outFile).use { out -> zip.copyTo(out) }
                            imagePaths[entry.name] = outFile.absolutePath
                        } else if (ext in setOf("xml", "opf", "xhtml", "html", "htm")) {
                            entries[entry.name] = zip.readBytes()
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }

            if (entries.isEmpty()) {
                throw CorruptDocumentException()
            }

            val orderedHtmlNames = resolveSpineOrder(entries)
            if (orderedHtmlNames.isEmpty()) {
                throw CorruptDocumentException()
            }

            val collected = mutableListOf<ExtractedDocumentPage>()
            var pageNum = 1

            for (htmlPath in orderedHtmlNames) {
                val bytes = entries[htmlPath] ?: continue
                val html = TxtExtractor.decodeBytes(bytes)
                val doc = Jsoup.parse(html)
                val body = doc.body() ?: continue
                val pageText = renderNodeTree(body).replace(Regex("""\n{3,}"""), "\n\n").trim()
                if (pageText.isBlank()) continue

                val pageFigures = doc.select("img").mapNotNull { img ->
                    val src = img.attr("src").substringAfterLast('/')
                    imagePaths.entries.firstOrNull { it.key.endsWith(src, ignoreCase = true) }?.value
                }

                collected.add(
                    ExtractedDocumentPage(
                        pageNumber = pageNum++,
                        text = pageText,
                        figurePaths = pageFigures
                    )
                )
            }
            collected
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

    private fun resolveSpineOrder(entries: Map<String, ByteArray>): List<String> {
        val containerBytes = entries.entries.firstOrNull {
            it.key.equals("META-INF/container.xml", ignoreCase = true)
        }?.value
        if (containerBytes != null) {
            val containerDoc = Jsoup.parse(String(containerBytes, Charsets.UTF_8))
            val opfPath = containerDoc.selectFirst("rootfile")?.attr("full-path")
            val opfEntry = entries.entries.firstOrNull {
                opfPath != null && it.key.equals(opfPath, ignoreCase = true)
            } ?: entries.entries.firstOrNull { it.key.endsWith(".opf", ignoreCase = true) }

            if (opfEntry != null) {
                val baseDir = opfEntry.key.substringBeforeLast('/', "")
                val opfDoc = Jsoup.parse(String(opfEntry.value, Charsets.UTF_8))
                val manifest = opfDoc.select("manifest > item").associate { item ->
                    val id = item.attr("id")
                    val href = item.attr("href")
                    val resolved = if (baseDir.isNotEmpty()) "$baseDir/$href" else href
                    id to resolved
                }
                val spineList = opfDoc.select("spine > itemref").mapNotNull { ref ->
                    val candidate = manifest[ref.attr("idref")] ?: return@mapNotNull null
                    entries.keys.firstOrNull { it.equals(candidate, ignoreCase = true) }
                        ?: entries.keys.firstOrNull { it.endsWith(candidate.substringAfterLast('/'), ignoreCase = true) }
                }
                if (spineList.isNotEmpty()) return spineList
            }
        }
        return entries.keys
            .filter {
                val lower = it.lowercase()
                lower.endsWith(".xhtml") || lower.endsWith(".html") || lower.endsWith(".htm")
            }
            .sorted()
    }

    private fun renderNodeTree(node: Node): String {
        if (node is TextNode) return node.text()
        if (node !is Element) return ""

        val tag = node.tagName().lowercase()
        val childrenText = buildString {
            node.childNodes().forEach { append(renderNodeTree(it)) }
        }
        val styleAttr = node.attr("style").lowercase()
        val isCssUnderline = tag == "span" && styleAttr.contains("text-decoration") && styleAttr.contains("underline")
        return when {
            tag in setOf("h1", "h2", "h3", "h4") -> "\n\n${childrenText.trim()}\n\n"
            tag in setOf("p", "div", "li", "tr") -> "${childrenText.trim()}\n"
            tag == "br" -> "\n"
            tag == "u" || isCssUnderline ->
                "${TurkishExamTextNormalizer.UNDERLINE_START}${childrenText.trim()}${TurkishExamTextNormalizer.UNDERLINE_END}"
            tag == "sup" -> "^{${childrenText.trim()}}"
            tag == "sub" -> "_{${childrenText.trim()}}"
            tag == "script" || tag == "style" -> ""
            else -> childrenText
        }
    }
}
