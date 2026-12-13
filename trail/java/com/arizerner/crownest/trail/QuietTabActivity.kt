package com.arizerner.crownest.trail

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import org.mozilla.fenix.IntentReceiverActivity
import org.mozilla.fenix.shortcut.NewTabShortcutIntentProcessor

/** The "Off-history tab" home-screen shortcut: marks the next tab opened, then opens a new tab as the "New tab" shortcut does. */
class QuietTabActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        QuietTabs.arm()
        startActivity(
            Intent(this, IntentReceiverActivity::class.java)
                .setAction(NewTabShortcutIntentProcessor.ACTION_OPEN_TAB)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        finish()
    }
}
