package com.arizerner.crownest.trail

import android.content.Context
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.semantics.Role
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.compose.base.text.Text
import mozilla.components.compose.menu.data.MenuItem
import mozilla.components.compose.menu.data.MenuItemBadge
import mozilla.components.compose.menu.data.MenuItemTitle
import mozilla.components.compose.menu.data.StandardMenuItem
import mozilla.components.compose.menu.store.MenuEvent
import mozilla.components.compose.menu.ui.MenuItemIconRes
import mozilla.components.compose.menu.ui.MenuItemState
import mozilla.components.ui.icons.R as iconsR
import org.mozilla.fenix.R
import org.mozilla.fenix.components.menu.MenuHost
import org.mozilla.fenix.components.menu.MenuItemProvider
import org.mozilla.fenix.components.menu.MenuTarget

/** The "Keep out of history" switch for the current (normal) tab, in the menu's More list. See [QuietTabs]. */
class QuietTabMenuItemProvider(
    private val context: Context,
    private val browserStore: BrowserStore,
    private val target: MenuTarget,
    scope: CoroutineScope,
) : MenuItemProvider {
    private object TurnOn : MenuEvent
    private object TurnOff : MenuEvent

    override val itemsFlow: StateFlow<List<MenuItem>> =
        when (target) {
            MenuTarget.CustomizeMenu -> MutableStateFlow(listOf(DEFAULT))
            MenuTarget.Preview -> MutableStateFlow(listOf(DEFAULT))
            else ->
                combine(browserStore.stateFlow, snapshotFlow { QuietTabs.ids.value }) { state, _ -> listOfNotNull(state.item()) }
                    .stateIn(scope, SharingStarted.Eagerly, listOfNotNull(browserStore.state.item()))
        }

    override fun handles(event: MenuEvent) = target != MenuTarget.Preview && (event == TurnOn || event == TurnOff)

    override fun onEvent(event: MenuEvent, menu: MenuHost) {
        val tab = target.browserSessionFrom(browserStore.state) ?: return
        menu.dismiss()
        QuietTabs.set(context, browserStore, tab.id, quiet = event == TurnOn)
    }

    /** Offered for normal tabs only: private tabs keep no history anyway. */
    private fun BrowserState.item(): MenuItem? {
        val tab = target.browserSessionFrom(this)?.takeIf { !it.content.private && it.id == selectedTabId } ?: return null
        val on = QuietTabs.isQuiet(tab.id)
        val state = if (on) MenuItemState.ACTIVE else MenuItemState.DEFAULT
        return DEFAULT.copy(
            onClickEvent = if (on) TurnOff else TurnOn,
            badge = MenuItemBadge(
                text = Text.Resource(if (on) R.string.browser_feature_desktop_site_on else R.string.browser_feature_desktop_site_off),
                state = state,
            ),
            state = state,
        )
    }

    companion object {
        private val DEFAULT =
            StandardMenuItem(
                title = MenuItemTitle(Text.Resource(R.string.keel_quiet_menu)),
                icon = MenuItemIconRes(iconsR.drawable.mozac_ic_history_24),
                role = Role.Switch,
            )
    }
}
