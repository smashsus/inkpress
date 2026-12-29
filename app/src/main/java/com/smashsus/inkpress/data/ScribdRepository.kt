package com.smashsus.inkpress.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.CookieManager
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

data class SavedFile(
    val uri: Uri,
    val name: String,
    val location: String
)

class ScribdRepository(private val context: Context) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    // Bounds the number of simultaneous requests from both thumbnails and the press.
    private val gate = Semaphore(MAX_PARALLEL)

    private fun pageDir(doc: ScribdDoc): File =
        File(File(context.cacheDir, "pages"), doc.doc).apply { mkdirs() }

    private fun pageFile(doc: ScribdDoc, page: ScribdPage): File =
        File(pageDir(doc), "%03d.jpg".format(page.n))

    /**
     * Scribd exposes each page image on two hosts:
     *  - html.scribd.com serves the original scan straight from origin storage
     *  - html.scribdassets.com runs it through Fastly's image optimizer, which
     *    frequently answers 403 to non-browser clients
     * We try the original host first, then fall back, with a short retry on 403/429/5xx.
     */
    private fun downloadPage(doc: ScribdDoc, page: ScribdPage): ByteArray {
        val cookies = cookieHeader()
        var lastError = "no response"
        for (host in HOSTS) {
            val url = "https://$host/${doc.doc}/images/${page.n}-${page.hash}.jpg"
            for (attempt in 0 until MAX_ATTEMPTS) {
                try {
                    val builder = Request.Builder()
                        .url(url)
                        .header("User-Agent", ScribdResolver.DESKTOP_UA)
                        .header("Accept", "image/jpeg,*/*;q=0.8")
                        .header("Accept-Language", "en-US,en;q=0.9")
                        .header("Referer", "https://www.scribd.com/")
                    if (cookies.isNotEmpty()) builder.header("Cookie", cookies)

                    client.newCall(builder.build()).execute().use { response ->
                        if (response.isSuccessful) {
                            val body = response.body?.bytes()
                                ?: throw IOException("empty response")
                            if (body.size < 2 || body[0] != 0xFF.toByte() || body[1] != 0xD8.toByte()) {
                                throw IOException("not a JPEG")
                            }
                            return body
                        }
                        lastError = "HTTP ${response.code}"
                        val retryable = response.code == 403 || response.code == 429 || response.code >= 500
                        if (!retryable) break
                    }
                } catch (e: IOException) {
                    lastError = e.message ?: "network error"
                }
                if (attempt < MAX_ATTEMPTS - 1) {
                    try {
                        Thread.sleep(350L * (attempt + 1))
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw IOException("Cancelled")
                    }
                }
            }
        }
        throw IllegalStateException("Scribd refused page ${page.n} ($lastError)")
    }

    private fun cookieHeader(): String {
        val manager = CookieManager.getInstance()
        val parts = listOfNotNull(
            runCatching { manager.getCookie("https://www.scribd.com") }.getOrNull(),
            runCatching { manager.getCookie("https://html.scribd.com") }.getOrNull()
        ).filter { it.isNotBlank() }
        return parts.joinToString("; ")
    }

    suspend fun loadPage(doc: ScribdDoc, page: ScribdPage): File = gate.withPermit {
        withContext(Dispatchers.IO) {
            val file = pageFile(doc, page)
            if (file.exists() && file.length() > 512L) return@withContext file

            val body = downloadPage(doc, page)
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeBytes(body)
            if (!tmp.renameTo(file)) {
                file.writeBytes(body)
                tmp.delete()
            }
            file
        }
    }

    suspend fun fetchAll(doc: ScribdDoc, onProgress: suspend (Int) -> Unit): List<File> =
        coroutineScope {
            val done = AtomicInteger(0)
            val results = doc.pages.map { page ->
                async(Dispatchers.IO) {
                    val file = loadPage(doc, page)
                    val count = done.incrementAndGet()
                    onProgress(count)
                    page.n to file
                }
            }.awaitAll()
            results.sortedBy { it.first }.map { it.second }
        }

    suspend fun savePdf(pdf: File, filename: String): SavedFile = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, filename)
                put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                put(MediaStore.Downloads.RELATIVE_PATH, "Download/Inkpress")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create a file in Downloads")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    pdf.inputStream().use { input -> input.copyTo(out) }
                } ?: throw IllegalStateException("Could not open the Downloads file")
                val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            SavedFile(uri, filename, "Download/Inkpress/$filename")
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "Inkpress"
            )
            if (!dir.exists() && !dir.mkdirs()) {
                throw IllegalStateException("Could not create ${dir.absolutePath}")
            }
            val dest = File(dir, filename)
            pdf.inputStream().use { input ->
                dest.outputStream().use { out -> input.copyTo(out) }
            }
            val uri = FileProvider.getUriForFile(context, context.packageName + ".files", dest)
            SavedFile(uri, filename, dest.absolutePath)
        }
    }

    private companion object {
        const val MAX_PARALLEL = 4
        const val MAX_ATTEMPTS = 2
        val HOSTS = listOf("html.scribd.com", "html.scribdassets.com")
    }
}
