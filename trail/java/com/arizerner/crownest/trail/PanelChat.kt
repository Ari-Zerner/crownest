package com.arizerner.crownest.trail

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject

/**
 * The Keel panel's conversation (Ari, #browser: "I want these as part of the browser experience"; tapped "Keel panel"): what
 * Ari wrote and what Keel answered, newest last, kept on the phone (the box keeps its own copy). Never about private tabs.
 */
object PanelChat {
    class Line(val who: String, val text: String, val t: Long, val title: String, val site: String)

    private const val PREFS = "keel_panel"
    private const val KEEP = 300
    private val listeners = mutableSetOf<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var waitingOn: String? = null   // the site where Ari wrote and Keel hasn't answered yet

    fun waiting(site: String) = waitingOn == site

    /**
     * Which conversation a page belongs to (Ari, #browser, 2026-12-17: "Site changes panel should be per-site, it's bad UX to
     * open it and see unrelated messages"): its host without www., and on app.arizerner.com, where each of Ari's apps is a
     * path, the host plus the app's folder.
     */
    fun site(url: String): String {
        val u = android.net.Uri.parse(url)
        val host = u.host.orEmpty().lowercase().removePrefix("www.")
        return if (host == "app.arizerner.com") host + "/" + u.pathSegments.firstOrNull().orEmpty() else host
    }

    /** This site's conversation, oldest first. */
    fun lines(c: Context, site: String): List<Line> = all(c).filter { it.site == site }

    private fun all(c: Context): List<Line> {
        val a = JSONArray(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("lines", "[]"))
        return List(a.length()) {
            a.getJSONObject(it).let { o -> Line(o.getString("who"), o.getString("text"), o.getLong("t"), o.optString("title"), o.optString("site")) }
        }
    }

    private fun add(c: Context, line: Line) {
        val p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        synchronized(this) {
            val a = JSONArray(p.getString("lines", "[]"))
            a.put(JSONObject().put("who", line.who).put("text", line.text).put("t", line.t).put("title", line.title).put("site", line.site))
            val keep = JSONArray().apply { for (i in maxOf(0, a.length() - KEEP) until a.length()) put(a.get(i)) }
            p.edit().putString("lines", keep.toString()).commit()
        }
        main.post { listeners.toList().forEach { it() } }
    }

    /** Ari wrote [text] about the page in tab [tab]. */
    fun said(c: Context, tab: String, text: String, title: String, url: String) {
        waitingOn = site(url)
        add(c, Line("ari", text, System.currentTimeMillis(), title, site(url)))
        Trail.get(c).say(tab, text)
    }

    /** Keel answered (a signed reply that came with the sync). */
    fun heard(c: Context, text: String, url: String) {
        // The box says which page it's answering; an older box doesn't, so it's the site Ari last wrote about.
        val where = if (url.isNotBlank()) site(url) else all(c).lastOrNull { it.who == "ari" }?.site.orEmpty()
        if (waitingOn == where) waitingOn = null
        add(c, Line("keel", text, System.currentTimeMillis(), "", where))
    }

    fun clear(c: Context) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove("lines").commit()
        main.post { listeners.toList().forEach { it() } }
    }

    fun listen(l: () -> Unit) { listeners.add(l) }
    fun unlisten(l: () -> Unit) { listeners.remove(l) }
}
