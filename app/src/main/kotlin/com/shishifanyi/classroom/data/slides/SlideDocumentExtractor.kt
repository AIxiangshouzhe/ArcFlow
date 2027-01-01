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
import java.util.zip.DataFormatException
import java.util.zip.Inflater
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
        val slides = mutableMapOf<Int, String>()
        val notes = mutableMapOf<Int, String>()

        val entries = readZipEntries(bytes) { name ->
            slideXmlRegex.matches(name) || notesXmlRegex.matches(name)
        }
        for ((name, xmlBytes) in entries) {
            val slideMatch = slideXmlRegex.matchEntire(name)
            val notesMatch = notesXmlRegex.matchEntire(name)
            val (text, _) = extractXmlParagraphs(xmlBytes)
            if (text.isNotBlank()) {
                if (slideMatch != null) {
                    slides[slideMatch.groupValues[1].toInt()] = text
                } else if (notesMatch != null) {
                    notes[notesMatch.groupValues[1].toInt()] = text
                }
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
        val entries = readZipEntries(bytes) { name ->
            name.equals("word/document.xml", ignoreCase = true)
        }
        val xmlBytes = entries.firstOrNull()?.second
            ?: throw IllegalArgumentException("未找到 DOCX 正文（word/document.xml）")
        val (text, paraCount) = extractXmlParagraphs(xmlBytes)
        return RawExtractResult(text, paraCount, false)
    }

    private fun u16(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    private fun u32(bytes: ByteArray, offset: Int): Long =
        (bytes[offset].toLong() and 0xFFL) or
            ((bytes[offset + 1].toLong() and 0xFFL) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFFL) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFFL) shl 24)

    private fun u64(bytes: ByteArray, offset: Int): Long =
        u32(bytes, offset) or (u32(bytes, offset + 4) shl 32)

    /**
     * Central-Directory random-access ZIP reader that NEVER decompresses unmatched entries
     * (prevents ZipInputStream.closeEntry() from draining unrelated zip-bomb entries).
     */
    private fun readZipEntries(
        bytes: ByteArray,
        matcher: (String) -> Boolean
    ): List<Pair<String, ByteArray>> {
        if (isOle2CompoundFile(bytes)) {
            throw IllegalArgumentException("该 Office 文档已加密（或为旧版二进制格式），请先解除密码保护或另存为未加密的 .pptx/.docx")
        }
        if (bytes.size < 22) {
            throw IllegalArgumentException("文件不是有效的 Office ZIP 文档")
        }

        val minPos = maxOf(0, bytes.size - 65_557)
        var eocdPos = -1
        for (i in (bytes.size - 22) downTo minPos) {
            if (u32(bytes, i) == 0x06054b50L) {
                val commentLen = u16(bytes, i + 20)
                if (i + 22 + commentLen == bytes.size) {
                    eocdPos = i
                    break
                }
            }
        }
        if (eocdPos < 0) {
            throw IllegalArgumentException("未找到 ZIP 目录索引，文件可能已损坏")
        }

        var totalEntries = u16(bytes, eocdPos + 10).toLong()
        var cdOffset = u32(bytes, eocdPos + 16)

        // ZIP64 EOCD Locator (0x07064b50) -> ZIP64 EOCD (0x06064b50)
        if ((totalEntries == 0xFFFFL || cdOffset == 0xFFFFFFFFL) && eocdPos >= 20) {
            val locPos = eocdPos - 20
            if (u32(bytes, locPos) == 0x07064b50L) {
                val z64Off = u64(bytes, locPos + 8)
                if (bytes.size >= 56 && z64Off >= 0L && z64Off <= (bytes.size - 56).toLong()) {
                    val z64Pos = z64Off.toInt()
                    if (u32(bytes, z64Pos) == 0x06064b50L) {
                        val eCount = u64(bytes, z64Pos + 32)
                        val cOff = u64(bytes, z64Pos + 48)
                        if (eCount >= 0L && eCount <= MAX_ZIP_ENTRIES.toLong() &&
                            cOff >= 0L && cOff <= bytes.size.toLong()
                        ) {
                            totalEntries = eCount
                            cdOffset = cOff
                        }
                    }
                }
            }
        }

        if (totalEntries > MAX_ZIP_ENTRIES.toLong()) {
            throw IllegalArgumentException("课件压缩包条目过多，无法安全解析")
        }

        var pos = cdOffset.toInt()
        var totalUncompressed = 0L
        val results = mutableListOf<Pair<String, ByteArray>>()

        for (i in 0 until totalEntries.toInt()) {
            if (pos < 0 || bytes.size - pos < 46 || u32(bytes, pos) != 0x02014b50L) break
            val flags = u16(bytes, pos + 8)
            val method = u16(bytes, pos + 10)
            var compSize = u32(bytes, pos + 20)
            var uncompSize = u32(bytes, pos + 24)
            val nameLen = u16(bytes, pos + 28)
            val extraLen = u16(bytes, pos + 30)
            val commentLen = u16(bytes, pos + 32)
            var localOff = u32(bytes, pos + 42)

            val tailLen = nameLen + extraLen + commentLen
            if (bytes.size - pos < 46 + tailLen) break

            val nameStart = pos + 46
            val name = String(bytes, nameStart, nameLen, Charsets.UTF_8).replace('\\', '/')

            val extraStart = nameStart + nameLen
            val extraEnd = extraStart + extraLen
            if (uncompSize == 0xFFFFFFFFL || compSize == 0xFFFFFFFFL || localOff == 0xFFFFFFFFL) {
                var ex = extraStart
                while (extraEnd - ex >= 4) {
                    val headerId = u16(bytes, ex)
                    val dataSize = u16(bytes, ex + 2)
                    if (extraEnd - (ex + 4) < dataSize) break
                    val fieldEnd = ex + 4 + dataSize
                    if (headerId == 0x0001) {
                        var zpos = ex + 4
                        if (uncompSize == 0xFFFFFFFFL && fieldEnd - zpos >= 8) {
                            uncompSize = u64(bytes, zpos)
                            zpos += 8
                        }
                        if (compSize == 0xFFFFFFFFL && fieldEnd - zpos >= 8) {
                            compSize = u64(bytes, zpos)
                            zpos += 8
                        }
                        if (localOff == 0xFFFFFFFFL && fieldEnd - zpos >= 8) {
                            localOff = u64(bytes, zpos)
                        }
                        break
                    }
                    ex = fieldEnd
                }
            }

            pos += 46 + tailLen

            // Skip unrelated entries immediately without decompressing them
            if (!matcher(name)) continue
            if ((flags and 0x0001) != 0) {
                throw IllegalArgumentException("该 Office 文档已加密，请先解除密码保护后再导入")
            }
            if (bytes.size < 30 || localOff < 0L || localOff > (bytes.size - 30).toLong()) continue
            val localPos = localOff.toInt()
            if (u32(bytes, localPos) != 0x04034b50L) continue
            val lNameLen = u16(bytes, localPos + 26)
            val lExtraLen = u16(bytes, localPos + 28)
            val lHeaderLen = 30 + lNameLen + lExtraLen
            if (bytes.size - localPos < lHeaderLen) continue
            val dataStart = localPos + lHeaderLen
            if (compSize < 0L || compSize > (bytes.size - dataStart).toLong()) continue
            val compSizeInt = compSize.toInt()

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

            val payload = when (method) {
                0 -> {
                    if (compSize > entryLimit) throw IllegalArgumentException(entryMsg)
                    bytes.copyOfRange(dataStart, dataStart + compSizeInt)
                }
                8 -> inflateRawDeflate(bytes, dataStart, compSizeInt, entryLimit, entryMsg)
                else -> throw IllegalArgumentException("不支持的 ZIP 压缩方式 ($method)")
            }
            totalUncompressed += payload.size
            results.add(name to payload)
        }
        return results
    }

    private fun inflateRawDeflate(
        bytes: ByteArray,
        offset: Int,
        length: Int,
        maxOutputBytes: Long,
        errorMsg: String
    ): ByteArray {
        if (length == 0) return ByteArray(0)
        val inflater = Inflater(true)
        try {
            inflater.setInput(bytes, offset, length)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0L
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n > 0) {
                    total += n
                    if (total > maxOutputBytes) throw IllegalArgumentException(errorMsg)
                    out.write(buf, 0, n)
                } else if (inflater.needsInput() || inflater.needsDictionary()) {
                    throw IllegalArgumentException("解压 Office 文档内容失败")
                }
            }
            return out.toByteArray()
        } catch (e: DataFormatException) {
            throw IllegalArgumentException("解压 Office 文档内容失败", e)
        } finally {
            inflater.end()
        }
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
