package com.arizerner.seafox.trail

/**
 * How tall the Keel panel is (Ari, #apps 2026-12-19: "In-page edit panel needs better height management, it's clipping off
 * screen and bouncing around when my input wraps"). Plain numbers in pixels, so it can be tested off the phone.
 * The panel sits on the keyboard (or the navigation bar) and is never taller than the room above it, so it can't clip;
 * its height depends only on the screen and the keyboard, never on what's typed, so a wrapping input takes its lines
 * from the message list and the panel's edges stay put.
 */
object PanelLayout {
    /** [screen] window height; [top] status bar; [bottom] the keyboard (0 when it is down); [gap] room kept above. */
    fun height(screen: Int, top: Int, bottom: Int, share: Double, gap: Int): Int {
        val room = screen - top - bottom - gap
        return maxOf(0, minOf((screen * share).toInt(), room))
    }
}
