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
import com.smashsus.inkpress.pdf.PdfBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

enum class PressStage { IDLE, RESOLVING, READY, PRESSING, DONE }

data class LogLine(val text: String, val kind: String = "")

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
    var logs by mutableStateOf(listOf<LogLine>())
        private set
    var progress by mutableStateOf(0f)
        private set
    var progressLabel by mutableStateOf("")
        private set
    var statusText by mutableStateOf("Pull a document to enable the press.")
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

    fun log(text: String, kind: String = "") {
        logs = (logs + LogLine(text, kind)).takeLast(60)
    }

    private fun fail(message: String) {
        log(message, "err")
        errorTick++
    }

    fun pull(webView: WebView) {
        if (busy) return
        val clean = url.trim()
        if (clean.isEmpty()) {
            fail("Paste a Scribd document link first.")
            return
        }
        val host = runCatching { Uri.parse(clean).host }.getOrNull().orEmpty().lowercase()
        if (host != "scribd.com" && !host.endsWith(".scribd.com")) {
            fail("That does not look like a Scribd link.")
            return
        }

        job?.cancel()
        job = scope.launch {
            stage = PressStage.RESOLVING
            doc = null
            savedUri = null
            savedLocation = ""
            progress = 0f
            progressLabel = ""
            statusText = "Reading the document page…"
            log("reading " + clean.removePrefix("https://").removePrefix("http://").removePrefix("www."))

            try {
                val resolved = ScribdResolver.resolve(webView, clean)
                doc = resolved
                stage = PressStage.READY
                resolvedTick++
                log("resolved \u201C${resolved.title}\u201D")
                log("${resolved.pages.size} pages found")
                statusText = "${resolved.pages.size} pages ready \u2014 A4, original quality."
            } catch (e: Exception) {
                stage = PressStage.IDLE
                statusText = "Pull a document to enable the press."
                fail(e.message ?: "Could not read that document")
            }
        }
    }

    fun press() {
        val current = doc ?: return
        if (busy) return

        job?.cancel()
        job = scope.launch {
            stage = PressStage.PRESSING
            savedUri = null
            progress = 0f
            progressLabel = "Pressing 0 / ${current.pages.size}"
            statusText = "Fetching pages and binding the PDF…"
            log("press started \u2014 fetching ${current.pages.size} pages")

            try {
                val total = current.pages.size
                val images = repo.fetchAll(current) { have ->
                    withContext(Dispatchers.Main) {
                        progress = (have.toFloat() / total) * 0.9f
                        progressLabel = "Pressing $have / $total"
                    }
                }
                progress = 0.94f
                progressLabel = "Binding pages…"

                val pdf = withContext(Dispatchers.IO) {
                    val out = File(context.cacheDir, "inkpress-press.pdf")
                    PdfBuilder.build(images, current.title, out)
                    out
                }
                val filename = sanitizeFilename(current.title) + ".pdf"
                val saved = repo.savePdf(pdf, filename)
                val mb = String.format(Locale.US, "%.1f", pdf.length() / (1024f * 1024f))

                savedUri = saved.uri
                savedLocation = saved.location
                progress = 1f
                progressLabel = "Saved"
                stage = PressStage.DONE
                statusText = "Saved \u2014 $total pages, $mb MB, A4."
                log("saved ${saved.name} ($mb MB) in ${saved.location}", "ok")
            } catch (e: Exception) {
                stage = PressStage.READY
                progress = 0f
                progressLabel = ""
                statusText = "Press failed. Try Save PDF again."
                fail(e.message ?: "Press failed")
            }
        }
    }

    fun resetAfterDone() {
        if (stage == PressStage.DONE) {
            stage = PressStage.READY
            progress = 0f
            progressLabel = ""
            statusText = doc?.let { "${it.pages.size} pages ready \u2014 A4, original quality." }
                ?: "Pull a document to enable the press."
        }
    }

    suspend fun loadPage(page: ScribdPage): File? {
        val current = doc ?: return null
        return runCatching { repo.loadPage(current, page) }.getOrNull()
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
            fail("No PDF viewer found.")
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
            fail("Could not share the PDF.")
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
