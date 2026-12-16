package com.arizerner.crownest.trail

import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.arizerner.crownest.trail.MenuOrder.Entry
import com.arizerner.crownest.trail.MenuOrder.Place
import org.mozilla.fenix.R

/** Settings → Menu items: each of the menu's tools in the menu, under More or hidden, moved up and down. */
class MenuLayoutActivity : AppCompatActivity() {
    private lateinit var list: LinearLayout
    private var entries = mutableListOf<Entry>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        entries = MenuLayout.entries(this).toMutableList()
        if (entries.isEmpty()) {   // the menu hasn't been built since Seafox started
            AlertDialog.Builder(this).setMessage(R.string.keel_menu_open_first).setPositiveButton(android.R.string.ok) { _, _ -> finish() }
                .setOnCancelListener { finish() }.show()
            return
        }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(4), dp(8), 0) }
        render()
        AlertDialog.Builder(this)
            .setTitle(R.string.keel_menu_title)
            .setView(ScrollView(this).apply { addView(list) })
            .setPositiveButton(R.string.keel_shortcuts_save) { _, _ -> MenuLayout.save(this, entries); finish() }
            .setNeutralButton(R.string.keel_menu_reset) { _, _ -> MenuLayout.reset(this); finish() }
            .setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    private fun placeName(p: Place) = getString(
        when (p) { Place.MENU -> R.string.keel_menu_in_menu; Place.MORE -> R.string.keel_menu_in_more; Place.HIDDEN -> R.string.keel_menu_hidden }
    )

    private fun small(text: String, onClick: () -> Unit) = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
        this.text = text; minWidth = 0; minimumWidth = 0; setPadding(dp(10), 0, dp(10), 0); setOnClickListener { onClick() }
    }

    private fun render() {
        list.removeAllViews()
        entries.forEachIndexed { i, e ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(TextView(this).apply {
                text = MenuLayout.label(e.id)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                alpha = if (e.place == Place.HIDDEN) 0.5f else 1f
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(small(placeName(e.place)) {
                entries[i] = e.copy(place = Place.values()[(e.place.ordinal + 1) % Place.values().size]); render()
            })
            row.addView(small("↑") { if (i > 0) { entries.add(i - 1, entries.removeAt(i)); render() } })
            row.addView(small("↓") { if (i < entries.lastIndex) { entries.add(i + 1, entries.removeAt(i)); render() } })
            list.addView(row)
        }
    }
}
