package com.shishifanyi.classroom

import com.shishifanyi.classroom.data.slides.SlideDocumentExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SlideDocumentExtractorTest {

    private fun buildZip(entries: List<Pair<String, String>>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            for ((name, content) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    @Test
    fun extractsPptxInNumericSlideOrderWithSpeakerNotes() {
        val slide2 = """<p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><p:cSld><p:spTree><p:sp><p:txBody><a:p><a:r><a:t>Second slide SiC MOSFET</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld></p:sld>"""
        val slide1 = """<p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><p:cSld><p:spTree><p:sp><p:txBody><a:p><a:r><a:t>First slide PMSM FOC</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld></p:sld>"""
        val note1 = """<p:notes xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><p:cSld><p:spTree><p:sp><p:txBody><a:p><a:r><a:t>Remember SVPWM modulation</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld></p:notes>"""
        val zipBytes = buildZip(
            listOf(
                "ppt/slides/slide2.xml" to slide2,
                "ppt/slides/slide1.xml" to slide1,
                "ppt/notesSlides/notesSlide1.xml" to note1
            )
        )
        val doc = SlideDocumentExtractor.extractFromBytes("lecture.pptx", null, zipBytes)
        assertEquals(2, doc.unitCount)
        assertEquals("页", doc.unitLabel)
        val idx1 = doc.text.indexOf("First slide PMSM FOC")
        val idx2 = doc.text.indexOf("Second slide SiC MOSFET")
        assertTrue("Expected slide 1 before slide 2: ${doc.text}", idx1 in 0 until idx2)
        assertTrue("Expected speaker note included: ${doc.text}", doc.text.contains("Remember SVPWM modulation"))
    }

    @Test
    fun extractsDocxParagraphsCleanly() {
        val docXml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p><w:r><w:t>Chapter 3: </w:t></w:r><w:r><w:t>Control Systems</w:t></w:r></w:p>
                <w:p><w:r><w:t>Bode plot and phase margin</w:t></w:r></w:p>
              </w:body>
            </w:document>
        """.trimIndent()
        val zipBytes = buildZip(listOf("word/document.xml" to docXml))
        val doc = SlideDocumentExtractor.extractFromBytes("syllabus.docx", null, zipBytes)
        assertEquals(2, doc.unitCount)
        assertEquals("段", doc.unitLabel)
        assertTrue(doc.text.contains("Chapter 3: Control Systems"))
        assertTrue(doc.text.contains("Bode plot and phase margin"))
    }

    @Test
    fun extractsTxtWithBomAndTruncatesLargeText() {
        val raw = "\uFEFF" + "Key term line\n".repeat(4000)
        val doc = SlideDocumentExtractor.extractFromBytes("notes.txt", "text/plain", raw.toByteArray(Charsets.UTF_8))
        assertTrue("Expected truncated flag", doc.truncated)
        assertTrue(doc.text.length <= SlideDocumentExtractor.MAX_EXTRACTED_CHARS)
        assertTrue(!doc.text.startsWith("\uFEFF"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsLegacyBinaryPptFormat() {
        SlideDocumentExtractor.extractFromBytes("old.ppt", null, byteArrayOf(1, 2, 3))
    }

    @Test
    fun preservesLineBreaksAndImageOnlySlideNotesInPptx() {
        val slide1 = """<p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><p:cSld><p:spTree><p:sp><p:txBody><a:p><a:r><a:t>SiC</a:t></a:r><a:br/><a:r><a:t>MOSFET</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld></p:sld>"""
        val note3 = """<p:notes xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><p:cSld><p:spTree><p:sp><p:txBody><a:p><a:r><a:t>Diagram only slide note: IGBT clamping</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld></p:notes>"""
        val zipBytes = buildZip(
            listOf(
                "ppt/slides/slide1.xml" to slide1,
                "ppt/notesSlides/notesSlide3.xml" to note3
            )
        )
        val doc = SlideDocumentExtractor.extractFromBytes("breaks.pptx", null, zipBytes)
        assertEquals(2, doc.unitCount)
        assertTrue("Expected SiC and MOSFET separated, got: ${doc.text}", !doc.text.contains("SiCMOSFET"))
        assertTrue("Expected SiC\nMOSFET, got: ${doc.text}", doc.text.contains("SiC\nMOSFET"))
        assertTrue("Expected image-only slide note preserved, got: ${doc.text}", doc.text.contains("IGBT clamping"))
    }

    @Test
    fun handlesDocxTabBreakAndNestedTextBoxParagraphWithoutDuplication() {
        val docXml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p>
                  <w:r><w:t>PMSM</w:t></w:r>
                  <w:r><w:tab/></w:r>
                  <w:r><w:t>Permanent</w:t></w:r>
                  <w:r><w:br/></w:r>
                  <w:r><w:t>Magnet</w:t></w:r>
                  <w:txbxContent><w:p><w:r><w:t>Textbox Note</w:t></w:r></w:p></w:txbxContent>
                </w:p>
              </w:body>
            </w:document>
        """.trimIndent()
        val zipBytes = buildZip(listOf("word/document.xml" to docXml))
        val doc = SlideDocumentExtractor.extractFromBytes("nested.docx", null, zipBytes)
        assertEquals(2, doc.unitCount)
        assertTrue("Expected tab converted to space: ${doc.text}", doc.text.contains("PMSM Permanent"))
        assertTrue("Expected br converted to newline: ${doc.text}", doc.text.contains("Permanent\nMagnet"))
        val count = Regex("Textbox Note").findAll(doc.text).count()
        assertEquals("Expected nested textbox paragraph emitted once, got: ${doc.text}", 1, count)
    }

    @Test
    fun detectsEncryptedOle2OfficeDocuments() {
        val ole2 = byteArrayOf(
            0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(),
            0xA1.toByte(), 0xB1.toByte(), 0x1A.toByte(), 0xE1.toByte(),
            0, 0, 0, 0
        )
        for (name in listOf("secret.pptx", "secret.docx")) {
            val err = runCatching { SlideDocumentExtractor.extractFromBytes(name, null, ole2) }.exceptionOrNull()
            assertTrue("Expected IllegalArgumentException for $name", err is IllegalArgumentException)
            assertTrue("Expected Chinese encrypted message for $name, got: ${err?.message}", err?.message?.contains("已加密") == true)
        }
    }

    @Test
    fun cleanAndTruncatePreservesEarlyBreakHitLimitFlag() {
        val (text, truncated) = SlideDocumentExtractor.cleanAndTruncate("Short    text\n\n\nend", hitLimit = true)
        assertTrue(truncated)
        assertEquals("Short text\n\nend", text)
    }

    @Test
    fun rejectsPptxExceedingCumulativeUncompressedLimit() {
        val bigSpaces = " ".repeat(3_800_000)
        val entries = (1..6).map { i ->
            "ppt/slides/slide$i.xml" to """<p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><p:cSld><a:p><a:r><a:t>S$i$bigSpaces</a:t></a:r></a:p></p:cSld></p:sld>"""
        }
        val zipBytes = buildZip(entries)
        val err = runCatching { SlideDocumentExtractor.extractFromBytes("bomb.pptx", null, zipBytes) }.exceptionOrNull()
        assertTrue("Expected cumulative size limit error, got: $err", err is IllegalArgumentException)
        assertTrue("Expected 20 MB limit message, got: ${err?.message}", err?.message?.contains("20 MB") == true)
    }

    @Test
    fun skipsHugeUnrelatedZipEntriesWithoutDecompressing() {
        val baos = ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("ppt/media/huge_media.bin"))
            val chunk = ByteArray(64 * 1024)
            repeat(480) { zos.write(chunk) } // 30 MB of zeros, compresses to ~30 KB
            zos.closeEntry()

            val slide1 = """<p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><p:cSld><a:p><a:r><a:t>Valid Slide After Media</a:t></a:r></a:p></p:cSld></p:sld>"""
            zos.putNextEntry(ZipEntry("ppt/slides/slide1.xml"))
            zos.write(slide1.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
        val doc = SlideDocumentExtractor.extractFromBytes("with-media.pptx", null, baos.toByteArray())
        assertEquals(1, doc.unitCount)
        assertTrue(doc.text.contains("Valid Slide After Media"))
    }
}
