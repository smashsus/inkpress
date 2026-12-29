package com.smashsus.inkpress.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64

class PdfBuilderTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val tinyJpeg = Base64.getDecoder().decode(
        "/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAYEBQYFBAYGBQYHBwYIChAKCgkJChQODwwQFxQYGBcUFhYaHSUfGhsjHBYWICwgIyYnKSopGR8tMC0oMCUoKSj/2wBDAQcHBwoIChMKChMoGhYaKCgoKCgoKCgoKCgoKCgoKCgoKCgoKCgoKCgoKCgoKCgoKCgoKCgoKCgoKCgoKCgoKCj/wAARCAABAAEDASIAAhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcICQoL/8QAtRAAAgEDAwIEAwUFBAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0NTY3ODk6Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDxMXGx8jJytLT1NXW19jZ2uHi4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEAAwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREAAgECBAQDBAcFBAQAAQJ3AAECAxEEBSExBhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5OkNERUZHSElKU1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3uLm6wsPExcbHyMnK0tPU1dbX2Nna4uPk5ebn6Onq8vP09fb3+Pn6/9oADAMBAAIRAxEAPwD6pooooA//2Q=="
    )

    @Test
    fun parsesJpegDimensions() {
        val (w, h) = PdfBuilder.jpegSize(tinyJpeg)
        assertEquals(1, w)
        assertEquals(1, h)
    }

    @Test
    fun buildsAValidMinimalPdf() {
        val page = File(tmp.root, "001.jpg")
        page.writeBytes(tinyJpeg)
        val out = File(tmp.root, "out.pdf")
        PdfBuilder.build(listOf(page), "Test (Doc)", out)

        val text = String(out.readBytes(), Charsets.ISO_8859_1)
        assertTrue(text.startsWith("%PDF-1.4"))
        assertTrue(text.contains("/Filter /DCTDecode"))
        assertTrue(text.contains("/Count 1"))
        assertTrue(text.contains("/Title (Test \\(Doc\\))"))
        assertTrue(text.trimEnd().endsWith("%%EOF"))
        assertTrue(text.contains("trailer"))
    }

    @Test
    fun detectsClosestStandardSize() {
        assertEquals(PaperSize.LETTER, PdfBuilder.detectSize(904, 1206))
        assertEquals(PaperSize.A4, PdfBuilder.detectSize(1240, 1754))
        assertEquals(PaperSize.LEGAL, PdfBuilder.detectSize(1700, 2800))
        // Landscape uses the same ratio, so it maps to the same portrait size.
        assertEquals(PaperSize.A4, PdfBuilder.detectSize(1754, 1240))
    }

    @Test
    fun honoursManualLetterFormat() {
        val page = File(tmp.root, "001.jpg")
        page.writeBytes(tinyJpeg)
        val out = File(tmp.root, "letter.pdf")
        val used = PdfBuilder.build(listOf(page), "Letter doc", out, PaperFormat.LETTER)
        assertEquals(PaperSize.LETTER, used)
        val text = String(out.readBytes(), Charsets.ISO_8859_1)
        assertTrue(text.contains("/MediaBox [0 0 612.00 792.00]"))
    }

    @Test
    fun autoFormatReturnsDetectedSize() {
        val page = File(tmp.root, "001.jpg")
        page.writeBytes(tinyJpeg)
        val out = File(tmp.root, "auto.pdf")
        val used = PdfBuilder.build(listOf(page), "Auto doc", out, PaperFormat.AUTO)
        // A 1x1 scan has ratio 1.0, closest to Letter (1.294).
        assertEquals(PaperSize.LETTER, used)
        assertTrue(String(out.readBytes(), Charsets.ISO_8859_1).contains("/MediaBox [0 0 612.00 792.00]"))
    }
}
