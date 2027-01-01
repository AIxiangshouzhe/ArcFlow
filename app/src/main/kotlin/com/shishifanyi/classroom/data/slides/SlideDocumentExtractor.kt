package com.shishifanyi.classroom.data.slides

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.StringReader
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
    const val MAX_TOTAL_UNCOMPRESSED_BYTES = 20L * 1024L * 1024L

    private val ole2Header = byteArrayOf(
        0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(),
        0xA1.toByte(), 0xB1.toByte(), 0x1A.toByte(), 0xE1.toByte()
    )
    private val pdfBoxInitLock = Any()
    @Volatile private var pdfBoxInitialized = false
    private val slideXmlRegex = Regex("^ppt/slides/slide(\\d+)\\.xml$", RegexOption.IGNORE_CASE)
    private val notesXmlRegex = Regex("^ppt/notesSlides/notesSlide(\\d+)\\.xml$", RegexOption.IGNORE_CASE)

    private data class RawExtractResult(
        val raw: String,
        val unitCount: Int,
        val hitLimit: Boolean
    )

    suspend fun extractFromUri(context: Context, uri: Uri): ExtractedSlideDocument =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val fileName = queryDisplayName(context, uri) ?: uri.lastPathSegment ?: "courseware"
            val mimeType = resolver.getType(uri)
            val bytes = resolver.openInputStream(uri)?.use { input ->
                readWithLimit(input, MAX_FILE_BYTES, "课件文件过大（超过 25 MB），请拆分或导出节选后再试")
            } ?: throw IllegalArgumentException("无法读取所选文件")

            extractFromBytesInternal(fileName, mimeType, bytes) { pdfBytes ->
                ensurePdfBoxInitialized(context.applicationContext)
                extractPdfRaw(pdfBytes)
            }
        }

    private fun ensurePdfBoxInitialized(appContext: Context) {
        if (pdfBoxInitialized) return
        synchronized(pdfBoxInitLock) {
            if (!pdfBoxInitialized) {
                PDFBoxResourceLoader.init(appContext)
                pdfBoxInitialized = true
            }
        }
    }

    private fun isOle2CompoundFile(bytes: ByteArray): Boolean {
        if (bytes.size < ole2Header.size) return false
        for (i in ole2Header.indices) {
            if (bytes[i] != ole2Header[i]) return false
        }
        return true
    }

    fun extractFromBytes(
        fileName: String,
        mimeType: String?,
        bytes: ByteArray,
        pdfTextExtractor: ((ByteArray) -> Pair<String, Int>)? = null
    ): ExtractedSlideDocument = extractFromBytesInternal(
        fileName = fileName,
        mimeType = mimeType,
        bytes = bytes,
        pdfRawExtractor = pdfTextExtractor?.let { fn ->
            { pdfBytes ->
                val pair = fn(pdfBytes)
                RawExtractResult(pair.first, pair.second, false)
            }
        }
    )

    private fun extractFromBytesInternal(
        fileName: String,
        mimeType: String?,
        bytes: ByteArray,
        pdfRawExtractor: ((ByteArray) -> RawExtractResult)? = null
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
                val res = pdfRawExtractor?.invoke(bytes)
                    ?: throw IllegalStateException("PDF 解析器未初始化")
                val (text, truncated) = cleanAndTruncate(res.raw, res.hitLimit)
                if (text.isBlank()) {
                    throw IllegalArgumentException("该 PDF 未包含可提取文字（可能是纯图片扫描件），请转为文字版或复制文本")
                }
                ExtractedSlideDocument(fileName, text, res.unitCount, "页", truncated)
            }
            ext == "pptx" || mime.contains("presentationml") -> {
                val res = extractPptx(bytes)
                val (text, truncated) = cleanAndTruncate(res.raw, res.hitLimit)
                if (text.isBlank()) {
                    throw IllegalArgumentException("该 PPTX 未包含可提取文字")
                }
                ExtractedSlideDocument(fileName, text, res.unitCount, "页", truncated)
            }
            ext == "docx" || mime.contains("wordprocessingml") -> {
                val res = extractDocx(bytes)
                val (text, truncated) = cleanAndTruncate(res.raw, res.hitLimit)
                if (text.isBlank()) {
                    throw IllegalArgumentException("该 DOCX 未包含可提取文字")
                }
                ExtractedSlideDocument(fileName, text, res.unitCount, "段", truncated)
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

    private fun extractPdfRaw(bytes: ByteArray): RawExtractResult {
        val doc = try {
            PDDocument.load(ByteArrayInputStream(bytes))
        } catch (_: InvalidPasswordException) {
            throw IllegalArgumentException("该 PDF 已加密，请先解除密码保护后再导入")
        }
        doc.use {
            val totalPages = it.numberOfPages
            val stripper = PDFTextStripper()
            val sb = StringBuilder()
            var hitLimit = false
            for (p in 1..totalPages) {
                stripper.startPage = p
                stripper.endPage = p
                val pageText = stripper.getText(it).orEmpty().trim()
                if (pageText.isNotEmpty()) {
                    sb.append(pageText).append("\n\n")
                }
                if (sb.length >= MAX_EXTRACTED_CHARS) {
                    if (p < totalPages) hitLimit = true
                    break
                }
            }
            return RawExtractResult(sb.toString(), totalPages, hitLimit)
        }
    }

    private fun extractPptx(bytes: ByteArray): RawExtractResult {
        if (isOle2CompoundFile(bytes)) {
            throw IllegalArgumentException("该 Office 文档已加密（或为旧版二进制格式），请先解除密码保护或另存为未加密的 .pptx/.docx")
        }
        val slides = mutableMapOf<Int, String>()
        val notes = mutableMapOf<Int, String>()
        var entryCount = 0
        var totalUncompressed = 0L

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
                    val remaining = MAX_TOTAL_UNCOMPRESSED_BYTES - totalUncompressed
                    if (remaining <= 0L) {
                        throw IllegalArgumentException("课件解压后体积过大（超过 20 MB），请拆分后再试")
                    }
                    val entryLimit = minOf(MAX_ZIP_ENTRY_BYTES, remaining)
                    val entryMsg = if (remaining < MAX_ZIP_ENTRY_BYTES) {
                        "课件解压后体积过大（超过 20 MB），请拆分后再试"
                    } else {
                        "单页课件数据过大"
                    }
                    val xmlBytes = readWithLimit(zis, entryLimit, entryMsg)
                    totalUncompressed += xmlBytes.size
                    val (text, _) = extractXmlParagraphs(xmlBytes)
                    if (text.isNotBlank()) {
                        if (slideMatch != null) {
                            slides[slideMatch.groupValues[1].toInt()] = text
                        } else if (notesMatch != null) {
                            notes[notesMatch.groupValues[1].toInt()] = text
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val allNums = (slides.keys + notes.keys).sorted()
        val sb = StringBuilder()
        var hitLimit = false
        for ((index, num) in allNums.withIndex()) {
            val body = slides[num]
            val note = notes[num]
            sb.append("[Slide ").append(num).append("]\n")
            if (!body.isNullOrBlank()) {
                sb.append(body).append("\n")
            }
            if (!note.isNullOrBlank()) {
                sb.append("Notes: ").append(note).append("\n")
            }
            sb.append("\n")
            if (sb.length >= MAX_EXTRACTED_CHARS) {
                if (index < allNums.lastIndex) hitLimit = true
                break
            }
        }
        return RawExtractResult(sb.toString(), allNums.size, hitLimit)
    }

    private fun extractDocx(bytes: ByteArray): RawExtractResult {
        if (isOle2CompoundFile(bytes)) {
            throw IllegalArgumentException("该 Office 文档已加密（或为旧版二进制格式），请先解除密码保护或另存为未加密的 .pptx/.docx")
        }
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
        val (text, paraCount) = extractXmlParagraphs(xmlBytes)
        return RawExtractResult(text, paraCount, false)
    }

    private fun extractXmlParagraphs(xmlBytes: ByteArray): Pair<String, Int> {
        val doc = parseXmlSafely(xmlBytes)
        val paragraphStack = ArrayDeque<StringBuilder>()
        val paragraphs = mutableListOf<String>()
        val looseBuf = StringBuilder()

        fun currentTarget(): StringBuilder = paragraphStack.lastOrNull() ?: looseBuf

        fun walk(node: Node) {
            if (node.nodeType != Node.ELEMENT_NODE) return
            val el = node as Element
            val local = el.localName ?: el.tagName.substringAfter(':')
            when (local) {
                "p" -> {
                    paragraphStack.addLast(StringBuilder())
                    val children = el.childNodes
                    for (i in 0 until children.length) {
                        walk(children.item(i))
                    }
                    val finished = paragraphStack.removeLast().toString().trim()
                    if (finished.isNotEmpty()) {
                        paragraphs.add(finished)
                    }
                }
                "br", "cr" -> currentTarget().append('\n')
                "tab" -> currentTarget().append(' ')
                "t" -> currentTarget().append(el.textContent.orEmpty())
                else -> {
                    val children = el.childNodes
                    for (i in 0 until children.length) {
                        walk(children.item(i))
                    }
                }
            }
        }

        doc.documentElement?.let { walk(it) }
        if (paragraphs.isNotEmpty()) {
            return paragraphs.joinToString("\n") to paragraphs.size
        }
        val fallback = looseBuf.toString().trim()
        return fallback to if (fallback.isNotEmpty()) 1 else 0
    }

    private fun parseXmlSafely(xmlBytes: ByteArray): Document {
        val dbf = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { isXIncludeAware = false }
            runCatching { isExpandEntityReferences = false }
            runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        }
        val builder = dbf.newDocumentBuilder()
        builder.setEntityResolver { _, _ -> InputSource(StringReader("")) }
        return builder.parse(ByteArrayInputStream(xmlBytes))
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

    internal fun cleanAndTruncate(raw: String, hitLimit: Boolean = false): Pair<String, Boolean> {
        val normalized = raw
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace(Regex("[ \\t]{2,}"), " ")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
        return if (normalized.length > MAX_EXTRACTED_CHARS) {
            normalized.substring(0, MAX_EXTRACTED_CHARS).trim() to true
        } else {
            normalized to hitLimit
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}
