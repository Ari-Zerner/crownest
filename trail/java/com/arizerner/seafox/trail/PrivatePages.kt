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
    private fun store(c: Context) = PageStore(File(c.filesDir, "private-pages").apply { mkdirs() })

    /** A signed "doc" command's payload. */
    fun take(c: Context, p: JSONObject): String = store(c).take(p)

    /** For the extension's page view: the page with [id] (a long one's parts are then asked for one by one), or null. */
    fun get(c: Context, id: String): JSONObject? = store(c).get(id)

    fun part(c: Context, id: String, set: String, n: Int): JSONObject? = store(c).part(id, set, n)
}
