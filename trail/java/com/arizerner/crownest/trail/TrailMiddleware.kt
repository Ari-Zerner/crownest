package com.arizerner.crownest.trail

import android.content.Context
import mozilla.components.browser.state.action.BrowserAction
import mozilla.components.browser.state.action.ContentAction
import mozilla.components.browser.state.action.TabListAction
import mozilla.components.browser.state.selector.findTab
import mozilla.components.browser.state.selector.findTabOrCustomTab
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.lib.state.Middleware
import mozilla.components.lib.state.Store

/** CrowNest's one hook into Firefox's tab store (added to Core.kt by rebrand.sh). Watches; never changes or delays an action. */
class TrailMiddleware(context: Context) : Middleware<BrowserState, BrowserAction> {
    private val trail = Trail.get(context)

    override fun invoke(store: Store<BrowserState, BrowserAction>, next: (BrowserAction) -> Unit, action: BrowserAction) {
        val before = (action as? ContentAction.UpdateUrlAction)?.let { store.state.findTab(it.sessionId)?.content?.url }
        next(action)
        when (action) {
            is ContentAction.UpdateUrlAction -> {
                // A pairing link opened in CrowNest itself.
                val any = store.state.findTabOrCustomTab(action.sessionId)
                if (any?.content?.private == false) TrailRules.pairingCode(action.url)?.let { trail.askToPair(it) }
                store.state.findTab(action.sessionId)?.let { tab ->
                    trail.visited(tab.id, tab.content.url, tab.content.private, reloaded = tab.restored && before == tab.content.url)
                }
            }
            is ContentAction.UpdateTitleAction ->
                store.state.findTab(action.sessionId)?.let { trail.titled(it.id, it.content.url, action.title, it.content.private) }
            is TabListAction -> trail.changed()
            else -> {}
        }
    }
}
