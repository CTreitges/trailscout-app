package de.ctreitges.locuscraft.map

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sinh

/**
 * Web-Mercator ohne Kartenbibliothek: Stelle → Weltkoordinate 0…1 (x nach Osten, y nach Süden), wie MapLibre und
 * Mapsforge rechnen (Mapsforge `MercatorProjection.longitudeToPixelX/latitudeToPixelY` geteilt durch die Weltgröße).
 * Bildpunkte bei einer Zoomstufe = Weltkoordinate · Weltgröße in Bildpunkten.
 */
object WebMercator {
    /** Breite, ab der Web-Mercator abschneidet (Quadrat-Welt). */
    const val MAX_LATITUDE = 85.05112877980659

    fun x(lon: Double): Double = (lon + 180.0) / 360.0

    fun y(lat: Double): Double {
        val s = sin(lat.coerceIn(-MAX_LATITUDE, MAX_LATITUDE) * PI / 180.0)
        return 0.5 - ln((1.0 + s) / (1.0 - s)) / (4.0 * PI)
    }

    /** Umkehrung von [x]. */
    fun lon(x: Double): Double = x * 360.0 - 180.0

    /** Umkehrung von [y]. */
    fun lat(y: Double): Double = atan(sinh((1.0 - 2.0 * y) * PI)) * 180.0 / PI
}
