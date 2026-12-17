package com.arizerner.crownest.trail

import android.content.Context
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mozilla.appservices.places.BookmarkRoot
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.compose.base.text.Text
import mozilla.components.compose.menu.data.MenuItem
import mozilla.components.compose.menu.data.MenuItemTitle
import mozilla.components.compose.menu.data.StandardMenuItem
import mozilla.components.compose.menu.store.MenuEvent
import mozilla.components.compose.menu.ui.MenuItemIconRes
import mozilla.components.concept.storage.BookmarkNodeType
import mozilla.components.feature.tabs.TabsUseCases
import mozilla.components.ui.icons.R as iconsR
import org.mozilla.fenix.R
import org.mozilla.fenix.components.menu.MenuHost
import org.mozilla.fenix.components.menu.MenuItemProvider
import org.mozilla.fenix.components.menu.MenuTarget
import org.mozilla.fenix.ext.components

/**
 * "Save for later": closes the tab and keeps the page in a Later bookmarks folder, which Firefox Sync carries to the computer;
 * Keel gets the list too (Ari, #browser, 2026-12-17: "check this out someday later, close the tab for now so that I can
 * declutter my tabs without losing things. Obviously Keel gets the list"). Never sent to Keel for off-history tabs.
 */
class LaterMenuItemProvider(
    private val context: Context,
    private val browserStore: BrowserStore,
    private val tabsUseCases: TabsUseCases,
    private val target: MenuTarget,
    scope: CoroutineScope,
) : MenuItemProvider {
    private object Save : MenuEvent

    override val itemsFlow: StateFlow<List<MenuItem>> =
        when (target) {
            MenuTarget.CustomizeMenu -> MutableStateFlow(listOf(ITEM))
            MenuTarget.Preview -> MutableStateFlow(listOf(ITEM))
            else ->
                browserStore.stateFlow.map { listOfNotNull(it.item()) }
                    .stateIn(scope, SharingStarted.Eagerly, listOfNotNull(browserStore.state.item()))
        }

    override fun handles(event: MenuEvent) = target != MenuTarget.Preview && event == Save

    override fun onEvent(event: MenuEvent, menu: MenuHost) {
        val tab = target.browserSessionFrom(browserStore.state) ?: return
        menu.dismiss()
        val url = tab.content.url
        val title = tab.content.title.ifBlank { url }
        tabsUseCases.removeTab(tab.id)   // Firefox's recently closed tabs can bring it back
        Trail.get(context).later(url, title, tab.content.private || QuietTabs.isQuiet(tab.id))
        val app = context.applicationContext
        work.launch {
            val ok = runCatching { save(app, url, title) }.isSuccess
            withContext(Dispatchers.Main) {
                Toast.makeText(app, if (ok) R.string.keel_later_saved else R.string.keel_later_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun BrowserState.item(): MenuItem? {
        val tab = target.browserSessionFrom(this) ?: return null
        val url = tab.content.url
        if (tab.content.private || !(url.startsWith("https://") || url.startsWith("http://"))) return null
        return ITEM
    }

    companion object {
        private const val FOLDER = "Later"
        private val work = CoroutineScope(SupervisorJob() + Dispatchers.IO)   // outlives the menu

        /** The addresses now in the Later folder (Ari reads and removes them there), or null if it can't be read. */
        suspend fun saved(c: Context): List<String>? = runCatching {
            val books = c.components.core.bookmarksStorage
            val mobile = books.getTree(BookmarkRoot.Mobile.id).getOrThrow()
            val folder = mobile?.children?.firstOrNull { it.type == BookmarkNodeType.FOLDER && it.title == FOLDER }?.guid ?: return@runCatching emptyList()
            books.getTree(folder).getOrThrow()?.children.orEmpty().mapNotNull { it.url }
        }.getOrNull()

        /** Adds [url] to the Later folder under Mobile bookmarks, making the folder the first time; once per address. */
        private suspend fun save(c: Context, url: String, title: String) {
            val books = c.components.core.bookmarksStorage
            val mobile = books.getTree(BookmarkRoot.Mobile.id).getOrThrow()
            val folder = mobile?.children?.firstOrNull { it.type == BookmarkNodeType.FOLDER && it.title == FOLDER }?.guid
                ?: books.addFolder(BookmarkRoot.Mobile.id, FOLDER, 0u).getOrThrow()
            val there = books.getTree(folder).getOrThrow()?.children.orEmpty().any { it.url == url }
            if (!there) books.addItem(folder, url, title, 0u).getOrThrow()
        }

        private val ITEM =
            StandardMenuItem(
                title = MenuItemTitle(Text.Resource(R.string.keel_later_menu)),
                icon = MenuItemIconRes(iconsR.drawable.mozac_ic_bookmark_tray_24),
                onClickEvent = Save,
            )
    }
}
