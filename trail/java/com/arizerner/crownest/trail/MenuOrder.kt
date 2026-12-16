package com.arizerner.crownest.trail

/**
 * Ari's own order for the menu's tools (Ari, #browser 7565: "please give me a way to reorder/hide menu options"): each item is
 * in the menu, under More, or hidden, in Ari's order. Plain Kotlin, tested in CI (trail/test/MenuOrderTest.kt).
 */
object MenuOrder {
    enum class Place { MENU, MORE, HIDDEN }

    data class Entry(val id: String, val place: Place)

    /** Saved form: one "id place" per line. Unknown or broken lines are skipped. */
    fun parse(text: String): List<Entry> =
        text.lines().mapNotNull { line ->
            val parts = line.trim().split(Regex("\\s+"))
            val place = parts.getOrNull(1)?.let { p -> Place.values().firstOrNull { it.name.equals(p, ignoreCase = true) } }
            if (parts.size == 2 && parts[0].isNotEmpty() && place != null) Entry(parts[0], place) else null
        }.distinctBy { it.id }

    fun format(entries: List<Entry>): String = entries.joinToString("\n") { "${it.id} ${it.place.name.lowercase()}" }

    /**
     * Ari's saved order over today's items: saved items that still exist, in Ari's order and place; anything new (a Firefox
     * update, a new Seafox item) after them, in its own default place. Nothing saved gives the defaults.
     */
    fun merge(defaults: List<Entry>, saved: List<Entry>): List<Entry> {
        val known = defaults.map { it.id }.toSet()
        val kept = saved.filter { it.id in known }
        val keptIds = kept.map { it.id }.toSet()
        return kept + defaults.filter { it.id !in keptIds }
    }
}
