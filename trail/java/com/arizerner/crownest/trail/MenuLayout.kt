package com.arizerner.crownest.trail

import android.content.Context
import org.mozilla.fenix.components.menu.configuration.FenixMenuItem
import com.arizerner.crownest.trail.MenuOrder.Entry
import com.arizerner.crownest.trail.MenuOrder.Place

/** Applies Ari's order ([MenuOrder]) to the menu's tools; edited in Settings → Menu items ([MenuLayoutActivity]). */
object MenuLayout {
    private const val PREFS = "seafox_menu"
    @Volatile private var app: Context? = null
    @Volatile private var lastDefaults: List<Entry> = emptyList()

    fun init(context: Context) { app = context.applicationContext }

    private fun saved(c: Context) = MenuOrder.parse(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("order", "")!!)

    fun save(c: Context, entries: List<Entry>) =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("order", MenuOrder.format(entries)).apply()

    fun reset(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove("order").apply()

    /** Today's items in Ari's order, for the editor (the defaults as of the last time the menu was built). */
    fun entries(c: Context): List<Entry> = MenuOrder.merge(lastDefaults, saved(c))

    private fun id(item: FenixMenuItem) = item::class.simpleName ?: item.toString()

    /** The tools section's items, rearranged: [defaults] is upstream's list, with More holding the rest. */
    fun tools(defaults: List<FenixMenuItem>): List<FenixMenuItem> {
        val byId = LinkedHashMap<String, FenixMenuItem>()
        val entries = ArrayList<Entry>()
        for (item in defaults) {
            if (item is FenixMenuItem.More) {
                item.subMenuItems.forEach { byId[id(it)] = it; entries.add(Entry(id(it), Place.MORE)) }
            } else {
                byId[id(item)] = item; entries.add(Entry(id(item), Place.MENU))
            }
        }
        lastDefaults = entries
        val c = app ?: return defaults
        val order = MenuOrder.merge(entries, saved(c))
        val top = order.filter { it.place == Place.MENU }.mapNotNull { byId[it.id] }
        val more = order.filter { it.place == Place.MORE }.mapNotNull { byId[it.id] }
        return if (more.isEmpty()) top else top + FenixMenuItem.More(more)
    }

    /** A readable name for the editor. */
    fun label(id: String): String = LABELS[id] ?: id.replace(Regex("([a-z])([A-Z])"), "$1 $2").replaceFirstChar { it.uppercase() }

    private val LABELS = mapOf(
        "Bookmark" to "Bookmark this page", "FindInPage" to "Find in page", "DesktopSite" to "Desktop site",
        "Extensions" to "Extensions", "Translate" to "Translate page", "SummarizePage" to "Summarize page",
        "MoveToNormalTabs" to "Move to normal tabs", "ReportBrokenSite" to "Report broken site", "Shortcut" to "Add to shortcuts",
        "AddToHomeScreen" to "Add to home screen", "TabGroup" to "Add to tab group", "SaveToCollection" to "Save to collection",
        "OpenInApp" to "Open in app", "SaveAsPdf" to "Save as PDF", "Print" to "Print", "KeelQuietTab" to "Off-history tab",
        "KeelReader" to "Add to Reader", "KeelAsk" to "Ask Keel about this page", "KeelTextView" to "Text view (PDFs)", "KeelLater" to "Save for later",
    )
}
