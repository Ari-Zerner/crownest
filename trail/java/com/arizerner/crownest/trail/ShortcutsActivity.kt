package com.arizerner.crownest.trail

import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.FrameLayout
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import org.mozilla.fenix.R

/** Settings → Address shortcuts: the list as plain text, one shortcut per line. */
class ShortcutsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (20 * resources.displayMetrics.density).toInt()
        val edit = EditText(this).apply {
            setText(Shortcuts.text(this@ShortcutsActivity))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            gravity = Gravity.TOP or Gravity.START
            minLines = 6
            typeface = android.graphics.Typeface.MONOSPACE
            textSize = 14f
        }
        val box = FrameLayout(this).apply { setPadding(pad, pad / 2, pad, 0); addView(edit) }
        AlertDialog.Builder(this)
            .setTitle(R.string.keel_shortcuts_title)
            .setView(box)
            .setPositiveButton(R.string.keel_shortcuts_save) { _, _ -> Shortcuts.save(this, edit.text.toString()); finish() }
            .setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }
}
