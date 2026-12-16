package com.arizerner.crownest.trail

import org.json.JSONArray
import org.json.JSONObject

/**
 * What of a Glean ping may leave the phone (the privacy note in CLAUDE.md, OK'd by @apps 2026-12-16): nothing that marks
 * private browsing, and no free text. Drops every event or metric whose name mentions "private", events whose extras say
 * private mode, labels that mention private, Rust error details and breadcrumbs, and all text metrics.
 */
object UsageFilter {
    private val FREE_TEXT = setOf("rust_component_errors.details", "rust_component_errors.breadcrumbs")

    fun clean(ping: String): String {
        val p = JSONObject(ping)
        p.optJSONArray("events")?.let { p.put("events", events(it)) }
        p.optJSONObject("metrics")?.let { metrics(it) }
        return p.toString()
    }

    private fun mentionsPrivate(s: String) = s.contains("private", ignoreCase = true)

    private fun events(all: JSONArray): JSONArray {
        val kept = JSONArray()
        for (i in 0 until all.length()) {
            val e = all.optJSONObject(i) ?: continue
            val name = e.optString("category") + "." + e.optString("name")
            val extra = e.optJSONObject("extra")
            val privateExtra = extra != null && extra.keys().asSequence().any { k ->
                val v = extra.optString(k)
                mentionsPrivate(k) && v != "false" || (k == "mode" && mentionsPrivate(v))
            }
            if (!mentionsPrivate(name) && !privateExtra) kept.put(e)
        }
        return kept
    }

    private fun metrics(m: JSONObject) {
        m.remove("text")
        for (type in m.keys().asSequence().toList()) {
            val byName = m.optJSONObject(type) ?: continue
            for (name in byName.keys().asSequence().toList()) {
                if (mentionsPrivate(name) || name in FREE_TEXT) { byName.remove(name); continue }
                val labels = byName.optJSONObject(name) ?: continue
                if (type.startsWith("labeled_")) for (l in labels.keys().asSequence().toList()) if (mentionsPrivate(l)) labels.remove(l)
            }
        }
    }
}
