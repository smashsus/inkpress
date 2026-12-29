package com.smashsus.inkpress

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.smashsus.inkpress.data.ScribdDoc
import com.smashsus.inkpress.data.ScribdPage
import com.smashsus.inkpress.data.ScribdRepository
import com.smashsus.inkpress.data.ScribdResolver
import com.smashsus.inkpress.pdf.PaperFormat
import com.smashsus.inkpress.pdf.PaperSize
import com.smashsus.inkpress.pdf.PdfBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

enum class PressStage { IDLE, RESOLVING, READY, PRESSING, DONE }

class InkpressController(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val repo = ScribdRepository(context)
    private var job: Job? = null

    var stage by mutableStateOf(PressStage.IDLE)
        private set
    var url by mutableStateOf("")
    var doc by mutableStateOf<ScribdDoc?>(null)
        private set

    /** Selected page format. Defaults to Auto (detected from the first scan). */
    var format by mutableStateOf(PaperFormat.AUTO)
        private set
    /** Standard size Auto picked for the current document, once the first scan is read. */
    var detectedFormat by mutableStateOf<PaperSize?>(null)
        private set

    /** Main status line shown on the press console. Swapped with animation. */
    var statusTitle by mutableStateOf("Waiting for a link")
        private set
    /** Right-aligned counter, e.g. "12 / 81" or "81 PP". Swapped with animation. */
    var counter by mutableStateOf("")
        private set
    /** Secondary context line under the progress bar. */
    var detail by mutableStateOf("Paste a public Scribd document link to begin.")
        private set
    var isError by mutableStateOf(false)
        private set

    var progress by mutableStateOf(0f)
        private set
    var savedUri by mutableStateOf<Uri?>(null)
        private set
    var savedLocation by mutableStateOf("")
        private set
    var errorTick by mutableStateOf(0)
        private set
    var resolvedTick by mutableStateOf(0)
        private set

    val busy: Boolean
        get() = stage == PressStage.RESOLVING || stage == PressStage.PRESSING

    /** Short label shown on the Save PDF button: "AUTO · A4", "LETTER", "AUTO", … */
    val formatMeta: String
        get() = when {
            format != PaperFormat.AUTO -> format.size?.short ?: format.label.uppercase()
            detectedFormat != null -> "AUTO · ${detectedFormat!!.short}"
            else -> "AUTO"
        }

    fun selectFormat(next: PaperFormat) {
        if (busy || next == format) return
        format = next
        val current = doc
        if (stage == PressStage.DONE || stage == PressStage.READY) {
            if (current != null) {
                stage = PressStage.READY
                progress = 0f
                counter = "${current.pages.size} PP"
                statusTitle = "${current.pages.size} pages ready"
                detail = current.title
                isError = false
                savedUri = null
                savedLocation = ""
            }
        }
    }

    private fun fail(title: String, hint: String = "") {
        isError = true
        statusTitle = title
        detail = hint
        errorTick++
    }

    fun report(title: String, hint: String = "") = fail(title, hint)

    fun pull(webView: WebView) {
        if (busy) return
        val clean = url.trim()
        if (clean.isEmpty()) {
            fail("No link yet", "Paste a Scribd document link first.")
            return
        }
        val host = runCatching { Uri.parse(clean).host }.getOrNull().orEmpty().lowercase()
        if (host != "scribd.com" && !host.endsWith(".scribd.com")) {
            fail("Not a Scribd link", "Link must point to scribd.com/document/…")
            return
        }

        job?.cancel()
        job = scope.launch {
            stage = PressStage.RESOLVING
            isError = false
            doc = null
            detectedFormat = null
            savedUri = null
            savedLocation = ""
            progress = 0f
            counter = ""
            statusTitle = "Reading the document"
            detail = clean.removePrefix("https://").removePrefix("http://").removePrefix("www.")
                .take(64)

            try {
                val resolved = ScribdResolver.resolve(webView, clean)
                doc = resolved
                stage = PressStage.READY
                resolvedTick++
                progress = 0f
                counter = "%d PP".format(resolved.pages.size)
                statusTitle = "${resolved.pages.size} pages ready"
                detail = resolved.title
            } catch (e: Exception) {
                stage = PressStage.IDLE
                progress = 0f
                counter = ""
                fail("Could not read that page", e.message ?: "Try pulling again.")
            }
        }
    }

    fun press() {
        val current = doc ?: return
        if (busy) return

        job?.cancel()
        job = scope.launch {
            val total = current.pages.size
            stage = PressStage.PRESSING
            isError = false
            savedUri = null
            savedLocation = ""
            progress = 0f
            counter = "0 / $total"
            statusTitle = "Pressing pages"
            detail = "Fetching the original page scans…"
            savedUri = null

            try {
                val images = repo.fetchAll(current) { have ->
                    withContext(Dispatchers.Main) {
                        progress = (have.toFloat() / total) * 0.9f
                        counter = "$have / $total"
                        if (have >= total) {
                            statusTitle = "Binding the PDF"
                            detail = "Assembling $total pages into one PDF…"
                        }
                    }
                }
                progress = 0.95f
                statusTitle = "Binding the PDF"
                detail = "Assembling $total pages into one PDF…"

                val built = withContext(Dispatchers.IO) {
                    val out = File(context.cacheDir, "inkpress-press.pdf")
                    val used = PdfBuilder.build(images, current.title, out, format)
                    out to used
                }
                val pdf = built.first
                val usedSize = built.second
                val filename = sanitizeFilename(current.title) + ".pdf"
                val saved = repo.savePdf(pdf, filename)
                val mb = String.format(Locale.US, "%.1f", pdf.length() / (1024f * 1024f))

                savedUri = saved.uri
                savedLocation = saved.location
                progress = 1f
                counter = "$total / $total"
                statusTitle = "Pressed to PDF"
                detail = "${saved.name}  ·  $mb MB  ·  ${usedSize.label}"
                stage = PressStage.DONE
            } catch (e: Exception) {
                stage = PressStage.READY
                progress = 0f
                counter = "$total PP"
                statusTitle = "Press failed"
                detail = e.message ?: "Could not bind the PDF. Try Save PDF again."
                isError = true
                errorTick++
            }
        }
    }

    suspend fun loadPage(page: ScribdPage): File? {
        val current = doc ?: return null
        val file = runCatching { repo.loadPage(current, page) }.getOrNull() ?: return null
        if (detectedFormat == null && page.n == current.pages.firstOrNull()?.n) {
            val dims = withContext(Dispatchers.IO) { runCatching { PdfBuilder.readSize(file) }.getOrNull() }
            if (dims != null) detectedFormat = PdfBuilder.detectSize(dims.first, dims.second)
        }
        return file
    }

    fun openPdf() {
        val uri = savedUri ?: return
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/pdf")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            fail("No PDF viewer found", "Install a PDF reader to open the saved file.")
        }
    }

    fun sharePdf() {
        val uri = savedUri ?: return
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            context.startActivity(
                Intent.createChooser(intent, "Share PDF").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            fail("Could not share the PDF", "Try Open PDF instead.")
        }
    }

    fun sanitizeFilename(raw: String): String {
        val clean = raw.replace(Regex("[\\\\/:*?\"<>|]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(90)
        return clean.ifEmpty { "scribd-document" }
    }
}
