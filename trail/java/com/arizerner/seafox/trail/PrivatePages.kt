package com.arizerner.seafox.trail

import android.content.Context
import java.io.File
import org.json.JSONObject

/**
 * Private pages: pages Keel writes for Ari (a portrait, a report) that live only on this phone, never on a public server
 * (Ari, #general, 2026-12-17: "I want this as a page in my browser rather than a message in chat, but not on the public
 * internet. Please work with @browser to make links only Seafox can open"). Each arrives signed by the box inside the sync
 * ([PageCommand]); its link, https://seafox.arizerner.com/p/ID (or the older crownest.arizerner.com/p/ID), shows elsewhere only a stub, and here the page itself
 * (extension/background.js puts it in the tab at its seafox.arizerner.com/p/ID address).
 */
object PrivatePages {
    private val ID = Regex("[0-9a-f]{32}")
    private const val MAX_HTML = 400_000

    private fun dir(c: Context) = File(c.filesDir, "private-pages").apply { mkdirs() }

    /** A signed "doc" command's payload: store the page, or drop it if the box says it's gone. */
    fun take(c: Context, p: JSONObject): String {
        val id = p.getString("doc")
        check(ID.matches(id)) { "bad page id" }
        val f = File(dir(c), "$id.json")
        val made = p.getLong("made")
        val times = c.getSharedPreferences("seafox-private-pages", Context.MODE_PRIVATE)
        if (times.getLong(id, 0) > made) return "older"   // a late older version can't replace a newer one or bring back a removed page
        times.edit().putLong(id, made).commit()
        if (p.optBoolean("gone")) { f.delete(); return "removed" }
        val html = p.getString("html")
        check(html.length <= MAX_HTML) { "size" }
        f.writeText(JSONObject().put("title", p.optString("title").take(300)).put("html", html).put("made", p.getLong("made")).toString())
        return "saved"
    }

    /** The page with [id], for the extension's page view; null if it isn't on the phone (yet). */
    fun get(c: Context, id: String): JSONObject? {
        if (!ID.matches(id)) return null
        val f = File(dir(c), "$id.json")
        return if (f.exists()) runCatching { JSONObject(f.readText()) }.getOrNull() else null
    }
}
