package de.ctreitges.locuscraft.ui

import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import java.util.WeakHashMap

/** Wie viele Stellen dieselbe Ansicht gerade wach halten; nur im Haupt-Thread benutzt. */
private val holders = WeakHashMap<View, Int>()

/**
 * Bildschirm bleibt an, solange dieser Baustein zu sehen ist. Navigation und Aufzeichnung können ihn zugleich brauchen:
 * Aus geht der Schalter erst, wenn beide fertig sind.
 */
@Composable
fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        holders[view] = (holders[view] ?: 0) + 1
        view.keepScreenOn = true
        onDispose {
            val left = (holders[view] ?: 1) - 1
            if (left == 0) holders.remove(view) else holders[view] = left
            view.keepScreenOn = left > 0
        }
    }
}
