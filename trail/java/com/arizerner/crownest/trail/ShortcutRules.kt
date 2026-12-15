package com.arizerner.crownest.trail

import java.net.URLEncoder

/**
 * Address shortcuts (Ari, #browser 7315: "az(/|$) expand to arizerner.com/ ... make a general way to do shortcuts").
 * One per line, "KEY TARGET"; # starts a comment. Typing KEY opens TARGET/, and KEY/rest opens TARGET/rest.
 * sub.KEY/rest opens sub.TARGET/rest when TARGET is just a host.
 * A TARGET with %s is a search: "KEY words" opens it with the words filled in.
 * A TARGET without a scheme gets https://. Keys ignore case, since phone keyboards capitalise the first letter.
 */
object ShortcutRules {
    const val DEFAULT = "# One shortcut per line: what you type, then where it goes.\n" +
        "# \"az\" opens arizerner.com/, \"az/x\" opens arizerner.com/x, \"app.az/x\" opens app.arizerner.com/x.\n" +
        "# With %s it searches: \"w cats\" with  w en.wikipedia.org/w/index.php?search=%s\n" +
        "az arizerner.com\n"

    data class Rule(val key: String, val target: String)

    fun parse(text: String): List<Rule> = text.lineSequence()
        .map { it.replace(Regex("(^|\\s)#.*"), "").trim() }
        .mapNotNull { line ->
            val parts = line.split(Regex("\\s+"), limit = 2)
            if (parts.size == 2 && parts[0].isNotEmpty() && parts[1].isNotEmpty()) Rule(parts[0].lowercase(), withScheme(parts[1].trim())) else null
        }.toList()

    private fun withScheme(target: String) = if (target.contains("://")) target else "https://$target"

    /** What to open for [typed], or [typed] itself when no shortcut matches. */
    fun expand(typed: String, rules: List<Rule>): String {
        val t = typed.trim()
        val lower = t.lowercase()
        for (r in rules) {
            if (r.target.contains("%s")) {
                if (lower.startsWith(r.key + " ") && t.length > r.key.length + 1) {
                    val q = URLEncoder.encode(t.substring(r.key.length + 1).trim(), "UTF-8").replace("+", "%20")
                    return r.target.replace("%s", q)
                }
            } else {
                val host = lower.substringBefore('/')
                val rest = t.substring(host.length)
                if (host == r.key) return r.target.trimEnd('/') + rest.ifEmpty { "/" }
                // sub.KEY opens sub.TARGET (Ari, #browser 7326: "app.az/ceili should also work"), for targets that are just a host.
                val bare = r.target.substringAfter("://").trimEnd('/')
                if (host.endsWith("." + r.key) && !bare.contains('/') && !host.contains(' ')) {
                    val sub = t.substring(0, host.length - r.key.length)
                    return r.target.substringBefore("://") + "://" + sub + bare + rest.ifEmpty { "/" }
                }
            }
        }
        return typed
    }
}
