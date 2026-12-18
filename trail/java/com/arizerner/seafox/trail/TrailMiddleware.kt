package com.arizerner.seafox.trail

import android.content.Context
import mozilla.components.browser.state.action.BrowserAction
import mozilla.components.browser.state.action.ContentAction
import mozilla.components.browser.state.action.EngineAction
import mozilla.components.browser.state.action.RecentlyClosedAction
import mozilla.components.browser.state.action.TabListAction
import mozilla.components.browser.state.selector.findTab
import mozilla.components.browser.state.selector.findTabOrCustomTab
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.lib.state.Middleware
import mozilla.components.lib.state.Store

/**
 * Seafox's one hook into Firefox's tab store (added to Core.kt by rebrand.sh). Watches and never delays an action; the only
 * one it changes is Recently closed's, which never keeps an off-history tab (QuietTabs).
 */
class TrailMiddleware(private val context: Context) : Middleware<BrowserState, BrowserAction> {
    private val trail = Trail.get(context)

    override fun invoke(store: Store<BrowserState, BrowserAction>, next: (BrowserAction) -> Unit, action: BrowserAction) {
        QuietTabs.load(context)
        if (action is RecentlyClosedAction.AddClosedTabsAction) {
            val kept = action.tabs.filterNot { QuietTabs.isQuiet(it.state.id) }
            if (kept.size != action.tabs.size) { if (kept.isNotEmpty()) next(action.copy(tabs = kept)); return }
        }
        val before = (action as? ContentAction.UpdateUrlAction)?.let { store.state.findTab(it.sessionId)?.content?.url }
        next(action)
        when (action) {
            is ContentAction.UpdateUrlAction -> {
                // A pairing link opened in CrowNest itself.
                val any = store.state.findTabOrCustomTab(action.sessionId)
                if (any?.content?.private == false) TrailRules.pairingCode(action.url)?.let { trail.askToPair(it) }
                store.state.findTab(action.sessionId)?.let { tab ->
                    val quiet = QuietTabs.isQuiet(tab.id)
                    if (quiet) tab.engineState.engineSession?.let { QuietTabs.apply(context, it, true) }
                    trail.visited(tab.id, tab.content.url, tab.content.private || quiet, reloaded = tab.restored && before == tab.content.url)
                }
            }
            is ContentAction.UpdateTitleAction ->
                store.state.findTab(action.sessionId)?.let {
                    trail.titled(it.id, it.content.url, action.title, it.content.private || QuietTabs.isQuiet(it.id))
                }
            // Each time a tab gets a (new) engine, an off-history tab's engine is kept from recording history.
            is EngineAction.LinkEngineSessionAction ->
                if (QuietTabs.isQuiet(action.tabId)) QuietTabs.apply(context, action.engineSession, true)
            is TabListAction -> {
                if (action is TabListAction.AddTabAction && !action.tab.content.private) QuietTabs.added(context, action.tab.id, action.tab.parentId)
                if (action is TabListAction.RestoreAction) QuietTabs.prune(context, store.state.tabs.map { it.id }.toSet())
                trail.changed()
            }
            else -> {}
        }
    }
}
