package de.ctreitges.locuscraft.share

import de.ctreitges.locuscraft.planner.PlanFormat
import de.ctreitges.locuscraft.recording.LiveFormat
import de.ctreitges.locuscraft.track.Elevation
import de.ctreitges.locuscraft.track.ElevationProfile
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.Measure
import kotlin.math.PI
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.tan

/** Rechteck im Bild in Pixeln. */
data class ImageBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
}

/** Kartenausschnitt in Grad. */
data class GeoBox(val south: Double, val west: Double, val north: Double, val east: Double)

/** Punkt im Bild in Pixeln. */
data class ImagePoint(val x: Float, val y: Float)

/**
 * „Track als Bild teilen“ (F35) ohne Android: Aufteilung des Bildes (Kopf, Karte, Werte, Höhenprofil, Fuß), der
 * Kartenausschnitt um den Track und die Linien für Track und Profil. Ohne Höhen fällt der Profil-Streifen weg.
 */
object TrackImage {
    const val WIDTH = 1080
    const val HEADER = 170
    const val MAP_HEIGHT = 810
    const val VALUES = 210
    const val PROFILE = 330
    const val FOOTER = 96

    /** Rand um den Track im Kartenausschnitt (Anteil der Spanne), damit die Linie nicht am Bildrand klebt. */
    const val MARGIN = 0.12

    /** Kleinste Spanne des Ausschnitts in Grad (≈ 200 m): ein kurzer Track zoomt nicht bis auf einzelne Häuser. */
    const val MIN_SPAN_DEG = 0.002

    /** Höchstens so viele Punkte zeichnen; 100 000 Trackpunkte machen die Linie nicht genauer, nur langsamer. */
    const val MAX_LINE_POINTS = 4000

    /** Platzhalter für einen fehlenden Wert (keine Zeiten, keine Höhen). */
    const val NONE = "–"

    /** Die vier Werte unter der Karte, fertig formatiert. */
    data class Values(val distance: String, val duration: String, val ascent: String, val descent: String)

    /**
     * Werte wie in der Bibliothek: Tracks mit [LiveFormat] („12,34 km“, „1:02:03“), geplante Routen ([route]) mit
     * [PlanFormat] („12,3 km“, „3 h 10 min“, Review PR #32). Aufstieg: bei Routen der Wert der Engine
     * ([plannedAscentM]), sonst aus dem Höhenprofil; Abstieg aus dem Profil; ohne Wert [NONE].
     */
    fun values(lengthM: Double, durationMillis: Long, profile: ElevationProfile?, plannedAscentM: Int?, route: Boolean = false): Values {
        fun meters(m: Int) = "$m m"
        return Values(
            distance = Measure.plain(if (route) PlanFormat.distance(lengthM.roundToInt()) else LiveFormat.distance(lengthM)),
            duration = when {
                durationMillis <= 0 -> NONE
                route -> Measure.plain(PlanFormat.duration((durationMillis / 1000).toInt()))
                else -> LiveFormat.duration(durationMillis)
            },
            ascent = plannedAscentM?.let(::meters) ?: profile?.let { meters(it.ascentM.roundToInt()) } ?: NONE,
            descent = profile?.let { meters(it.descentM.roundToInt()) } ?: NONE,
        )
    }

    fun height(withProfile: Boolean) = HEADER + MAP_HEIGHT + VALUES + (if (withProfile) PROFILE else 0) + FOOTER

    val map = ImageBox(0f, HEADER.toFloat(), WIDTH.toFloat(), (HEADER + MAP_HEIGHT).toFloat())
    val values = ImageBox(0f, map.bottom, WIDTH.toFloat(), map.bottom + VALUES)
    val profile = ImageBox(0f, values.bottom, WIDTH.toFloat(), values.bottom + PROFILE)

    /** Ausschnitt um alle Punkte mit [MARGIN] Rand und mindestens [MIN_SPAN_DEG] Spanne; null ohne Punkte. */
    fun region(points: List<GeoPoint>): GeoBox? {
        if (points.isEmpty()) return null
        var south = points[0].lat
        var north = south
        var west = points[0].lon
        var east = west
        for (p in points) {
            south = min(south, p.lat); north = max(north, p.lat)
            west = min(west, p.lon); east = max(east, p.lon)
        }
        val latPad = max(MIN_SPAN_DEG, north - south) * (0.5 + MARGIN) // halbe Spanne + Rand um die Mitte
        val lonPad = max(MIN_SPAN_DEG, east - west) * (0.5 + MARGIN)
        val lat = (south + north) / 2
        val lon = (west + east) / 2
        return GeoBox(
            south = (lat - latPad).coerceAtLeast(-85.0),
            west = (lon - lonPad).coerceAtLeast(-180.0),
            north = (lat + latPad).coerceAtMost(85.0),
            east = (lon + lonPad).coerceAtMost(180.0),
        )
    }

    /** Gleichmäßig ausdünnen auf höchstens [max] Punkte; erster und letzter bleiben. */
    fun <T> thin(points: List<T>, max: Int = MAX_LINE_POINTS): List<T> {
        if (points.size <= max) return points
        val step = (points.size - 1).toDouble() / (max - 1)
        return List(max) { i -> points[if (i == max - 1) points.lastIndex else (i * step).toInt()] }
    }

    /**
     * Web-Mercator in [box], Seitenverhältnis gewahrt und mittig — für den Fall ohne Kartenbild (keine Karte geladen,
     * Kartenbild fehlgeschlagen). Mit Kartenbild rechnet MapLibre selbst (MapSnapshot.pixelForLatLng).
     */
    fun project(points: List<GeoPoint>, region: GeoBox, box: ImageBox): List<ImagePoint> {
        val x0 = region.west
        val x1 = region.east
        val y0 = mercatorY(region.north)
        val y1 = mercatorY(region.south)
        val spanX = (x1 - x0).coerceAtLeast(1e-9) * PI / 180
        val spanY = (y1 - y0).coerceAtLeast(1e-9)
        val scale = min(box.width / spanX, box.height / spanY)
        val offX = box.left + (box.width - spanX * scale) / 2
        val offY = box.top + (box.height - spanY * scale) / 2
        return points.map { p ->
            ImagePoint(
                (offX + (p.lon - x0) * PI / 180 * scale).toFloat(),
                (offY + (mercatorY(p.lat) - y0) * scale).toFloat(),
            )
        }
    }

    /** Mercator-y wächst nach Süden (wie Bildzeilen). */
    private fun mercatorY(lat: Double): Double = -ln(tan(PI / 4 + lat.coerceIn(-85.0, 85.0) * PI / 360))

    /**
     * Kurve des Höhenprofils in [box]: x = Weg ab Start, y = Höhe auf der Achse aus [Elevation.axis] (mindestens 50 m
     * Spanne, damit ein flacher Track nicht wie ein Gebirge aussieht). Höchstens 2 × 300 Punkte (Gipfel bleiben).
     */
    fun profileLine(profile: ElevationProfile, box: ImageBox): List<ImagePoint> {
        val (low, high) = Elevation.axis(profile)
        val length = profile.lengthM.takeIf { it > 0 } ?: 1.0
        return profile.forDrawing().map { p ->
            ImagePoint(
                (box.left + p.distanceM / length * box.width).toFloat(),
                (box.bottom - (p.altitudeM - low) / (high - low) * box.height).toFloat(),
            )
        }
    }
}
