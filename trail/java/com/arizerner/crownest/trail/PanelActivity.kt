package com.arizerner.crownest.trail

import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.text.format.DateUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import mozilla.components.browser.state.selector.findTab
import org.mozilla.fenix.ext.components

/**
 * The Keel panel: a chat with Keel about the page underneath, sliding up over the lower part of the screen, so the page stays
 * in view while Keel changes it (Ari, #browser: "I want these as part of the browser experience", tapped "Keel panel").
 * Messages go through Seafox's signed link to the box ([Trail.say]); Keel's answers come back signed ([PageCommand]).
 */
class PanelActivity : AppCompatActivity() {
    private lateinit var list: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var tabId: String
    private var dark = false
    private val url get() = components.core.store.state.findTab(tabId)?.content?.url.orEmpty()
    private val site get() = PanelChat.site(url)   // the conversation shown: this site's only
    private val ownApp by lazy {
        val host = android.net.Uri.parse(url).host.orEmpty()
        host == "arizerner.com" || host.endsWith(".arizerner.com")
    }
    private val refresh: () -> Unit = { render() }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        supportRequestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        super.onCreate(savedInstanceState)
        tabId = intent.getStringExtra(EXTRA_TAB) ?: return finish()
        dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val bg = if (dark) 0xFF142021.toInt() else 0xFFF4FAF9.toInt()
        val fg = if (dark) 0xFFDDE6E4.toInt() else 0xFF1D2424.toInt()

        window.setLayout(MATCH_PARENT, (resources.displayMetrics.heightPixels * HEIGHT).toInt())
        window.setGravity(Gravity.BOTTOM)
        window.setBackgroundDrawableResource(android.R.color.transparent)
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        setFinishOnTouchOutside(true)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(bg); cornerRadii = FloatArray(8) { if (it < 4) dp(18).toFloat() else 0f } }
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        val title = components.core.store.state.findTab(tabId)?.content?.title.orEmpty()
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(TextView(this).apply {
            text = if (title.isBlank()) "Keel" else "Keel · $title"
            setTextColor(fg); setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f); maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        head.addView(ImageButton(this).apply {
            setImageResource(mozilla.components.ui.icons.R.drawable.mozac_ic_cross_24)
            setColorFilter(fg); background = null; contentDescription = getString(android.R.string.cancel)
            setOnClickListener { finish() }
        })
        root.addView(head)

        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll = ScrollView(this).apply { addView(list); isFillViewport = true }
        root.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        val input = EditText(this).apply {
            hint = "Ask Keel about this page"
            setTextColor(fg); setHintTextColor(fg and 0x00FFFFFF or 0x88000000.toInt())
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            maxLines = 5
            imeOptions = EditorInfo.IME_ACTION_SEND
            background = GradientDrawable().apply { setColor(if (dark) 0xFF1F2E2F.toInt() else Color.WHITE); cornerRadius = dp(20).toFloat() }
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        val send = ImageButton(this).apply {
            setImageResource(mozilla.components.ui.icons.R.drawable.mozac_ic_forward_24)
            setColorFilter(ACCENT); background = null; contentDescription = "Send"
        }
        fun go() {
            val text = input.text.toString().trim()
            if (text.isEmpty()) return
            input.setText("")
            PanelChat.said(this, tabId, text, components.core.store.state.findTab(tabId)?.content?.title.orEmpty(), url)
        }
        send.setOnClickListener { go() }
        input.setOnEditorActionListener { _, a, _ -> if (a == EditorInfo.IME_ACTION_SEND) { go(); true } else false }
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(8), 0, 0) }
        bar.addView(input, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        bar.addView(send)
        root.addView(bar)
        setContentView(root)
        render()
    }

    override fun onStart() {
        super.onStart()
        PanelChat.listen(refresh)
        Trail.get(this).panelOpen = true
        render()
    }

    override fun onStop() {
        PanelChat.unlisten(refresh)
        Trail.get(this).panelOpen = false
        super.onStop()
    }

    private fun render() {
        if (!::list.isInitialized) return
        list.removeAllViews()
        val lines = PanelChat.lines(this, site).takeLast(SHOWN)
        if (lines.isEmpty()) list.addView(note(
            if (ownApp) "Tell Keel how this app should be different. The session that owns it makes the change."
            else "Ask about this page, or ask Keel to change it: bigger text, hide the clutter, summarise it, add it to your tasks."
        ))
        for (l in lines) list.addView(bubble(l))
        if (PanelChat.waiting(site)) list.addView(note("Keel is working…"))
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun note(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(if (dark) 0xFF8FA3A0.toInt() else 0xFF5D6B6B.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setPadding(dp(4), dp(10), dp(4), dp(4))
    }

    private fun bubble(l: PanelChat.Line): LinearLayout {
        val mine = l.who == "ari"
        val box = LinearLayout(this).apply { gravity = if (mine) Gravity.END else Gravity.START; setPadding(0, dp(4), 0, dp(4)) }
        box.addView(TextView(this).apply {
            text = l.text
            setTextIsSelectable(true)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(if (mine) Color.WHITE else if (dark) 0xFFDDE6E4.toInt() else 0xFF1D2424.toInt())
            background = GradientDrawable().apply {
                setColor(if (mine) ACCENT else if (dark) 0xFF1F2E2F.toInt() else 0xFFE1EFEC.toInt()); cornerRadius = dp(16).toFloat()
            }
            setPadding(dp(12), dp(8), dp(12), dp(8))
            maxWidth = (resources.displayMetrics.widthPixels * 0.8).toInt()
            contentDescription = (if (mine) "You" else "Keel") + ", " + DateUtils.getRelativeTimeSpanString(l.t) + ": " + l.text
        })
        return box
    }

    companion object {
        const val EXTRA_TAB = "tab"
        private const val HEIGHT = 0.5
        private const val SHOWN = 80
        private const val ACCENT = 0xFF0F6E66.toInt()
    }
}
