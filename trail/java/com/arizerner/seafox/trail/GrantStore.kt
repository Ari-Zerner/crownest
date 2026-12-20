package com.arizerner.seafox.trail

import java.security.MessageDigest
import org.json.JSONObject

/**
 * Which sites may recognise Ari's Seafox, and how (Ari, #apps, 2026-12-20: "Can we generalize the Seafox signing so similar
 * checks in the future don't need an update?"). The box sends each grant signed ([PageCommand]); Seafox names no site itself.
 * - "key": the key to one locked page, handed to that page in place of its password (extension/locked.js).
 * - "sign": the site may ask Seafox to sign its server's challenge (extension/sign.js, SITE-SIGN.md).
 * Every change carries a revision from one counter that only goes up, and a removal is a change too, kept here for good, so a
 * late or repeated older command can't bring anything back. A type or version this Seafox doesn't know is kept but never used:
 * a later Seafox that knows it finds it here. Plain Kotlin, tested in CI (trail/test/GrantStoreTest.kt).
 */
class GrantStore(private val load: () -> String?, private val save: (String) -> Boolean) {
    private var held: JSONObject? = null

    private fun all(): JSONObject = held ?: (load()?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()).also { held = it }

    /** A signed "grant" payload. */
    @Synchronized
    fun take(p: JSONObject): String {
        val id = p.getString("grant")
        check(ID.matches(id)) { "bad grant id" }
        val rev = p.getLong("rev")
        check(rev > 0) { "bad revision" }
        val had = all().optJSONObject(id)
        if (had != null && had.getLong("rev") >= rev) return if (had.getLong("rev") == rev) "saved" else "older"
        val g = JSONObject().put("rev", rev)
        val gone = p.optBoolean("gone")
        if (!gone) {
            for (f in FIELDS) if (p.has(f)) g.put(f, p.get(f))
            if (known(g)) check(sound(g)) { "bad grant" }
        }
        val next = JSONObject(all().toString()).put(id, g)
        check(save(next.toString())) { "not stored" }
        held = next
        return if (gone) "removed" else if (known(g)) "saved" else "kept for a newer Seafox"
    }

    /** What this Seafox holds, as one hash: the box compares it with its own list and sends what's missing. */
    @Synchronized
    fun digest(): String {
        val lines = all().keys().asSequence().toList().sorted().joinToString("") { "$it ${all().getJSONObject(it).getLong("rev")}\n" }
        return MessageDigest.getInstance("SHA-256").digest(lines.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    /** The sites with a grant of [type], so the extension needn't ask about every page. */
    @Synchronized
    fun origins(type: String): List<String> = live(type).map { it.second.getString("origin") }.distinct().sorted()

    /** The key to the locked page at [url] (its query and fragment don't matter), or null. */
    @Synchronized
    fun key(url: String): String? = live("key").firstOrNull { covers(it.second, url) }?.second?.getJSONObject("data")?.getString("k")

    /** True if the page at [url] may have a challenge signed under grant [id]. */
    @Synchronized
    fun maySign(id: String, url: String): Boolean = live("sign").any { it.first == id && covers(it.second, url) }

    private fun live(type: String) = all().keys().asSequence().map { it to all().getJSONObject(it) }.filter { known(it.second) && it.second.getString("type") == type }.toList()

    private fun known(g: JSONObject) = g.optInt("v") == 1 && g.optString("type") in setOf("key", "sign")

    private fun sound(g: JSONObject): Boolean {
        val path = g.optString("path")
        return ORIGIN.matches(g.optString("origin")) && PATH.matches(path) &&
            (g.getString("type") == "sign" || !path.endsWith("*") && KEY.matches(g.optJSONObject("data")?.optString("k").orEmpty()))
    }

    private fun covers(g: JSONObject, url: String): Boolean {
        val origin = g.getString("origin")
        if (!url.startsWith("$origin/")) return false
        val path = url.substring(origin.length).takeWhile { it != '?' && it != '#' }
        val rule = g.getString("path")
        return if (rule.endsWith("*")) path.startsWith(rule.dropLast(1)) else path == rule
    }

    companion object {
        private val FIELDS = listOf("v", "type", "origin", "path", "data")
        private val ID = Regex("[A-Za-z0-9._:-]{1,120}")
        private val ORIGIN = Regex("https://[a-z0-9-]+(\\.[a-z0-9-]+)+")
        private val PATH = Regex("/[A-Za-z0-9._~%/-]{0,200}\\*?")
        private val KEY = Regex("[A-Za-z0-9_-]{43}")
        private val CHALLENGE = Regex("[A-Za-z0-9_-]{22,128}")
        const val SIGNED_FOR = 60_000L

        fun goodChallenge(s: String) = CHALLENGE.matches(s)

        /** Exactly what a "sign" answer signs. The first line keeps it from being mistaken for any other signature. */
        fun statement(origin: String, grant: String, challenge: String, time: Long, expires: Long, signer: String) =
            "seafox-site-sign v1\n$origin\n$grant\n$challenge\n$time\n$expires\n$signer"
    }
}
