import com.arizerner.seafox.trail.TrailRules

fun same(got: Any?, want: Any?) = check(got == want) { "got $got, wanted $want" }

fun main() {
    same(TrailRules.privateLink("https://seafox.arizerner.com/p/1bd25672ddff482df8969f1a2ef8cdf5"), "seafox://p/1bd25672ddff482df8969f1a2ef8cdf5")
    same(TrailRules.privateLink("https://crownest.arizerner.com/p/1bd25672ddff482df8969f1a2ef8cdf5"), "seafox://p/1bd25672ddff482df8969f1a2ef8cdf5")
    same(TrailRules.privateLink("https://seafox.arizerner.com/p/1bd25672ddff482df8969f1a2ef8cdf5?x"), null)
    same(TrailRules.privateLink("https://evil.com/p/1bd25672ddff482df8969f1a2ef8cdf5"), null)
    same(TrailRules.privateLink("https://seafox.arizerner.com/pair"), null)
    val r = TrailRules
    // Private tabs never leave the phone, whatever the address.
    for (u in listOf("https://example.com/", "http://example.com/?q=1", "https://example.com/a#b")) {
        same(r.share(u, private = true), null)
        same(r.share(u, private = false), u)
    }
    for (u in listOf("about:home", "file:///sdcard/a.pdf", "moz-extension://x/y", "javascript:alert(1)", "data:text/html,hi", "content://x", "",
        "https://", "https://me:pw@example.com/", "https://crownest.arizerner.com/pair#abc", "https://seafox.arizerner.com/p/abc", "https://e.com/" + "x".repeat(5000))) same(r.share(u, false), null)
    same(r.share("https://e.com/cb?code=123&state=9&page=2#access_token=zzz", false), "https://e.com/cb?page=2")
    same(r.share("https://e.com/reset?Token=abc", false), "https://e.com/reset")
    same(r.share("https://e.com/s?q=cats&hl=en#results", false), "https://e.com/s?q=cats&hl=en#results")
    same(r.share("https://e.com/#id_token", false), "https://e.com/")
    same(r.share("https://e.com/?id_token=1&PHPSESSID=2&apikey=3&X-Sig=4&otp=5", false), "https://e.com/")
    same(r.share("https://e.com/?zipcode=94704&author=b&keywords=c&side=d", false), "https://e.com/?zipcode=94704&author=b&keywords=c&side=d")
    val code = "A".repeat(32)
    same(r.pairingCode("https://crownest.arizerner.com/pair#$code"), code)
    same(r.pairingCode("seafox://pair?code=$code"), code)
    same(r.pairingCode("https://seafox.arizerner.com/pair#$code"), code)
    same(r.pairingCode("crownest://pair?code=$code"), code)
    for (u in listOf("https://evil.com/pair#$code", "https://crownest.arizerner.com/pair", "https://crownest.arizerner.com/pair#short", "http://crownest.arizerner.com/pair#$code")) same(r.pairingCode(u), null)
    println("trail rules: ok")
}
