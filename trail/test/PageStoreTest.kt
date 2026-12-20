import com.arizerner.seafox.trail.PageStore
import java.nio.file.Files
import org.json.JSONObject

fun main() {
    val dir = Files.createTempDirectory("pages").toFile()
    val s = PageStore(dir)
    val id = "a".repeat(32)
    val one = "1".repeat(16)
    val two = "2".repeat(16)
    fun doc() = JSONObject().put("doc", id).put("title", "T").put("made", 5L)
    fun part(set: String, n: Int, html: String) = doc().put("set", set).put("part", n).put("parts", 3).put("html", html)
    fun whole(): String? = s.get(id)?.let { p ->
        if (p.has("html")) p.getString("html") else (0 until p.getInt("parts")).joinToString("") { s.part(id, p.getString("set"), it)!!.getString("html") }
    }
    fun refused(p: JSONObject) = check(runCatching { s.take(p) }.isFailure)

    check(s.get(id) == null)
    check(s.take(doc().put("html", "short")) == "saved" && whole() == "short")
    // Parts in any order, one of them twice: the old page shows until the last arrives.
    check(s.take(part(one, 2, "c")) == "part" && s.take(part(one, 0, "a")) == "part" && s.take(part(one, 0, "a")) == "part")
    check(whole() == "short")
    check(s.take(part(one, 1, "b")) == "saved" && whole() == "abc")
    // Replaced in place: no leftovers.
    s.take(part(two, 0, "x")); s.take(part(two, 1, "y"))
    check(whole() == "abc")
    s.take(part(two, 2, "z"))
    check(whole() == "xyz" && dir.list()!!.size == 4)
    refused(part("../../evil", 0, "x"))
    refused(part(one, 3, "x"))
    refused(part(one, 0, "x".repeat(400_001)))
    refused(doc().put("doc", "../x").put("html", "x"))
    check(s.part(id, "../$two", 0) == null && s.get("../$id") == null)
    check(s.take(doc().put("gone", true)) == "removed" && s.get(id) == null && dir.list()!!.isEmpty())
    println("PageStore ok")
}
