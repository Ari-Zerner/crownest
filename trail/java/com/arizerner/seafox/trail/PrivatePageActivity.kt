package com.arizerner.seafox.trail

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle

/**
 * A private page link, seafox://p/ID (Ari, #browser 2026-12-18: "private links should look more like seafox:// than
 * seafox.arizerner.com/"), opens as a regular Seafox tab (Ari: "Private pages should open as regular tabs, not this
 * fullscreen browser blocker"): the tab loads https://seafox.arizerner.com/p/ID, whose stub Seafox's built-in extension
 * replaces with the copy on this phone (extension/background.js), so the page itself never comes from the internet.
 * No screen of its own: it hands the link over and closes.
 */
class PrivatePageActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        idOf(intent?.data)?.let { id ->
            startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://${TrailRules.HOST}/p/$id"))
                    .setPackage(packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        finish()
    }

    companion object {
        private val ID = Regex("[0-9a-f]{32}")

        fun idOf(u: Uri?): String? {
            if (u == null || u.scheme != "seafox" || u.host != "p") return null
            return u.pathSegments.singleOrNull()?.takeIf { ID.matches(it) }
        }
    }
}
