package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.share.GeoBox
import de.ctreitges.locuscraft.share.ImagePoint
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Eine Kachel des Bildes: Kachelnummer [x]/[y] und ihre linke obere Ecke im Bild ([left]/[top], ganze Bildpunkte). */
data class FrameTile(val x: Int, val y: Int, val left: Int, val top: Int)

/**
 * Kartenbild aus Kacheln ohne sichtbare Kartenansicht (Mapsforge, „Track als Bild“): Der Ausschnitt passt mittig und
 * mit gewahrtem Seitenverhältnis in [width] × [height] Bildpunkte — wie MapLibres Snapshot mit `withRegion`. Mapsforge
 * zeichnet nur ganze Zoomstufen; den Rest trägt die Kachelgröße [tileSize], damit das Bild nicht nachskaliert wird.
 * Die Bildlage ([left]/[top] in Welt-Bildpunkten) ist ganzzahlig, damit jede Kachel auf ganzen Bildpunkten liegt.
 * Rechnung mit [WebMercator], ohne Kartenbibliothek.
 */
data class TileFrame(val zoom: Int, val tileSize: Int, val left: Long, val top: Long, val width: Int, val height: Int) {
    /** Kantenlänge der Welt in Bildpunkten bei [zoom] und [tileSize]. */
    val worldSize: Double get() = tileSize * 2.0.pow(zoom)

    /** Stelle → Bildpunkt in diesem Bild (x nach rechts, y nach unten). */
    fun pixelOf(lat: Double, lon: Double): ImagePoint = ImagePoint(
        (WebMercator.x(lon) * worldSize - left).toFloat(),
        (WebMercator.y(lat) * worldSize - top).toFloat(),
    )

    /** Alle Kacheln, die das Bild berühren (innerhalb der Welt), zeilenweise von oben links. */
    fun tiles(): List<FrameTile> {
        val last = (1 shl zoom) - 1
        val x0 = floorDiv(left).coerceIn(0, last)
        val x1 = floorDiv(left + width - 1).coerceIn(0, last)
        val y0 = floorDiv(top).coerceIn(0, last)
        val y1 = floorDiv(top + height - 1).coerceIn(0, last)
        return (y0..y1).flatMap { y ->
            (x0..x1).map { x -> FrameTile(x, y, (x.toLong() * tileSize - left).toInt(), (y.toLong() * tileSize - top).toInt()) }
        }
    }

    private fun floorDiv(px: Long): Int = Math.floorDiv(px, tileSize.toLong()).toInt()

    companion object {
        /**
         * Rahmen für [region] in [width] × [height]: ganze Zoomstufe, deren Kachelgröße am nächsten an [baseTileSize]
         * liegt (Faktor √½ bis √2), Zoom in [minZoom]…[maxZoom].
         */
        fun fit(region: GeoBox, width: Int, height: Int, baseTileSize: Int, minZoom: Int = 0, maxZoom: Int = 21): TileFrame {
            val x0 = WebMercator.x(region.west)
            val x1 = WebMercator.x(region.east)
            val y0 = WebMercator.y(region.north)
            val y1 = WebMercator.y(region.south)
            val spanX = (x1 - x0).coerceAtLeast(1e-12)
            val spanY = (y1 - y0).coerceAtLeast(1e-12)
            val world = min(width / spanX, height / spanY) // Welt in Bildpunkten, bei der der Ausschnitt genau passt
            val zoom = (ln(world / baseTileSize) / ln(2.0)).roundToInt().coerceIn(minZoom, maxZoom)
            val tileSize = (world / 2.0.pow(zoom)).roundToInt().coerceIn(baseTileSize / 2, baseTileSize * 2)
            val size = tileSize * 2.0.pow(zoom)
            val left = floor((x0 + x1) / 2 * size - width / 2.0).toLong()
            val top = floor((y0 + y1) / 2 * size - height / 2.0).toLong()
            return TileFrame(zoom, tileSize, left, top, width, height)
        }
    }
}
