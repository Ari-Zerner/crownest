import com.arizerner.crownest.trail.MenuOrder
import com.arizerner.crownest.trail.MenuOrder.Entry
import com.arizerner.crownest.trail.MenuOrder.Place

fun eq(a: Any?, b: Any?) = check(a == b) { "expected $b, got $a" }

fun main() {
    val d = listOf(Entry("Bookmark", Place.MENU), Entry("FindInPage", Place.MENU), Entry("Print", Place.MORE), Entry("KeelAsk", Place.MORE))
    eq(MenuOrder.merge(d, emptyList()), d)
    val saved = MenuOrder.parse("KeelAsk menu\nBookmark hidden\n\nGone menu\nbroken\nPrint sideways\nFindInPage more\nKeelAsk more")
    eq(saved, listOf(Entry("KeelAsk", Place.MENU), Entry("Bookmark", Place.HIDDEN), Entry("Gone", Place.MENU), Entry("FindInPage", Place.MORE)))
    eq(MenuOrder.merge(d, saved), listOf(Entry("KeelAsk", Place.MENU), Entry("Bookmark", Place.HIDDEN), Entry("FindInPage", Place.MORE), Entry("Print", Place.MORE)))
    eq(MenuOrder.parse(MenuOrder.format(d)), d)
    println("menu order: ok")
}
