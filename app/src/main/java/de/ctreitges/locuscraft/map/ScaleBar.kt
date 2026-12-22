package de.ctreitges.locuscraft.map

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

/**
 * Maßstabsbalken: [meters] sind auf der Karte [lengthPx] Bildpunkte lang. Reine Rechnung für beide Kartenmotoren, damit
 * der Balken auf beiden Karten gleich aussieht; die Meter je Bildpunkt meldet [MapEngine.onMetersPerPixelChanged].
 */
data class ScaleBar(val meters: Int, val lengthPx: Double) {
    /** Beschriftung, z. B. „200 m“ oder „5 km“. */
    val label: String get() = if (meters < 1_000) "$meters m" else "${meters / 1_000} km"

    companion object {
        /**
         * Runde Längen. Unter 50 m, weil die größte Zoomstufe ([MapZoom.MAX]) in 120 dp nur rund 11 m zeigt; über
         * 500 km ändert sich der Maßstab der Web-Mercator-Karte innerhalb des Bildes zu stark, dann kein Balken.
         */
        private val STEPS = intArrayOf(
            5, 10, 20, 50, 100, 200, 500, 1_000, 2_000, 5_000, 10_000, 20_000, 50_000, 100_000, 200_000, 500_000,
        )

        /** Längster runder Balken, der in [maxLengthPx] passt; null = kein sinnvoller Balken (Weltansicht, kein Maßstab). */
        fun of(metersPerPixel: Double, maxLengthPx: Double): ScaleBar? {
            if (!(metersPerPixel > 0.0) || !(maxLengthPx > 0.0)) return null // auch NaN
            val maxMeters = metersPerPixel * maxLengthPx
            if (maxMeters >= 2 * STEPS.last()) return null
            val meters = STEPS.lastOrNull { it <= maxMeters } ?: return null
            return ScaleBar(meters, meters / metersPerPixel)
        }
    }
}

/** Meter je Bildpunkt der Web-Mercator-Karte. */
object MapScale {
    /** Erdumfang am Äquator, mit dem Web-Mercator rechnet (WGS 84, Halbachse 6 378 137 m). */
    private const val EARTH_CIRCUMFERENCE_M = 2 * PI * 6_378_137.0

    /** Bei der Breite [lat], wenn die ganze Welt [worldPx] Bildpunkte breit ist. */
    fun metersPerPixel(lat: Double, worldPx: Double): Double = EARTH_CIRCUMFERENCE_M * cos(lat * PI / 180.0) / worldPx
}

/** Meldet Meter je Bildpunkt weiter, aber nur spürbare Änderungen: Beim Verschieben ändern sie sich sonst je Bild um Millionstel. */
internal class ScaleReporter(private val listener: (Double) -> Unit) {
    private var last = 0.0

    fun report(metersPerPixel: Double) {
        if (last != 0.0 && abs(metersPerPixel / last - 1) < MIN_CHANGE) return
        last = metersPerPixel
        listener(metersPerPixel)
    }

    private companion object {
        const val MIN_CHANGE = 0.002 // 0,2 %: am 120-dp-Balken unter einem Bildpunkt
    }
}
