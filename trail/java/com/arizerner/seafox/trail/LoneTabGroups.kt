package com.arizerner.seafox.trail

/**
 * A tab group left with one tab turns back into a plain tab (Ari, #browser 2026-12-22: "Tab groups should automatically ungroup
 * when they have only one tab"). A group that drops to one tab is ungrouped at once; a group just made from one tab is left
 * alone so tabs can still be added to it, unless it has sat at one tab for [STALE_MS] by the next start.
 * The rule is plain Kotlin, tested in CI (trail/test/LoneTabGroupsTest.kt); LoneTabGroupWatch.kt wires it to Firefox's tab data.
 */
object LoneTabGroups {
    const val STALE_MS = 10 * 60 * 1000L

    data class Group(val id: String, val tabs: Int, val lastModified: Long)

    /** Groups to ungroup now. [before] is each group's tab count in the previous snapshot, or null for the first one. */
    fun toUngroup(before: Map<String, Int>?, groups: List<Group>, now: Long): List<String> =
        groups.filter { g ->
            g.tabs == 1 && when (val was = before?.get(g.id)) {
                null -> before == null && now - g.lastModified > STALE_MS
                else -> was > 1
            }
        }.map { it.id }
}
