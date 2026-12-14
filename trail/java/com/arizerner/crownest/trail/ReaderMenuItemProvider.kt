package com.arizerner.crownest.trail

import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.compose.base.text.Text
import mozilla.components.compose.menu.data.MenuItem
import mozilla.components.compose.menu.data.MenuItemTitle
import mozilla.components.compose.menu.data.StandardMenuItem
import mozilla.components.compose.menu.store.MenuEvent
import mozilla.components.compose.menu.ui.MenuItemIconRes
import mozilla.components.feature.tabs.TabsUseCases
import mozilla.components.ui.icons.R as iconsR
import org.mozilla.fenix.R
import org.mozilla.fenix.components.menu.MenuHost
import org.mozilla.fenix.components.menu.MenuItemProvider
import org.mozilla.fenix.components.menu.MenuTarget

/**
 * "Add to Reader": opens Ari's reader app on its "Follow this site?" screen for the current page (Ari, #browser 6946; the
 * page is @reader's: it finds the feed, and nothing is followed until Ari taps Follow there). Normal web pages only.
 */
class ReaderMenuItemProvider(
    private val browserStore: BrowserStore,
    private val tabsUseCases: TabsUseCases,
    private val target: MenuTarget,
    scope: CoroutineScope,
) : MenuItemProvider {
    private object Open : MenuEvent

    override val itemsFlow: StateFlow<List<MenuItem>> =
        when (target) {
            MenuTarget.CustomizeMenu -> MutableStateFlow(listOf(ITEM))
            MenuTarget.Preview -> MutableStateFlow(listOf(ITEM))
            else ->
                browserStore.stateFlow.map { listOfNotNull(it.item()) }
                    .stateIn(scope, SharingStarted.Eagerly, listOfNotNull(browserStore.state.item()))
        }

    override fun handles(event: MenuEvent) = target != MenuTarget.Preview && event == Open

    override fun onEvent(event: MenuEvent, menu: MenuHost) {
        val tab = target.browserSessionFrom(browserStore.state) ?: return
        menu.dismiss()
        tabsUseCases.addTab(link(tab.content.url, tab.content.title), selectTab = true, parentId = tab.id)
    }

    private fun BrowserState.item(): MenuItem? {
        val tab = target.browserSessionFrom(this) ?: return null
        val url = tab.content.url
        if (tab.content.private || !(url.startsWith("https://") || url.startsWith("http://")) || url.startsWith(READER)) return null
        return ITEM
    }

    companion object {
        private const val READER = "https://reader.arizerner.com/"

        fun link(url: String, title: String): String =
            READER + "?follow=" + Uri.encode(url) + (if (title.isNotBlank()) "&title=" + Uri.encode(title.take(200)) else "")

        private val ITEM =
            StandardMenuItem(
                title = MenuItemTitle(Text.Resource(R.string.keel_reader_menu)),
                icon = MenuItemIconRes(iconsR.drawable.mozac_ic_newsfeed_24),
                onClickEvent = Open,
            )
    }
}
