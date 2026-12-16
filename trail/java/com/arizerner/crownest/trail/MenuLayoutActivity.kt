package com.arizerner.crownest.trail

import android.annotation.SuppressLint
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.arizerner.crownest.trail.MenuOrder.Entry
import com.arizerner.crownest.trail.MenuOrder.Place
import org.mozilla.fenix.R

/**
 * Settings → Menu items: the menu's tools under three headings (In the menu, Under More, Hidden); drag an item by its handle
 * to move it, within a heading or to another (Ari, #browser: "visual drag between positions/sections rather than toggles and
 * arrows please").
 */
class MenuLayoutActivity : AppCompatActivity() {
    /** A heading (place set, id null) or an item. */
    private class Row(val id: String?, val place: Place?)

    private val rows = mutableListOf<Row>()
    private lateinit var touch: ItemTouchHelper

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MenuLayout.init(this)
        org.mozilla.fenix.components.menu.configuration.BrowserMenuConfiguration.allSections()   // records today's tools
        val entries = MenuLayout.entries(this)
        for (p in Place.values()) {
            rows.add(Row(null, p))
            entries.filter { it.place == p }.forEach { rows.add(Row(it.id, null)) }
        }
        val list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MenuLayoutActivity)
            adapter = Adapter()
            setPadding(0, dp(4), 0, dp(4))
        }
        touch = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {
            override fun getMovementFlags(rv: RecyclerView, vh: RecyclerView.ViewHolder) =
                if (rows[vh.bindingAdapterPosition].id == null) 0 else super.getMovementFlags(rv, vh)

            override fun onMove(rv: RecyclerView, from: RecyclerView.ViewHolder, to: RecyclerView.ViewHolder): Boolean {
                val a = from.bindingAdapterPosition; val b = to.bindingAdapterPosition
                if (b == 0) return false   // "In the menu" always heads the list
                rows.add(b, rows.removeAt(a))
                rv.adapter?.notifyItemMoved(a, b)
                return true
            }

            override fun onSelectedChanged(vh: RecyclerView.ViewHolder?, state: Int) {
                super.onSelectedChanged(vh, state)
                if (state == ItemTouchHelper.ACTION_STATE_DRAG) {
                    vh?.itemView?.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    vh?.itemView?.elevation = dp(6).toFloat()
                }
            }

            override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
                super.clearView(rv, vh)
                vh.itemView.elevation = 0f
                rv.post { rv.adapter?.notifyItemRangeChanged(0, rows.size) }   // dim what's now hidden
            }

            override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) = Unit
            override fun isLongPressDragEnabled() = true
        })
        touch.attachToRecyclerView(list)
        AlertDialog.Builder(this)
            .setTitle(R.string.keel_menu_title)
            .setView(list)
            .setPositiveButton(R.string.keel_shortcuts_save) { _, _ -> MenuLayout.save(this, current()); finish() }
            .setNeutralButton(R.string.keel_menu_reset) { _, _ -> MenuLayout.reset(this); finish() }
            .setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun placeAt(position: Int): Place = rows.subList(0, position + 1).last { it.id == null }.place!!

    /** Each item takes the place of the heading above it. */
    private fun current(): List<Entry> {
        var place = Place.MENU
        return rows.mapNotNull { r -> if (r.id == null) { place = r.place!!; null } else Entry(r.id, place) }
    }

    private fun heading(p: Place) = getString(
        when (p) { Place.MENU -> R.string.keel_menu_in_menu; Place.MORE -> R.string.keel_menu_in_more; Place.HIDDEN -> R.string.keel_menu_hidden }
    )

    private inner class Holder(v: View) : RecyclerView.ViewHolder(v)

    private inner class Adapter : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = rows.size
        override fun getItemViewType(position: Int) = if (rows[position].id == null) 0 else 1

        @SuppressLint("ClickableViewAccessibility")
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            if (viewType == 0) {
                return Holder(TextView(parent.context).apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    alpha = 0.7f
                    setPadding(dp(24), dp(14), dp(24), dp(4))
                    layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                })
            }
            val row = LinearLayout(parent.context).apply {
                gravity = Gravity.CENTER_VERTICAL
                val bg = TypedValue().also { context.theme.resolveAttribute(android.R.attr.colorBackground, it, true) }
                setBackgroundColor(bg.data)   // opaque while it's lifted and dragged over other rows
                setPadding(dp(24), dp(10), dp(12), dp(10))
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            row.addView(TextView(parent.context).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(parent.context).apply {
                text = "≡"; setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f); alpha = 0.6f; setPadding(dp(16), 0, dp(8), 0)
                contentDescription = "Drag to move"
            })
            val holder = Holder(row)
            row.getChildAt(1).setOnTouchListener { _, e ->
                if (e.actionMasked == MotionEvent.ACTION_DOWN) touch.startDrag(holder)
                false
            }
            return holder
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val r = rows[position]
            if (r.id == null) {
                (holder.itemView as TextView).text = heading(r.place!!).uppercase()
            } else {
                ((holder.itemView as LinearLayout).getChildAt(0) as TextView).text = MenuLayout.label(r.id)
                holder.itemView.alpha = if (placeAt(position) == Place.HIDDEN) 0.45f else 1f
            }
        }
    }
}
