import com.arizerner.crownest.trail.ShortcutRules

fun eq(got: Any?, want: Any?) = check(got == want) { "got $got, wanted $want" }

fun main() {
    val r = ShortcutRules.parse(ShortcutRules.DEFAULT + "w en.wikipedia.org/w/index.php?search=%s  # wiki\n\nbad\n")
    eq(r.size, 2)
    eq(ShortcutRules.parse("f example.com/#top").single().target, "https://example.com/#top")
    val x = { t: String -> ShortcutRules.expand(t, r) }
    eq(x("az"), "https://arizerner.com/")
    eq(x("Az"), "https://arizerner.com/")
    eq(x(" az "), "https://arizerner.com/")
    eq(x("az/"), "https://arizerner.com/")
    eq(x("az/blog/post?x=1"), "https://arizerner.com/blog/post?x=1")
    eq(x("aztec"), "aztec")
    eq(x("app.az/ceili"), "https://app.arizerner.com/ceili")
    eq(x("App.az"), "https://App.arizerner.com/")
    eq(x("finances.az"), "https://finances.arizerner.com/")
    eq(x("a.b.az/x?y"), "https://a.b.arizerner.com/x?y")
    eq(x("google.azz"), "google.azz")
    eq(x("my az/x"), "my az/x")
    eq(x("az cats"), "az cats")
    eq(x("w cats & dogs"), "https://en.wikipedia.org/w/index.php?search=cats%20%26%20dogs")
    eq(x("w"), "w")
    eq(x("https://example.com/"), "https://example.com/")
    eq(ShortcutRules.expand("az", ShortcutRules.parse("az https://arizerner.com/")), "https://arizerner.com/")
    println("shortcut rules: ok")
}
