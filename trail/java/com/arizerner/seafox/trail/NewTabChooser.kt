package com.arizerner.seafox.trail

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.withTimeoutOrNull
import org.mozilla.fenix.R

/**
 * Long press on the tab grid's + button: a small menu to open an off-history or a private tab (Ari, #browser 2026-12-19:
 * "Let's do it as long press on the + tab button instead, and also allow that to open private"). A plain tap is unchanged.
 */
@Composable
fun longPress(onLongPress: () -> Unit): Modifier {
    val haptics = LocalHapticFeedback.current
    // Watches the press before the button's own click handling (Initial pass); a long press is consumed, so no click follows.
    return Modifier.pointerInput(onLongPress) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var held = true
            withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                waitForUpOrCancellation(PointerEventPass.Initial)
                held = false
            }
            if (held) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onLongPress()
                do {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    e.changes.forEach { it.consume() }
                } while (e.changes.any { it.pressed })
            }
        }
    }
}

@Composable
fun NewTabChooser(expanded: Boolean, onDismiss: () -> Unit, onQuiet: () -> Unit, onPrivate: () -> Unit) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.keel_quiet_shortcut_long)) },
            onClick = { onDismiss(); QuietTabs.arm(); onQuiet() },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.keel_private_new)) },
            onClick = { onDismiss(); onPrivate() },
        )
    }
}
