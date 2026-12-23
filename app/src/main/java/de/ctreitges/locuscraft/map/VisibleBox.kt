package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.share.GeoBox
import de.ctreitges.locuscraft.track.GeoPoint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.round
import kotlin.math.sin

/** Welches Gebiet eine Kartenansicht zeigt. Beide Kartenmotoren rechnen damit; sie unterscheiden sich nur in der Weltgröße. */
object VisibleBox {
    /**
     * Rechteck in Grad um alles, was eine Ansicht von [width] × [height] Bildpunkten zeigt, bei gedrehter Karte das
     * umschließende. Längen reichen auch über ±180 hinaus. Null, solange die Ansicht keine Größe hat.
     *
     * @param bearing Drehung der Karte in Grad; diese Himmelsrichtung ist oben
     * @param worldPx Kantenlänge der Welt in Bildpunkten beim jetzigen Zoom
     */
    fun of(center: GeoPoint, width: Int, height: Int, bearing: Double, worldPx: Double): GeoBox? {
        if (width <= 0 || height <= 0) return null
        val turn = bearing * PI / 180.0
        val (c, s) = abs(cos(turn)) to abs(sin(turn))
        val halfX = (width * c + height * s) / 2 / worldPx
        val halfY = (width * s + height * c) / 2 / worldPx
        val x = WebMercator.x(center.lon)
        val y = WebMercator.y(center.lat)
        val wholeWorld = halfX >= 0.5
        return GeoBox(
            south = WebMercator.lat((y + halfY).coerceAtMost(1.0)),
            west = if (wholeWorld) -180.0 else WebMercator.lon(x - halfX),
            north = WebMercator.lat((y - halfY).coerceAtLeast(0.0)),
            east = if (wholeWorld) 180.0 else WebMercator.lon(x + halfX),
        )
    }

    /**
     * Dasselbe bei geneigter Karte, die vorn weiter reicht als [flat], das Rechteck von [of]. [top] und [bottom] = was laut
     * Kartenmotor in den oberen und unteren Bildschirmecken liegt. Zeigt oben der Himmel, nennt der Motor eine Stelle hinter
     * der Mitte: Dann gilt die ganze Welt. Das ist zu groß zum Laden, aber nie zu wenig.
     */
    fun tilted(flat: GeoBox, center: GeoPoint, bearing: Double, top: List<GeoPoint>, bottom: List<GeoPoint>): GeoBox {
        val turn = bearing * PI / 180.0
        fun east(spot: GeoPoint) = (WebMercator.x(spot.lon) - WebMercator.x(center.lon)).let { it - round(it) } // über 180° der kurze Weg
        fun ahead(spot: GeoPoint) = east(spot) * sin(turn) + (WebMercator.y(center.lat) - WebMercator.y(spot.lat)) * cos(turn)
        if (top.any { ahead(it) <= 0 }) return WORLD
        val corners = top + bottom
        return GeoBox(
            south = minOf(flat.south, corners.minOf { it.lat }),
            west = minOf(flat.west, corners.minOf { center.lon + 360 * east(it) }),
            north = maxOf(flat.north, corners.maxOf { it.lat }),
            east = maxOf(flat.east, corners.maxOf { center.lon + 360 * east(it) }),
        )
    }

    private val WORLD = GeoBox(-WebMercator.MAX_LATITUDE, -180.0, WebMercator.MAX_LATITUDE, 180.0)
}
