import com.arizerner.seafox.trail.LoneTabGroups
import com.arizerner.seafox.trail.LoneTabGroups.Group

fun eq(a: Any?, b: Any?) = check(a == b) { "expected $b, got $a" }

fun main() {
    val now = 100_000_000L
    val fresh = now - 1000
    val old = now - LoneTabGroups.STALE_MS - 1
    // First snapshot after start: only a lone group that has sat a while goes.
    eq(LoneTabGroups.toUngroup(null, listOf(Group("a", 1, old), Group("b", 1, fresh), Group("c", 3, old)), now), listOf("a"))
    // Dropping to one tab ungroups at once, however new.
    eq(LoneTabGroups.toUngroup(mapOf("a" to 2, "b" to 5), listOf(Group("a", 1, fresh), Group("b", 4, fresh)), now), listOf("a"))
    // A group just made from one tab stays, so more tabs can be added.
    eq(LoneTabGroups.toUngroup(mapOf("x" to 2), listOf(Group("x", 2, old), Group("new", 1, old)), now), emptyList<String>())
    eq(LoneTabGroups.toUngroup(mapOf("new" to 1), listOf(Group("new", 1, old)), now), emptyList<String>())
    // Empty groups are Firefox's business.
    eq(LoneTabGroups.toUngroup(mapOf("e" to 2), listOf(Group("e", 0, old)), now), emptyList<String>())
    println("lone tab groups: ok")
}
