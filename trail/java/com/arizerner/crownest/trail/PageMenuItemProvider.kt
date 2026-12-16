package com.arizerner.crownest.trail

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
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
 * Two page items in Seafox's menu (Ari, #browser 7548-7551):
 * - "Ask Keel about this page": opens the Keel app with the page's title and address ready to send, and lets Keel see the page
 *   and change it on Ari's request ([Trail.asked]). Normal tabs only, never private or off-history ones.
 * - "Text view": a PDF reflowed into plain, phone-sized text (extension/textview.html), on the phone.
 */
class PageMenuItemProvider(
    private val context: Context,
    private val browserStore: BrowserStore,
    private val tabsUseCases: TabsUseCases,
    private val target: MenuTarget,
    private val kind: Kind,
    scope: CoroutineScope,
) : MenuItemProvider {
    enum class Kind { ASK, TEXT }

    // One event per item: a shared one made both providers claim each tap (Text view opened the Keel app).
    private data class Open(val kind: Kind) : MenuEvent

    private val item =
        StandardMenuItem(
            title = MenuItemTitle(Text.Resource(if (kind == Kind.ASK) R.string.keel_ask_menu else R.string.keel_textview_menu)),
            icon = MenuItemIconRes(if (kind == Kind.ASK) iconsR.drawable.mozac_ic_sparkle_24 else iconsR.drawable.mozac_ic_reader_view_24),
            onClickEvent = Open(kind),
        )

    override val itemsFlow: StateFlow<List<MenuItem>> =
        when (target) {
            MenuTarget.CustomizeMenu, MenuTarget.Preview -> MutableStateFlow(listOf(item))
            else ->
                browserStore.stateFlow.map { listOfNotNull(it.item()) }
                    .stateIn(scope, SharingStarted.Eagerly, listOfNotNull(browserStore.state.item()))
        }

    override fun handles(event: MenuEvent) = target != MenuTarget.Preview && event == Open(kind)

    override fun onEvent(event: MenuEvent, menu: MenuHost) {
        val tab = target.browserSessionFrom(browserStore.state) ?: return
        menu.dismiss()
        when (kind) {
            Kind.TEXT -> {
                val base = SeafoxExtension.baseUrl() ?: return
                tabsUseCases.addTab(base + "textview.html?src=" + Uri.encode(tab.content.url), selectTab = true, parentId = tab.id)
            }
            Kind.ASK -> {
                Trail.get(context).asked(tab.id)
                val text = listOf(tab.content.title, tab.content.url).filter { it.isNotBlank() }.distinct().joinToString("\n")
                val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try {
                    context.startActivity(Intent(share).setPackage(KEEL_APP))
                } catch (e: ActivityNotFoundException) {
                    context.startActivity(Intent.createChooser(share, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        }
    }

    private fun BrowserState.item(): MenuItem? {
        val tab = target.browserSessionFrom(this) ?: return null
        val url = tab.content.url
        if (!(url.startsWith("https://") || url.startsWith("http://"))) return null
        return when (kind) {
            Kind.ASK -> if (tab.content.private || QuietTabs.isQuiet(tab.id)) null else item
            Kind.TEXT -> if (isPdf(url)) item else null
        }
    }

    companion object {
        private const val KEEL_APP = "com.arizerner.keel"

        fun isPdf(url: String) = Uri.parse(url).path.orEmpty().endsWith(".pdf", ignoreCase = true)
    }
}
