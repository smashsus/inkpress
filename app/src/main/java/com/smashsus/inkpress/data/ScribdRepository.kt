package com.smashsus.inkpress.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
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
        .build()

    private fun pageDir(doc: ScribdDoc): File =
        File(File(context.cacheDir, "pages"), doc.doc).apply { mkdirs() }

    private fun pageFile(doc: ScribdDoc, page: ScribdPage): File =
        File(pageDir(doc), "%03d.jpg".format(page.n))

    suspend fun loadPage(doc: ScribdDoc, page: ScribdPage): File = withContext(Dispatchers.IO) {
        val file = pageFile(doc, page)
        if (file.exists() && file.length() > 512L) return@withContext file

        val url = "https://html.scribdassets.com/${doc.doc}/images/${page.n}-${page.hash}.jpg"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", ScribdResolver.DESKTOP_UA)
            .header("Accept", "image/jpeg,*/*;q=0.8")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("Page ${page.n} returned HTTP ${response.code}")
            }
            val body = response.body?.bytes()
                ?: throw IllegalStateException("Page ${page.n} came back empty")
            if (body.size < 2 || body[0] != 0xFF.toByte() || body[1] != 0xD8.toByte()) {
                throw IllegalStateException("Page ${page.n} is not a JPEG")
            }
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeBytes(body)
            if (!tmp.renameTo(file)) {
                file.writeBytes(body)
                tmp.delete()
            }
        }
        file
    }

    suspend fun fetchAll(doc: ScribdDoc, onProgress: suspend (Int) -> Unit): List<File> =
        coroutineScope {
            val done = AtomicInteger(0)
            val gate = Semaphore(6)
            val results = doc.pages.map { page ->
                async(Dispatchers.IO) {
                    gate.withPermit { loadPage(doc, page) }
                    val count = done.incrementAndGet()
                    onProgress(count)
                    page.n to pageFile(doc, page)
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
}
