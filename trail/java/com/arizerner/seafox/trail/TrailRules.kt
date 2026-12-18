package com.arizerner.seafox.trail

/** What may leave the phone. Plain Kotlin, so CI tests it (trail/test/RulesTest.kt) before every build. */
object TrailRules {
    const val HOST = "seafox.arizerner.com"   // Keel's hub (Ari, #browser 2026-12-18: "Make sure crownest is replaced with seafox everywhere")
    const val OLD_HOST = "crownest.arizerner.com"   // the same hub, its earlier name
    private const val MAX_URL = 4000
    private val CODE = Regex("[A-Za-z0-9_-]{22,64}")
    private val SECRET =
        Regex(
            "token|secret|passw|signature|credential|saml|jwt|sess|api_?key|" +
                "(^|[_.-])(pwd|auth|otp|code|key|sig|sid|ticket|reset|magic|nonce|state|assertion|hash)([_.-]|$)",
            RegexOption.IGNORE_CASE,
        )

    /** The address to share, or null if this page must stay on the phone. Every tab and visit goes through here. */
    fun share(url: String, private: Boolean): String? {
        if (private || url.length > MAX_URL) return null
        val rest =
            when {
                url.startsWith("https://", ignoreCase = true) -> url.substring(8)
                url.startsWith("http://", ignoreCase = true) -> url.substring(7)
                else -> return null
            }
        val host = rest.takeWhile { it !in "/?#" }
        if (host.isEmpty() || '@' in host || host.equals(HOST, ignoreCase = true) || host.equals(OLD_HOST, ignoreCase = true)) return null
        return scrub(url)
    }

    private val PRIVATE_PAGE = Regex("https://(seafox|crownest)\\.arizerner\\.com/p/([0-9a-f]{32})", RegexOption.IGNORE_CASE)

    /**
     * A private page's own link, seafox://p/ID, for a tab at https://seafox.arizerner.com/p/ID (where Seafox shows the phone's
     * copy); null for any other address. The address bar, Copy and Share show it (Ari, #browser 2026-12-18: "Why can't the
     * address be the seafox:// link?"); the engine itself only loads https.
     */
    fun privateLink(url: String): String? = PRIVATE_PAGE.matchEntire(url)?.let { "seafox://p/" + it.groupValues[2].lowercase() }

    /** Drops address parameters that look like sign-in secrets, and fragments that carry any. */
    private fun scrub(url: String): String {
        val fragment = url.substringAfter('#', "")
        val noFragment = url.substringBefore('#')
        val base = noFragment.substringBefore('?')
        val kept = noFragment.substringAfter('?', "").split('&').filter { it.isNotEmpty() && !SECRET.containsMatchIn(it.substringBefore('=')) }
        val query = if (kept.isEmpty()) "" else "?" + kept.joinToString("&")
        val tail = if (fragment.isEmpty() || '=' in fragment || SECRET.containsMatchIn(fragment)) "" else "#$fragment"
        return base + query + tail
    }

    /** The pairing code in https://seafox.arizerner.com/pair#CODE (or the old crownest host) or seafox://pair?code=CODE (older: crownest://pair?code=CODE). */
    fun pairingCode(url: String): String? {
        val code =
            when {
                url.startsWith("https://$HOST/pair#") || url.startsWith("https://$OLD_HOST/pair#") -> url.substringAfter('#')
                url.startsWith("seafox://pair?code=") || url.startsWith("crownest://pair?code=") -> url.substringAfter("code=")
                else -> return null
            }
        return code.takeIf { CODE.matches(it) }
    }
}
