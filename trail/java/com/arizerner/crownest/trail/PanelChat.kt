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
    class Line(val who: String, val text: String, val t: Long, val title: String)

    private const val PREFS = "keel_panel"
    private const val KEEP = 300
    private val listeners = mutableSetOf<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    @Volatile var waiting = false   // Ari wrote and Keel hasn't answered yet
        private set

    fun lines(c: Context): List<Line> {
        val a = JSONArray(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("lines", "[]"))
        return List(a.length()) { a.getJSONObject(it).let { o -> Line(o.getString("who"), o.getString("text"), o.getLong("t"), o.optString("title")) } }
    }

    private fun add(c: Context, line: Line) {
        val p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        synchronized(this) {
            val a = JSONArray(p.getString("lines", "[]"))
            a.put(JSONObject().put("who", line.who).put("text", line.text).put("t", line.t).put("title", line.title))
            val keep = JSONArray().apply { for (i in maxOf(0, a.length() - KEEP) until a.length()) put(a.get(i)) }
            p.edit().putString("lines", keep.toString()).commit()
        }
        main.post { listeners.toList().forEach { it() } }
    }

    /** Ari wrote [text] about the page in tab [tab]. */
    fun said(c: Context, tab: String, text: String, title: String) {
        waiting = true
        add(c, Line("ari", text, System.currentTimeMillis(), title))
        Trail.get(c).say(tab, text)
    }

    /** Keel answered (a signed reply that came with the sync). */
    fun heard(c: Context, text: String) {
        waiting = false
        add(c, Line("keel", text, System.currentTimeMillis(), ""))
    }

    fun clear(c: Context) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove("lines").commit()
        main.post { listeners.toList().forEach { it() } }
    }

    fun listen(l: () -> Unit) { listeners.add(l) }
    fun unlisten(l: () -> Unit) { listeners.remove(l) }
}
