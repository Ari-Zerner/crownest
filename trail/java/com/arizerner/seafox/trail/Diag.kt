package com.arizerner.seafox.trail

import android.content.Context
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * What happened to Ari's locked pages on this phone, for the box (@apps, 2026-12-20, after two misses on the phone that tests
 * elsewhere didn't show: "have Seafox report why it declined, or didn't see, a page it holds a key for"). Short records only: an
 * event name, a site with its first path part, a reason. Never private tabs (the extension doesn't report them), never keys.
 * They ride the next sync and are dropped once the box has them; at most [MAX] wait.
 */
object Diag {
    private const val MAX = 60
    private val EVENT = Regex("[a-z-]{1,20}")
    private val PAGE = Regex("[A-Za-z0-9.:/_-]{0,120}")
    private val lock = Any()

    private fun file(c: Context) = File(c.applicationContext.filesDir, "keel-diag-out.json")

    /** One record from the extension (`op: "diag"`), or from here. Anything not of the expected shape is dropped. */
    fun add(c: Context, m: JSONObject) {
        val e = m.optString("e")
        if (!EVENT.matches(e)) return
        val r = JSONObject().put("t", System.currentTimeMillis()).put("e", e)
        m.optString("page").takeIf { it.isNotEmpty() && PAGE.matches(it) }?.let { r.put("page", it) }
        m.optString("why").takeIf { EVENT.matches(it) }?.let { r.put("why", it) }
        m.optString("watch").takeIf { EVENT.matches(it) }?.let { r.put("watch", it) }
        for (f in listOf("n", "ms", "tries")) if (m.has(f)) r.put(f, m.optLong(f).coerceIn(0L, 1L shl 40))
        if (m.has("early")) r.put("early", m.optBoolean("early"))
        synchronized(lock) {
            val all = pending(c)
            all.put(r)
            val keep = JSONArray().apply { for (i in maxOf(0, all.length() - MAX) until all.length()) put(all.get(i)) }
            runCatching { file(c).writeText(keep.toString()) }
        }
    }

    fun add(c: Context, e: String, vararg fields: Pair<String, Any>) =
        add(c, JSONObject().put("e", e).apply { fields.forEach { (k, v) -> put(k, v) } })

    /** What waits to go. */
    fun pending(c: Context): JSONArray = synchronized(lock) { runCatching { JSONArray(file(c).readText()) }.getOrDefault(JSONArray()) }

    /** The box has the first [n]: keep only what came after. */
    fun sent(c: Context, n: Int) = synchronized(lock) {
        val all = pending(c)
        runCatching { file(c).writeText(JSONArray().apply { for (i in n until all.length()) put(all.get(i)) }.toString()) }
    }
}
