package com.arizerner.crownest.trail

import android.content.Context

/** The phone's own shortcut list (Settings → Address shortcuts); rules in [ShortcutRules]. */
object Shortcuts {
    private const val PREFS = "seafox_shortcuts"
    private const val KEY = "rules"

    fun text(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: ShortcutRules.DEFAULT

    fun save(context: Context, text: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, text).apply()
    }

    fun expand(context: Context, typed: String): String = ShortcutRules.expand(typed, ShortcutRules.parse(text(context)))
}
