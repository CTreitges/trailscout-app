package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.track.GeoPoint
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Teil der Kartenansicht in Bildpunkten, gemessen von ihrer linken oberen Ecke. */
data class MapArea(val left: Int, val top: Int, val right: Int, val bottom: Int)

/** Mitte und Zoom (in den Stufen des Kartenmotors) für [LineFit.view]. */
data class FittedView(val center: GeoPoint, val zoom: Double)

/**
 * Ansicht, bei der eine Linie ganz in einem Teil der Karte liegt, auch bei gedrehter Karte und wenn dieser Teil nicht
 * mittig sitzt. Beide Kartenmotoren rechnen damit; sie unterscheiden sich nur in Weltgröße und Zoomstufen.
 */
object LineFit {
    /**
     * @param area wo die Linie liegen soll, in einer Ansicht von [width] × [height]
     * @param bearing Drehung der Karte in Grad; diese Himmelsrichtung ist oben
     * @param worldPx Kantenlänge der Welt in Bildpunkten bei Zoom 0
     * @param zooms erlaubte Stufen; reicht die kleinste nicht, ragt die Linie hinaus
     * @param wholeSteps nur ganze Stufen (Mapsforge)
     */
    fun view(
        points: List<GeoPoint>,
        area: MapArea,
        width: Int,
        height: Int,
        bearing: Double,
        worldPx: Double,
        zooms: ClosedFloatingPointRange<Double>,
        wholeSteps: Boolean = false,
    ): FittedView {
        val turn = bearing * PI / 180.0
        val (c, s) = cos(turn) to sin(turn)
        // Weltkoordinaten so gedreht, wie sie auf dem Bildschirm liegen: u nach rechts, v nach unten.
        val turned = points.map {
            val x = WebMercator.x(it.lon)
            val y = WebMercator.y(it.lat)
            x * c + y * s to y * c - x * s
        }
        val (u0, u1) = turned.minOf { it.first } to turned.maxOf { it.first }
        val (v0, v1) = turned.minOf { it.second } to turned.maxOf { it.second }
        val world = min(
            (area.right - area.left).coerceAtLeast(1) / (u1 - u0).coerceAtLeast(MIN_SPAN),
            (area.bottom - area.top).coerceAtLeast(1) / (v1 - v0).coerceAtLeast(MIN_SPAN),
        )
        val fits = ln(world / worldPx) / ln(2.0)
        val zoom = (if (wholeSteps) floor(fits) else fits).coerceAtMost(zooms.endInclusive).coerceAtLeast(zooms.start)
        // Die Mitte der Linie liegt in der Mitte von [area], die Mitte der Ansicht entsprechend daneben.
        val shown = worldPx * 2.0.pow(zoom)
        val u = (u0 + u1) / 2 + (width - area.left - area.right) / 2.0 / shown
        val v = (v0 + v1) / 2 + (height - area.top - area.bottom) / 2.0 / shown
        return FittedView(GeoPoint(WebMercator.lat(u * s + v * c), WebMercator.lon(u * c - v * s)), zoom)
    }

    /** Gegen Teilen durch null bei einer genau senkrechten oder waagerechten Linie. */
    private const val MIN_SPAN = 1e-12
}
