package com.arizerner.seafox.trail

import android.content.Context
import org.json.JSONObject

/**
 * Keys to Ari's locked share pages (Ari, #apps, 2026-12-20: "password-protected share pages that skip the password in a
 * signed Seafox browser"). Each arrives signed by the box inside the sync ([PageCommand]) and stays in Seafox's own storage;
 * extension/background.js uses it to open https://share.arizerner.com/ID/ without the password form.
 */
object ShareKeys {
    private val ID = Regex("[A-Za-z0-9_-]{1,100}")
    private val KEY = Regex("[A-Za-z0-9_-]{43}")

    private fun prefs(c: Context) = c.getSharedPreferences("seafox-share-keys", Context.MODE_PRIVATE)

    /** A signed "sharekey" payload: keep the page's key, or drop it once the page is gone or open to all. An older one never replaces a newer. */
    fun take(c: Context, p: JSONObject): String {
        val id = p.getString("page")
        check(ID.matches(id)) { "bad page id" }
        val made = p.getLong("made")
        val had = prefs(c).getString(id, null)?.let { JSONObject(it) }
        if (had != null && had.getLong("made") > made) return "older"
        val gone = p.optBoolean("gone")
        val kept = JSONObject().put("made", made)   // a dropped key leaves its time, so a late older one can't bring it back
        if (!gone) kept.put("k", p.getString("k").also { check(KEY.matches(it)) { "bad key" } })
        check(prefs(c).edit().putString(id, kept.toString()).commit()) { "not stored" }
        return if (gone) "removed" else "saved"
    }

    fun get(c: Context, id: String): JSONObject? =
        prefs(c).getString(id, null)?.let { JSONObject(it).optString("k") }?.takeIf { it.isNotEmpty() }?.let { JSONObject().put("k", it) }
}
