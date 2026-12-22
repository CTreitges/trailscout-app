package de.ctreitges.locuscraft.map

import kotlin.math.PI
import kotlin.math.ln
import kotlin.math.sin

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
}
