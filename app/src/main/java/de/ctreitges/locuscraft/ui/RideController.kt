package de.ctreitges.locuscraft.ui

import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Große Anzeige für unterwegs: ob sie offen ist. Übersteht Drehen und Prozessende (wie [CompassController]). */
class RideController {
    var isOpen by mutableStateOf(false)
        private set

    fun open() {
        isOpen = true
    }

    fun close() {
        isOpen = false
    }

    fun saveState(out: Bundle) = out.putBoolean(KEY_OPEN, isOpen)

    fun restoreState(saved: Bundle?) {
        isOpen = saved?.getBoolean(KEY_OPEN) ?: false
    }

    private companion object {
        const val KEY_OPEN = "ride.open"
    }
}
