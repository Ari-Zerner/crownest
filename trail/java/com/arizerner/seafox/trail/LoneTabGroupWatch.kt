package com.arizerner.seafox.trail

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import mozilla.components.feature.tabdata.coordinator.TabDataCoordinator

/** Follows Firefox's tab data for the app's lifetime and ungroups lone tabs ([LoneTabGroups]). Started once, in FenixApplication. */
object LoneTabGroupWatch {
    fun start(coordinator: TabDataCoordinator, scope: CoroutineScope) {
        scope.launch(Dispatchers.Default) {
            var before: Map<String, Int>? = null
            val asked = mutableSetOf<String>()
            coordinator.tabsSnapshot.collect { snap ->
                if (snap == null || !snap.tabGroupsEnabled) return@collect
                val groups = snap.tabGroups.map { LoneTabGroups.Group(it.id, it.tabIds.size, it.lastModified) }
                for (id in LoneTabGroups.toUngroup(before, groups, System.currentTimeMillis())) {
                    if (asked.add(id)) runCatching { coordinator.ungroupTabGroup(tabGroupId = id) }
                }
                val now = groups.associate { it.id to it.tabs }
                asked.retainAll(now.keys)
                before = now
            }
        }
    }
}
