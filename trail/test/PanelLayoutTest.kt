import com.arizerner.seafox.trail.PanelLayout

fun same(got: Any?, want: Any?) = check(got == want) { "got $got, wanted $want" }

fun main() {
    val h = PanelLayout::height
    // Portrait, keyboard closed: half the screen.
    same(h(2400, 100, 60, 0.5, 40), 1200)
    // Portrait, keyboard open: still half if it fits above the keyboard...
    same(h(2400, 100, 1000, 0.5, 40), 1200)
    // ...and only the room above it if not (big keyboard): never off the top of the screen.
    same(h(2400, 100, 1200, 0.5, 40), 1060)
    // Landscape with the keyboard: a short strip, still fully on screen.
    same(h(1080, 80, 700, 0.5, 40), 260)
    // Pathological: no room at all gives 0, not a negative size.
    same(h(500, 100, 600, 0.5, 40), 0)
    // The height never depends on the text being typed: same inputs, same answer.
    same(h(2400, 100, 1000, 0.5, 40), h(2400, 100, 1000, 0.5, 40))
    println("panel layout tests passed")
}
