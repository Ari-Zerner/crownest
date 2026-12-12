package com.arizerner.crownest.trail

import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.mozilla.fenix.R

/** "Connect CrowNest to Keel?": opened by Keel's pairing link. Any page can open it, so nothing happens without a tap. */
class PairActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val code = intent.getStringExtra(CODE)?.takeIf { TrailRules.pairingCode("crownest://pair?code=$it") != null }
            ?: TrailRules.pairingCode(intent.dataString.orEmpty())
            ?: return finish()
        AlertDialog.Builder(this)
            .setTitle(R.string.keel_pair_title)
            .setMessage(R.string.keel_pair_message)
            .setPositiveButton(R.string.keel_pair_connect) { _, _ -> connect(code) }
            .setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun connect(code: String) {
        val wait = AlertDialog.Builder(this).setMessage(R.string.keel_pair_wait).setCancelable(false).show()
        lifecycleScope.launch {
            val ok = Trail.get(applicationContext).pair(code)
            wait.dismiss()
            AlertDialog.Builder(this@PairActivity)
                .setMessage(if (ok) R.string.keel_pair_done else R.string.keel_pair_failed)
                .setPositiveButton(android.R.string.ok) { _, _ -> finish() }
                .setOnCancelListener { finish() }
                .show()
        }
    }

    companion object {
        const val CODE = "code"
    }
}
