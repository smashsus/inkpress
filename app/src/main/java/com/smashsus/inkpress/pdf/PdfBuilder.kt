package com.smashsus.inkpress.pdf

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * Writes a minimal A4 PDF that embeds each page JPEG losslessly with DCTDecode.
 * No external PDF library is needed and the original image bytes are preserved.
 */
object PdfBuilder {
    private val A4_W = 595.28f
    private val A4_H = 841.89f
    private const val VERSION = "1.0.0"

    /** Returns the display size of a JPEG by reading its SOF marker. */
    fun jpegSize(data: ByteArray): Pair<Int, Int> {
        var i = 2
        while (i + 3 < data.size) {
            if ((data[i].toInt() and 0xFF) != 0xFF) {
                i++
                continue
            }
            val marker = data[i + 1].toInt() and 0xFF
            i += 2
            if (marker == 0xD8 || marker == 0xD9) continue
            if (marker == 0xDA) break
            if (i + 1 >= data.size) break
            val segLen = ((data[i].toInt() and 0xFF) shl 8) or (data[i + 1].toInt() and 0xFF)
            val isSof = marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC
            if (isSof) {
                if (i + 6 >= data.size) break
                val h = ((data[i + 3].toInt() and 0xFF) shl 8) or (data[i + 4].toInt() and 0xFF)
                val w = ((data[i + 5].toInt() and 0xFF) shl 8) or (data[i + 6].toInt() and 0xFF)
                return w to h
            }
            i += segLen
        }
        throw IllegalArgumentException("Unreadable JPEG page")
    }

    /**
     * Binds [pages] (JPEG files, in order) into [output]. The file is streamed so
     * large documents do not sit in memory twice.
     */
    fun build(pages: List<File>, title: String, output: File) {
        require(pages.isNotEmpty()) { "No pages to bind" }

        val dims = pages.map { page ->
            val head = page.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                val read = input.read(buf)
                if (read <= 0) throw IllegalArgumentException("Empty page image")
                if (read == buf.size) buf else buf.copyOf(read)
            }
            jpegSize(head)
        }

        val pageCount = pages.size
        val infoId = 3 + pageCount * 3
        var pos = 0L
        val out = BufferedOutputStream(FileOutputStream(output))
        val offsets = LongArray(infoId + 1)

        fun write(bytes: ByteArray) {
            out.write(bytes)
            pos += bytes.size
        }

        fun write(text: String) = write(text.toByteArray(Charsets.ISO_8859_1))

        fun beginObj(id: Int) {
            offsets[id] = pos
            write("$id 0 obj\n")
        }

        fun endObj() = write("\nendobj\n")

        try {
            write("%PDF-1.4\n")
            write(byteArrayOf(0x25, 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), 0x0A))

            beginObj(1)
            write("<< /Type /Catalog /Pages 2 0 R >>")
            endObj()

            val kids = (0 until pageCount).joinToString(" ") { "${5 + it * 3} 0 R" }
            beginObj(2)
            write("<< /Type /Pages /Kids [ $kids ] /Count $pageCount >>")
            endObj()

            for (i in 0 until pageCount) {
                val page = pages[i]
                val (width, height) = dims[i]
                val imgId = 3 + i * 3
                val contentId = imgId + 1
                val pageId = imgId + 2
                val length = page.length()

                beginObj(imgId)
                write(
                    "<< /Type /XObject /Subtype /Image /Width $width /Height $height " +
                        "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode " +
                        "/Length $length >>\nstream\n"
                )
                page.inputStream().use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read < 0) break
                        out.write(buf, 0, read)
                        pos += read
                    }
                }
                write("\nendstream")
                endObj()

                val scale = minOf(A4_W / width, A4_H / height)
                val drawW = width * scale
                val drawH = height * scale
                val x = (A4_W - drawW) / 2.0
                val y = (A4_H - drawH) / 2.0
                val content = String.format(
                    Locale.US,
                    "q %.2f 0 0 %.2f %.2f %.2f cm /Im0 Do Q",
                    drawW, drawH, x, y
                )

                beginObj(contentId)
                write("<< /Length ${content.length} >>\nstream\n$content\nendstream")
                endObj()

                beginObj(pageId)
                write(
                    String.format(
                        Locale.US,
                        "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 %.2f %.2f] " +
                            "/Resources << /XObject << /Im0 $imgId 0 R >> >> /Contents $contentId 0 R >>",
                        A4_W, A4_H
                    )
                )
                endObj()
            }

            beginObj(infoId)
            write("<< /Title (${escape(title)}) /Producer (Inkpress $VERSION) >>")
            endObj()

            val xrefPos = pos
            write("xref\n0 ${infoId + 1}\n")
            write("0000000000 65535 f \n")
            for (id in 1..infoId) {
                write(String.format(Locale.US, "%010d 00000 n \n", offsets[id]))
            }
            write("trailer\n<< /Size ${infoId + 1} /Root 1 0 R /Info $infoId 0 R >>\nstartxref\n$xrefPos\n%%EOF\n")
        } finally {
            out.flush()
            out.close()
        }
    }

    private fun escape(text: String): String = buildString {
        for (ch in text) {
            when (ch) {
                '\\' -> append("\\\\")
                '(' -> append("\\(")
                ')' -> append("\\)")
                else -> append(if (ch.code in 32..126) ch else '?')
            }
        }
    }
}
