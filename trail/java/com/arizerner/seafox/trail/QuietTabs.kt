package com.arizerner.seafox.trail

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import mozilla.components.browser.state.selector.findTab
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.concept.engine.EngineSession
import org.mozilla.fenix.ext.components

/**
 * Off-history tabs (Ari, #browser 6821/6823): normal tabs with Ari's normal logins whose visits are never saved, so nothing
 * from them reaches history, the address bar's autofill and suggestions, the home page, Recently closed, or Keel.
 * A tab is marked by the menu switch "Keep out of history", or born marked from the "Off-history tab" shortcut.
 * How: the tab's engine session gets no history delegate, so Gecko never reports its visits or titles to Places.
 */
object QuietTabs {
    private const val PREFS = "keel_quiet_tabs"
    private const val ARM_MS = 5 * 60_000L   // the shortcut marks the next tab opened within this
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Marked tab ids; Compose state, so the tabs list redraws its marks when it changes. */
    val ids = mutableStateOf<Set<String>>(emptySet())
    private var loaded = false
    private var armedAt = 0L

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        ids.value = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet("ids", emptySet())!!.toSet()
    }

    fun isQuiet(id: String?) = id != null && id in ids.value

    /** How the tabs list shows a marked tab's title. */
    fun mark(id: String, title: String) = if (isQuiet(id)) "🕶 $title" else title

    private fun save(context: Context, new: Set<String>) {
        ids.value = new
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet("ids", new).apply()
    }

    /** The "Off-history tab" shortcut: the next normal tab opened is born marked. */
    fun arm() { armedAt = SystemClock.elapsedRealtime() }

    /**
     * A normal tab was just added: mark it if the shortcut asked for that, or if it was opened from an off-history tab
     * (Ari, #browser 7940: "a tab opened from an off-history tab should also be off-history").
     */
    fun added(context: Context, id: String, parentId: String?) {
        load(context)
        val fromQuiet = isQuiet(parentId)
        val fresh = armedAt != 0L && SystemClock.elapsedRealtime() - armedAt < ARM_MS
        if (armedAt != 0L) armedAt = 0L
        if (fresh || fromQuiet) save(context, ids.value + id)
    }

    /** Ari flipped the switch on a tab. Turning it on also removes the page the tab is on from history. */
    fun set(context: Context, store: BrowserStore, id: String, quiet: Boolean) {
        load(context)
        save(context, if (quiet) ids.value + id else ids.value - id)
        val tab = store.state.findTab(id) ?: return
        tab.engineState.engineSession?.let { apply(context, it, quiet) }
        if (quiet) {
            Trail.get(context).forget(id)
            val url = tab.content.url
            scope.launch { runCatching { context.components.core.historyStorage.deleteVisitsFor(url) } }
        }
    }

    /** Give or take away an engine session's history recording. */
    fun apply(context: Context, session: EngineSession, quiet: Boolean) {
        session.settings.historyTrackingDelegate =
            if (quiet) null else context.components.core.engine.settings.historyTrackingDelegate
    }

    /** Forget marks of tabs that no longer exist (they can't come back: Recently closed never keeps marked tabs). */
    fun prune(context: Context, open: Set<String>) {
        load(context)
        val keep = ids.value intersect open
        if (keep != ids.value) save(context, keep)
    }
}
