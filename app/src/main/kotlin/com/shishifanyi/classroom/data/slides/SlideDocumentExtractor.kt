package com.shishifanyi.classroom.data.slides

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

data class ExtractedSlideDocument(
    val fileName: String,
    val text: String,
    val unitCount: Int,
    val unitLabel: String,
    val truncated: Boolean
)

/**
 * Local courseware document text extractor supporting .pdf, .pptx, .docx, .txt, .md, .srt, and .csv.
 * Keeps XML parsing XXE-safe and guards file/ZIP sizes to prevent OOM or zip bombs.
 */
object SlideDocumentExtractor {
    const val MAX_FILE_BYTES = 25L * 1024L * 1024L
    const val MAX_EXTRACTED_CHARS = 30_000
    const val MAX_ZIP_ENTRIES = 1000
    const val MAX_ZIP_ENTRY_BYTES = 4L * 1024L * 1024L

    private val pdfBoxInitialized = AtomicBoolean(false)
    private val slideXmlRegex = Regex("^ppt/slides/slide(\\d+)\\.xml$", RegexOption.IGNORE_CASE)
    private val notesXmlRegex = Regex("^ppt/notesSlides/notesSlide(\\d+)\\.xml$", RegexOption.IGNORE_CASE)

    suspend fun extractFromUri(context: Context, uri: Uri): ExtractedSlideDocument =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val fileName = queryDisplayName(context, uri) ?: uri.lastPathSegment ?: "courseware"
            val mimeType = resolver.getType(uri)
            val bytes = resolver.openInputStream(uri)?.use { input ->
                readWithLimit(input, MAX_FILE_BYTES, "课件文件过大（超过 25 MB），请拆分或导出节选后再试")
            } ?: throw IllegalArgumentException("无法读取所选文件")

