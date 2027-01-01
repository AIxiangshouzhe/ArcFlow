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
}
