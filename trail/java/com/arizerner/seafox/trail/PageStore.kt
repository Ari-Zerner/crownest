package com.arizerner.seafox.trail

import java.io.File
import org.json.JSONObject

/**
 * The files behind [PrivatePages]. A short page is one file, ID.json. A long one (photos inside it) comes in parts, each
 * signed by the box; they wait beside it as ID-SET-N.part, and ID.json is written only once every part of the set is here,
 * so a page being replaced keeps showing its old version until the new one is whole.
 */
class PageStore(private val dir: File) {
    /** Store a "doc" payload, or drop the page if the box says it's gone. Taking the same one twice is harmless. */
    fun take(p: JSONObject): String {
        val id = p.getString("doc")
        check(ID.matches(id)) { "bad page id" }
        if (p.optBoolean("gone")) {
            File(dir, "$id.json").delete()
            dropParts(id, keep = null)
            return "removed"
        }
        val html = p.getString("html")
        check(html.length <= MAX_HTML) { "size" }
        val head = JSONObject().put("title", p.optString("title").take(300)).put("made", p.getLong("made"))
        val parts = p.optInt("parts", 1)
        if (parts == 1) {
            write("$id.json", head.put("html", html).toString())
            dropParts(id, keep = null)
            return "saved"
        }
        val set = p.getString("set")
        val part = p.getInt("part")
        check(SET.matches(set) && parts in 2..MAX_PARTS && part in 0 until parts) { "bad part" }
        write("$id-$set-$part.part", html)
        if ((0 until parts).any { !File(dir, "$id-$set-$it.part").exists() }) return "part"
        write("$id.json", head.put("set", set).put("parts", parts).toString())
        dropParts(id, keep = set)
        return "saved"
    }

    /** The page with [id]: its html, or for a long one its set and number of parts. Null if it isn't here (yet). */
    fun get(id: String): JSONObject? {
        val f = File(dir, "$id.json")
        return if (ID.matches(id) && f.exists()) runCatching { JSONObject(f.readText()) }.getOrNull() else null
    }

    fun part(id: String, set: String, n: Int): JSONObject? {
        val f = File(dir, "$id-$set-$n.part")
        return if (ID.matches(id) && SET.matches(set) && f.exists()) JSONObject().put("html", f.readText()) else null
    }

    /** Whole or not at all, even if Android stops the app halfway. */
    private fun write(name: String, text: String) {
        val tmp = File(dir, "$name.tmp")
        tmp.writeText(text)
        check(tmp.renameTo(File(dir, name))) { "not stored" }
    }

    private fun dropParts(id: String, keep: String?) {
        dir.listFiles().orEmpty().filter { it.name.startsWith("$id-") && (keep == null || !it.name.startsWith("$id-$keep-")) }.forEach { it.delete() }
    }

    companion object {
        private val ID = Regex("[0-9a-f]{32}")
        private val SET = Regex("[0-9a-f]{16}")
        private const val MAX_HTML = 400_000
        private const val MAX_PARTS = 64
    }
}
