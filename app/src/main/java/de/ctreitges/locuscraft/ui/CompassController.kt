package de.ctreitges.locuscraft.ui

import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.ctreitges.locuscraft.compass.CompassTarget
import de.ctreitges.locuscraft.compass.TargetKind
import de.ctreitges.locuscraft.track.GeoPoint

/**
 * GPS-/Kompass-Bildschirm: ob er offen ist und welcher Punkt ausdrücklich als Ziel gewählt wurde („Richtung im
 * Kompass“ im Punkt-Bildschirm). Ohne gewählten Punkt bestimmt `CompassTargets.pick` das Ziel aus dem Rest der App.
 */
class CompassController {
    var isOpen by mutableStateOf(false)
        private set
    var point by mutableStateOf<CompassTarget?>(null)
        private set

    /** Öffnen; [point] = Ziel aus dem Punkt-Bildschirm, null = Ziel nach `CompassTargets.pick`. */
    fun open(point: CompassTarget? = null) {
        this.point = point
        isOpen = true
    }

    fun close() {
        isOpen = false
        point = null
    }

    /** Offen und gewählter Punkt überstehen Drehen und Prozessende. */
    fun saveState(out: Bundle) {
        out.putBoolean(KEY_OPEN, isOpen)
        point?.let {
            out.putDoubleArray(KEY_POINT, doubleArrayOf(it.point.lat, it.point.lon))
            out.putString(KEY_NAME, it.name)
        }
    }

    fun restoreState(saved: Bundle?) {
        if (saved == null) return
        isOpen = saved.getBoolean(KEY_OPEN)
        point = saved.getDoubleArray(KEY_POINT)?.takeIf { it.size == 2 }?.let {
            CompassTarget(GeoPoint(it[0], it[1]), saved.getString(KEY_NAME), TargetKind.POINT)
        }
    }

    private companion object {
        const val KEY_OPEN = "compass.open"
        const val KEY_POINT = "compass.point"
        const val KEY_NAME = "compass.name"
    }
}
