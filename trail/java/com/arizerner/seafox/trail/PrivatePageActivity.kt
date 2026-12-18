package com.arizerner.seafox.trail

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.appcompat.app.AppCompatActivity
import android.text.Html

/**
 * A private page (seafox://p/ID; Ari, #browser 2026-12-18: "private links should look more like seafox:// than
 * seafox.arizerner.com/"), shown from the copy on this phone ([PrivatePages]) in a plain view with scripts and the network
 * off: the page can't load or send anything. Any app can open the link, but the id is 128 random bits and the page is
 * Keel's own writing, signed by the box. Links in it open in Seafox.
 */
class PrivatePageActivity : AppCompatActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var web: WebView
    private var tries = 30

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this).apply {
            settings.javaScriptEnabled = false
            settings.blockNetworkLoads = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val u = request.url
                    if (u.scheme == "http" || u.scheme == "https") {
                        startActivity(Intent(Intent.ACTION_VIEW, u).setPackage(packageName))
                    }
                    return true
                }
            }
        }
        setContentView(web)
        show(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        tries = 30
        show(intent)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun show(intent: Intent) {
        handler.removeCallbacksAndMessages(null)
        val id = idOf(intent.data) ?: return render("Private page", note("This isn't a private page link."))
        val p = PrivatePages.get(this, id)
        if (p != null) {
            title = p.optString("title").ifEmpty { "Private page" }
            return render(title.toString(), p.getString("html"))
        }
        if (tries-- <= 0) {
            return render("Private page", note("This page isn't on this phone yet. Seafox gets it at its next sync with Keel " +
                "(\"Share tabs with Keel\" must be on); open the link again in a minute."))
        }
        if (tries == 29) Trail.get(applicationContext).fetchSoon()
        render("Private page", note("Fetching it from Keel…"))
        handler.postDelayed({ show(intent) }, 2000)
    }

    private fun note(text: String) = "<p class=\"note\">${Html.escapeHtml(text)}</p>"

    private fun render(title: String, body: String) {
        val css = runCatching { assets.open("extensions/seafox/page.css").bufferedReader().readText() }.getOrDefault("")
        val page = "<!doctype html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
            "<meta name=\"color-scheme\" content=\"light dark\"><title>${Html.escapeHtml(title)}</title><style>$css</style></head>" +
            "<body><header><span class=\"lock\">Private page · only on this phone</span></header><article id=\"doc\">$body</article></body></html>"
        web.loadDataWithBaseURL("about:blank", page, "text/html", "utf-8", null)
    }

    companion object {
        private val ID = Regex("[0-9a-f]{32}")

        /** The page id in seafox://p/ID (or seafox://p/ID/), else null. */
        fun idOf(u: Uri?): String? {
            if (u == null || u.scheme != "seafox" || u.host != "p") return null
            return u.pathSegments.singleOrNull()?.takeIf { ID.matches(it) }
        }
    }
}
