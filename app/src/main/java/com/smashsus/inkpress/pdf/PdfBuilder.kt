package com.smashsus.inkpress.pdf

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln

/** Standard sheet sizes in PDF points (1/72 inch), portrait orientation. */
enum class PaperSize(val label: String, val short: String, val width: Float, val height: Float) {
    A4("A4", "A4", 595.28f, 841.89f),
    LETTER("Letter", "LETTER", 612f, 792f),
    LEGAL("Legal", "LEGAL", 612f, 1008f),
    A5("A5", "A5", 419.53f, 595.28f)
}

/** User-selectable page format. [AUTO] picks the closest standard size from the first scan. */
enum class PaperFormat(val label: String, val size: PaperSize?) {
    AUTO("Auto", null),
    A4("A4", PaperSize.A4),
    LETTER("Letter", PaperSize.LETTER),
    LEGAL("Legal", PaperSize.LEGAL),
    A5("A5", PaperSize.A5)
}

/**
 * Writes a minimal PDF that embeds each page JPEG losslessly with DCTDecode.
 * No external PDF library is needed and the original image bytes are preserved.
 */
object PdfBuilder {
    private const val VERSION = "1.1.0"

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

    /** Reads just enough of [file] to get its pixel dimensions. */
    fun readSize(file: File): Pair<Int, Int> = file.inputStream().use { input ->
        val buf = ByteArray(64 * 1024)
        var total = 0
        while (total < buf.size) {
            val read = input.read(buf, total, buf.size - total)
            if (read < 0) break
            total += read
        }
        if (total <= 0) throw IllegalArgumentException("Empty page image")
        jpegSize(if (total == buf.size) buf else buf.copyOf(total))
    }

    /**
     * Picks the standard size whose portrait aspect ratio is closest to [width] x [height].
     * Orientation is handled per page when building, so a landscape scan still lands on the
     * right ratio. A5 shares A4's ratio, so it is manual-only.
     */
    fun detectSize(width: Int, height: Int): PaperSize {
        val long = maxOf(width, height).toFloat().coerceAtLeast(1f)
        val short = minOf(width, height).toFloat().coerceAtLeast(1f)
        val ratio = (long / short).toDouble()
        val candidates = listOf(PaperSize.A4, PaperSize.LETTER, PaperSize.LEGAL)
        return candidates.minByOrNull { abs(ln((it.height / it.width).toDouble() / ratio)) } ?: PaperSize.A4
    }

    /**
     * Binds [pages] (JPEG files, in order) into [output]. The file is streamed so
     * large documents do not sit in memory twice. Returns the sheet size actually used.
     */
    fun build(
        pages: List<File>,
        title: String,
        output: File,
        format: PaperFormat = PaperFormat.AUTO
    ): PaperSize {
        require(pages.isNotEmpty()) { "No pages to bind" }

        val dims = pages.map { page -> readSize(page) }
        val base = format.size ?: detectSize(dims[0].first, dims[0].second)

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

                // Landscape scans get a landscape sheet of the same format.
                val landscape = width > height
                val paperW = if (landscape) base.height else base.width
                val paperH = if (landscape) base.width else base.height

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

                val scale = minOf(paperW / width, paperH / height)
                val drawW = width * scale
                val drawH = height * scale
                val x = (paperW - drawW) / 2.0
                val y = (paperH - drawH) / 2.0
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
                        paperW, paperH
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
        return base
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
