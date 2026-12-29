package com.smashsus.inkpress.data

import android.annotation.SuppressLint
import android.graphics.Color
import android.view.MotionEvent
import android.webkit.WebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class ScribdPage(val n: Int, val hash: String)

data class ScribdDoc(
    val doc: String,
    val title: String,
    val pages: List<ScribdPage>
)

/**
 * Reads a public Scribd document page inside a real WebView (so the site's JS
 * runs normally) and pulls the per-page asset list out of the rendered DOM.
 */
object ScribdResolver {
    const val DESKTOP_UA =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private const val EXTRACT_JS = """
(function () {
  try {
    var html = document.documentElement.outerHTML;
    var re = /contentUrl:\s*"https:\/\/html\.scribdassets\.com\/([a-z0-9]+)\/pages\/(\d+)-([0-9a-f]+)\.jsonp"/g;
    var m, seen = {}, pages = [], doc = "";
    while ((m = re.exec(html))) {
      var n = parseInt(m[2], 10);
      if (!seen[n]) {
        seen[n] = true;
        pages.push({ n: n, hash: m[3] });
        doc = m[1];
      }
    }
    pages.sort(function (a, b) { return a.n - b.n; });
    var t = "";
    var meta = document.querySelector('meta[property="og:title"]');
    if (meta) t = meta.getAttribute("content") || "";
    if (!t) t = document.title || "";
    t = t.replace(/\s*\|\s*(PDF|Scribd).*$/i, "").trim();
    return JSON.stringify({ doc: doc, title: t, pages: pages });
  } catch (e) {
    return "";
  }
})()
"""

    @SuppressLint("SetJavaScriptEnabled")
    fun configure(webView: WebView) {
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.userAgentString = DESKTOP_UA
        webView.settings.loadWithOverviewMode = true
        webView.settings.useWideViewPort = true
        webView.settings.allowFileAccess = false
        webView.settings.allowContentAccess = false
        webView.setBackgroundColor(Color.WHITE)
        // Keep the off-screen resolver WebView from ever reacting to touches.
        webView.isFocusable = false
        webView.isFocusableInTouchMode = false
        webView.isHapticFeedbackEnabled = false
        webView.setOnTouchListener { _, event ->
            event.action == MotionEvent.ACTION_DOWN || event.action == MotionEvent.ACTION_UP
        }
    }

    suspend fun resolve(webView: WebView, url: String, timeoutMs: Long = 90_000L): ScribdDoc =
        withContext(Dispatchers.Main) {
            webView.stopLoading()
            webView.loadUrl(url)

            val deadline = System.currentTimeMillis() + timeoutMs
            var sawChallenge = false
            while (System.currentTimeMillis() < deadline) {
                delay(700)
                val raw = evaluate(webView, EXTRACT_JS)
                val doc = parse(raw)
                if (doc != null && doc.pages.isNotEmpty()) {
                    webView.stopLoading()
                    return@withContext doc
                }
                if (doc == null && raw != null && raw.contains("Client Challenge", ignoreCase = true)) {
                    sawChallenge = true
                }
            }

            webView.stopLoading()
            throw IllegalStateException(
                if (sawChallenge) {
                    "Scribd kept showing its browser check. Check your connection and pull again."
                } else {
                    "Could not find pages on that Scribd page. It may be private, removed, or still loading."
                }
            )
        }

    private suspend fun evaluate(webView: WebView, js: String): String? =
        suspendCancellableCoroutine { cont ->
            try {
                webView.evaluateJavascript(js) { value ->
                    if (cont.isActive) cont.resume(value)
                }
            } catch (e: Exception) {
                if (cont.isActive) cont.resumeWithException(e)
            }
        }

    private fun parse(raw: String?): ScribdDoc? {
        if (raw.isNullOrBlank() || raw == "null") return null
        return try {
            val decoded = JSONTokener(raw).nextValue() as? String ?: return null
            if (decoded.isBlank()) return null
            val obj = JSONObject(decoded)
            val docId = obj.optString("doc")
            if (docId.isEmpty()) return null
            val arr = obj.optJSONArray("pages") ?: return null
            val pages = ArrayList<ScribdPage>(arr.length())
            for (i in 0 until arr.length()) {
                val page = arr.getJSONObject(i)
                pages.add(ScribdPage(page.getInt("n"), page.getString("hash")))
            }
            val title = obj.optString("title").ifBlank { "Scribd document" }
            ScribdDoc(docId, title, pages.sortedBy { it.n })
        } catch (e: Exception) {
            null
        }
    }
}
