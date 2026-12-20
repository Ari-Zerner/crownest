import com.arizerner.seafox.trail.GrantStore
import org.json.JSONObject

fun main() {
    var disk: String? = null
    fun store() = GrantStore({ disk }, { disk = it; true })
    var s = store()
    val k1 = "k".repeat(43); val k2 = "j".repeat(43)
    fun key(id: String, rev: Long, k: String, path: String = "/trip/") = JSONObject().put("grant", id).put("rev", rev).put("v", 1).put("type", "key")
        .put("origin", "https://share.example.com").put("path", path).put("data", JSONObject().put("k", k))
    fun sign(id: String, rev: Long, origin: String = "https://app.example.com", path: String = "/*") =
        JSONObject().put("grant", id).put("rev", rev).put("v", 1).put("type", "sign").put("origin", origin).put("path", path)
    fun gone(id: String, rev: Long) = JSONObject().put("grant", id).put("rev", rev).put("gone", true)
    fun refused(p: JSONObject) { val was = disk; check(runCatching { s.take(p) }.isFailure && disk == was) { p } }
    val page = "https://share.example.com/trip/"

    check(s.digest() == "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855" && s.key(page) == null)
    check(s.take(key("a", 5, k1)) == "saved" && s.key(page) == k1 && s.key("$page?x#y") == k1)
    for (u in listOf("https://share.example.com/trip", page + "x", "http://share.example.com/trip/", "https://share.example.com.evil.net/trip/",
        "https://evil.net/https://share.example.com/trip/", "https://share.example.com:444/trip/", "https://u@share.example.com/trip/")) check(s.key(u) == null) { u }
    // Only forward: an older or repeated command changes nothing, and a removal stays removed.
    check(s.take(key("a", 4, k2)) == "older" && s.take(key("a", 5, k2)) == "saved" && s.key(page) == k1)
    check(s.take(key("a", 6, k2)) == "saved" && s.key(page) == k2)
    check(s.take(gone("a", 7)) == "removed" && s.key(page) == null && s.take(key("a", 6, k2)) == "older" && s.key(page) == null && k2 !in disk!!)
    check(s.take(gone("never-seen", 9)) == "removed" && s.take(sign("never-seen", 8)) == "older")
    // Sign: the named grant, on its own origin and path only; never from a key grant.
    check(s.take(sign("app", 10)) == "saved" && s.take(sign("part", 11, "https://p.example.com", "/in/*")) == "saved" && s.take(key("b", 12, k1)) == "saved")
    check(s.maySign("app", "https://app.example.com/any/where?q") && !s.maySign("app", "https://p.example.com/in/") && !s.maySign("b", page) && !s.maySign("x", "https://app.example.com/"))
    check(s.maySign("part", "https://p.example.com/in/x") && !s.maySign("part", "https://p.example.com/out") && s.key("https://app.example.com/") == null)
    check(s.origins("sign") == listOf("https://app.example.com", "https://p.example.com") && s.origins("key") == listOf("https://share.example.com"))
    // A type or version from the future is kept, counted and never used.
    check(s.take(sign("new", 13).put("type", "dance").put("origin", 7)) == "kept for a newer Seafox" && s.take(sign("new2", 14, "https://q.example.com").put("v", 2)) == "kept for a newer Seafox")
    check(!s.maySign("new2", "https://q.example.com/") && "https://q.example.com" !in s.origins("sign"))
    val d = s.digest()
    s = store()   // after a restart
    check(s.digest() == d && s.key(page) == k1 && s.take(key("a", 6, k2)) == "older")
    refused(key("c", 20, "short")); refused(key("c", 20, k1, "/trip/*")); refused(key("../c", 20, k1)); refused(key("c", 0, k1))
    refused(sign("c", 20, "http://app.example.com")); refused(sign("c", 20, "https://app.example.com/x")); refused(sign("c", 20, "https://localhost")); refused(sign("c", 20, path = "x"))
    check(GrantStore.goodChallenge("a".repeat(22)) && !GrantStore.goodChallenge("a".repeat(21)) && !GrantStore.goodChallenge("a".repeat(22) + "\n") && !GrantStore.goodChallenge("a\n" + "a".repeat(22)))
    check(GrantStore.statement("https://o", "g", "c", 1, 2, "s") == "seafox-site-sign v1\nhttps://o\ng\nc\n1\n2\ns")
    println("GrantStore ok")
}
