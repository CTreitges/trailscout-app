package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.track.GeoPoint
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.sinh
import kotlin.math.tan

/** Kamera vor dem Kartenwechsel: Mitte, Zoom und Größe der Kartenansicht in dp. */
data class CameraView(val center: GeoPoint, val zoom: Double, val widthDp: Double, val heightDp: Double)

/** Wohin die Kamera nach dem Wechsel auf eine andere Karte geht. */
sealed interface SwitchCamera {
    /** Ansicht bleibt. */
    data object Stay : SwitchCamera

    /** Auf das Kartengebiet springen; mit [stopFollowing] endet „Folgen“ (sonst zöge der Standort die Karte ins Graue). */
    data class Jump(val center: GeoPoint, val zoom: Double, val stopFollowing: Boolean) : SwitchCamera
}

/** Was beim ersten Folgen nach dem Start geschieht ([MapSwitch.startFollow]). */
enum class StartFollow {
    /** Karte folgt dem Standort. */
    FOLLOW,

    /** Noch keine Position: Ansicht bleibt auf der Karte, bis die erste Position da ist. */
    WAIT,

    /** Standort außerhalb der Karte: Ansicht bleibt auf dem Kartengebiet, kein Folgen. */
    STAY,
}

/**
 * Sprung-Regel beim Kartenwechsel, ohne Android — damit sie per Unit-Test prüfbar ist.
 * - „Folgen“ aktiv: Standort in der neuen Karte → Ansicht bleibt beim Standort; sonst (oder ohne Position) Sprung aufs
 *   Kartengebiet und „Folgen“ endet.
 * - Ohne „Folgen“: Ansicht bleibt, wenn ihre Mitte in der neuen Karte liegt und die Karte mindestens so groß ist wie der
 *   Bildschirm; sonst Sprung auf die Kartenmitte mit [fillZoom].
 */
// Context7: MapLibre Native — docs/mdbook design/coordinate-system.md: worldSize = 512 · 2^zoom (Web-Mercator),
// auf Android in dp.
object MapSwitch {
    const val MAX_ZOOM = 16.0
    private const val TILE_SIZE_DP = 512.0
    private const val MERCATOR_MAX_LAT = 85.05112878

    fun camera(map: MapBounds, view: CameraView, following: Boolean, location: GeoPoint?): SwitchCamera {
        if (following) {
            return if (location != null && contains(map, location)) SwitchCamera.Stay else jump(map, view, stopFollowing = true)
        }
        // Kleine Toleranz: nach einem Sprung mit fillZoom soll ein erneuter Wechsel auf dieselbe Karte nicht wieder springen.
        val fills = view.zoom >= fillZoom(map, view.widthDp, view.heightDp) - 1e-6
        return if (contains(map, view.center) && fills) SwitchCamera.Stay else jump(map, view, stopFollowing = false)
    }

    /**
     * Erstes Folgen nach dem App-Start (Todo 01a23189-9c40): nur, wenn der Standort im Gebiet der Karte liegt, sonst
     * zöge die Karte ins Graue. Ohne bekanntes Kartengebiet folgt sie wie bisher; ohne Position wartet sie auf die erste.
     */
    fun startFollow(map: MapBounds?, location: GeoPoint?): StartFollow = when {
        map == null -> StartFollow.FOLLOW
        location == null -> StartFollow.WAIT
        contains(map, location) -> StartFollow.FOLLOW
        else -> StartFollow.STAY
    }

    /**
     * Ansicht beim Kaltstart (TF-MAPCORE M3): die zuletzt gesehene [saved], sonst die letzte bekannte Position mit
     * [positionZoom] — auch eine alte, dort ist der Nutzer am ehesten. Beides nur im Gebiet der Karte [map] (null =
     * unbekannt), sonst wäre das Bild grau. null = keine davon, dann gilt die Sprung-Regel ([camera]).
     */
    fun startView(map: MapBounds?, saved: MapPosition?, location: GeoPoint?, positionZoom: Double): MapPosition? {
        fun shows(p: GeoPoint?) = p != null && (map == null || contains(map, p))
        return when {
            shows(saved?.center) -> saved
            shows(location) -> MapPosition(location, positionZoom)
            else -> null
        }
    }

    /** Kleinster Zoom, bei dem die Karte den ganzen Bildschirm füllt (kein grauer Rand); höchstens [MAX_ZOOM]. */
    fun fillZoom(map: MapBounds, widthDp: Double, heightDp: Double): Double {
        val byWidth = log2(360.0 * widthDp / (TILE_SIZE_DP * map.lonSpan))
        val byHeight = log2(2 * PI * heightDp / (TILE_SIZE_DP * (mercatorY(map.north) - mercatorY(map.south))))
        val zoom = max(byWidth, byHeight)
        return if (zoom.isNaN()) MAX_ZOOM else zoom.coerceIn(0.0, MAX_ZOOM)
    }

    /** Mitte in Web-Mercator (nicht der Mittelwert der Breiten): nur so liegen Nord- und Südrand gleich weit weg. */
    private fun jump(map: MapBounds, view: CameraView, stopFollowing: Boolean) = SwitchCamera.Jump(
        center = GeoPoint(latitude((mercatorY(map.north) + mercatorY(map.south)) / 2), map.centerLon),
        zoom = fillZoom(map, view.widthDp, view.heightDp),
        stopFollowing = stopFollowing,
    )

    private fun contains(map: MapBounds, p: GeoPoint): Boolean {
        if (p.lat < map.south || p.lat > map.north) return false
        // Liegt Ost westlich von West, überquert die Karte die Datumsgrenze.
        return if (map.east >= map.west) p.lon in map.west..map.east else p.lon >= map.west || p.lon <= map.east
    }

    /** Web-Mercator endet bei ±85,05°; Kartengrenzen bis ±90° (Weltkarte) sonst unendlich → Sprung an den Pol. */
    private fun mercatorY(lat: Double): Double {
        val clamped = lat.coerceIn(-MERCATOR_MAX_LAT, MERCATOR_MAX_LAT)
        return ln(tan(PI / 4 + Math.toRadians(clamped) / 2))
    }

    private fun latitude(mercatorY: Double) = Math.toDegrees(atan(sinh(mercatorY)))
}