            extractFromBytes(fileName, mimeType, bytes) { pdfBytes ->
                if (pdfBoxInitialized.compareAndSet(false, true)) {
                    PDFBoxResourceLoader.init(context.applicationContext)
                }
                extractPdfWithPdfBox(pdfBytes)
            }
        }

    fun extractFromBytes(
        fileName: String,
        mimeType: String?,
        bytes: ByteArray,
        pdfTextExtractor: ((ByteArray) -> Pair<String, Int>)? = null
    ): ExtractedSlideDocument {
        if (bytes.isEmpty()) {
            throw IllegalArgumentException("文件内容为空")
        }
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val mime = mimeType?.lowercase().orEmpty()

        return when {
            ext == "ppt" || ext == "doc" -> {
                throw IllegalArgumentException("暂不支持 .ppt/.doc 旧版二进制格式，请另存为 .pptx/.docx/.pdf 后导入")
            }
            ext == "pdf" || mime == "application/pdf" -> {
                val extractor = pdfTextExtractor
                    ?: throw IllegalStateException("PDF 解析器未初始化")
                val (raw, pages) = extractor(bytes)
                val (text, truncated) = cleanAndTruncate(raw)
                if (text.isBlank()) {
                    throw IllegalArgumentException("该 PDF 未包含可提取文字（可能是纯图片扫描件），请转为文字版或复制文本")
                }
                ExtractedSlideDocument(fileName, text, pages, "页", truncated)
            }
            ext == "pptx" || mime.contains("presentationml") -> {
                val (raw, slideCount) = extractPptx(bytes)
                val (text, truncated) = cleanAndTruncate(raw)
                if (text.isBlank()) {
                    throw IllegalArgumentException("该 PPTX 未包含可提取文字")
                }
                ExtractedSlideDocument(fileName, text, slideCount, "页", truncated)
            }
            ext == "docx" || mime.contains("wordprocessingml") -> {
                val (raw, paraCount) = extractDocx(bytes)
                val (text, truncated) = cleanAndTruncate(raw)
                if (text.isBlank()) {
                    throw IllegalArgumentException("该 DOCX 未包含可提取文字")
                }
                ExtractedSlideDocument(fileName, text, paraCount, "段", truncated)
            }
            ext in setOf("txt", "md", "markdown", "srt", "csv") || mime.startsWith("text/") -> {
                val decoded = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
                val (text, truncated) = cleanAndTruncate(decoded)
                if (text.isBlank()) {
                    throw IllegalArgumentException("文本文件内容为空")
                }
                val lineCount = text.lineSequence().count { it.isNotBlank() }
                ExtractedSlideDocument(fileName, text, lineCount, "行", truncated)
            }
            else -> {
                throw IllegalArgumentException("暂不支持此文件格式，请选择 PDF / PPTX / DOCX / TXT / MD")
            }
        }
    }

    private fun extractPdfWithPdfBox(bytes: ByteArray): Pair<String, Int> {
        PDDocument.load(ByteArrayInputStream(bytes)).use { doc ->
            if (doc.isEncrypted) {
                throw IllegalArgumentException("该 PDF 已加密，请先解除密码保护后再导入")
            }
            val totalPages = doc.numberOfPages
            val stripper = PDFTextStripper()
            val sb = StringBuilder()
            for (p in 1..totalPages) {
                stripper.startPage = p
                stripper.endPage = p
                val pageText = stripper.getText(doc).orEmpty().trim()
                if (pageText.isNotEmpty()) {
                    sb.append(pageText).append("\n\n")
                }
                if (sb.length >= MAX_EXTRACTED_CHARS) break
            }
            return sb.toString() to totalPages
        }
    }

    private fun extractPptx(bytes: ByteArray): Pair<String, Int> {
        val slides = mutableListOf<Pair<Int, String>>()
        val notes = mutableListOf<Pair<Int, String>>()
        var entryCount = 0

        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entryCount++
                if (entryCount > MAX_ZIP_ENTRIES) {
                    throw IllegalArgumentException("课件压缩包条目过多，无法安全解析")
                }
                val name = entry.name.replace('\\', '/')
                val slideMatch = slideXmlRegex.matchEntire(name)
                val notesMatch = notesXmlRegex.matchEntire(name)
                if (!entry.isDirectory && (slideMatch != null || notesMatch != null)) {
                    val xmlBytes = readWithLimit(zis, MAX_ZIP_ENTRY_BYTES, "单页课件数据过大")
                    val text = extractXmlTextNodes(xmlBytes, localTagName = "t", paragraphTagName = "p")
                    if (text.isNotBlank()) {
                        if (slideMatch != null) {
                            slides.add(slideMatch.groupValues[1].toInt() to text)
                        } else if (notesMatch != null) {
                            notes.add(notesMatch.groupValues[1].toInt() to text)
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val sortedSlides = slides.sortedBy { it.first }
        val notesByNum = notes.associateBy({ it.first }, { it.second })
        val sb = StringBuilder()
        for ((num, body) in sortedSlides) {
            sb.append("[Slide ").append(num).append("]\n").append(body).append("\n")
            val note = notesByNum[num]
            if (!note.isNullOrBlank()) {
                sb.append("Notes: ").append(note).append("\n")
            }
            sb.append("\n")
            if (sb.length >= MAX_EXTRACTED_CHARS) break
        }
        return sb.toString() to sortedSlides.size
    }

    private fun extractDocx(bytes: ByteArray): Pair<String, Int> {
        var docXmlBytes: ByteArray? = null
        var entryCount = 0
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entryCount++
                if (entryCount > MAX_ZIP_ENTRIES) {
                    throw IllegalArgumentException("文档压缩包条目过多，无法安全解析")
                }
                val name = entry.name.replace('\\', '/')
                if (!entry.isDirectory && name.equals("word/document.xml", ignoreCase = true)) {
                    docXmlBytes = readWithLimit(zis, MAX_ZIP_ENTRY_BYTES, "文档正文数据过大")
                    break
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        val xmlBytes = docXmlBytes ?: throw IllegalArgumentException("未找到 DOCX 正文（word/document.xml）")
        val doc = parseXmlSafely(xmlBytes)
        val paragraphs = mutableListOf<String>()
        val pNodes = doc.getElementsByTagNameNS("*", "p")
        for (i in 0 until pNodes.length) {
            val pEl = pNodes.item(i) as? Element ?: continue
            val tNodes = pEl.getElementsByTagNameNS("*", "t")
            val pText = StringBuilder()
            for (j in 0 until tNodes.length) {
                pText.append(tNodes.item(j).textContent.orEmpty())
            }
            val trimmed = pText.toString().trim()
            if (trimmed.isNotEmpty()) {
                paragraphs.add(trimmed)
            }
        }
        return paragraphs.joinToString("\n") to paragraphs.size
    }

    private fun extractXmlTextNodes(xmlBytes: ByteArray, localTagName: String, paragraphTagName: String): String {
        val doc = parseXmlSafely(xmlBytes)
        val pNodes = doc.getElementsByTagNameNS("*", paragraphTagName)
        if (pNodes.length > 0) {
            val lines = mutableListOf<String>()
            for (i in 0 until pNodes.length) {
                val pEl = pNodes.item(i) as? Element ?: continue
                val tNodes = pEl.getElementsByTagNameNS("*", localTagName)
                val sb = StringBuilder()
                for (j in 0 until tNodes.length) {
                    sb.append(tNodes.item(j).textContent.orEmpty())
                }
                val line = sb.toString().trim()
                if (line.isNotEmpty()) lines.add(line)
            }
            return lines.joinToString("\n")
        }
        val tNodes = doc.getElementsByTagNameNS("*", localTagName)
        val parts = mutableListOf<String>()
        for (i in 0 until tNodes.length) {
            val v = tNodes.item(i).textContent?.trim().orEmpty()
            if (v.isNotEmpty()) parts.add(v)
        }
        return parts.joinToString(" ")
    }

    private fun parseXmlSafely(xmlBytes: ByteArray): Document {
        val dbf = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isXIncludeAware = false
            isExpandEntityReferences = false
            runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        }
        return dbf.newDocumentBuilder().parse(ByteArrayInputStream(xmlBytes))
    }

    private fun readWithLimit(input: java.io.InputStream, maxBytes: Long, errorMsg: String): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) throw IllegalArgumentException(errorMsg)
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun cleanAndTruncate(raw: String): Pair<String, Boolean> {
        val normalized = raw
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace(Regex("[ \\t]{2,}"), " ")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
        return if (normalized.length > MAX_EXTRACTED_CHARS) {
            normalized.substring(0, MAX_EXTRACTED_CHARS).trim() to true
        } else {
            normalized to false
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}
