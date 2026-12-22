package de.ctreitges.locuscraft.io

import de.ctreitges.locuscraft.library.TrackActivity

/** Ein Punkt eines Tracks aus bzw. für eine Datei; Zeit und Höhe fehlen in KML oder fremden Dateien oft. */
data class GeoPosition(val lat: Double, val lon: Double, val timeMillis: Long? = null, val altitudeM: Double? = null)

/** Ein Track: Abschnitte wie `trkseg` in GPX bzw. einzelne `LineString` in KML. */
data class GeoTrack(
    val name: String,
    val description: String = "",
    val activity: TrackActivity? = null,
    val segments: List<List<GeoPosition>>,
) {
    val pointCount: Int get() = segments.sumOf { it.size }
}

/** Ein einzelner Punkt (GPX `wpt`, KML `Placemark` mit `Point`); [symbol] = Name aus `PointSymbol`, wenn bekannt. */
data class GeoWaypoint(
    val name: String,
    val lat: Double,
    val lon: Double,
    val altitudeM: Double? = null,
    val note: String = "",
    val symbol: String? = null,
    /** Foto des Punkts (F25) als Verweis: nur der Dateiname, das Foto selbst bleibt in der App. */
    val photo: String? = null,
)

/** Inhalt einer Datei; [skipped] = Punkte mit ungültigen Koordinaten, die beim Lesen weggelassen wurden. */
data class GeoDocument(
    val name: String?,
    val tracks: List<GeoTrack>,
    val waypoints: List<GeoWaypoint>,
    val skipped: Int = 0,
)

enum class GeoFormat(val extension: String, val mimeType: String) {
    GPX("gpx", "application/gpx+xml"),
    KML("kml", "application/vnd.google-earth.kml+xml"),
    KMZ("kmz", "application/vnd.google-earth.kmz"),
}

/**
 * Gründe, warum eine Datei nicht übernommen wird (Bedrohungsmodell `threats.md`): UNKNOWN_FORMAT = weder GPX noch
 * KML/KMZ, UNREADABLE = kaputt, UNSAFE = DOCTYPE/Entitäten, TOO_LARGE = über den Grenzen, EMPTY = nichts darin,
 * READ_FAILED = Datei nicht lesbar (Anbieter, Zugriff, Schema).
 */
/** MAP_FILE: Kartendatei (.pmtiles, OpenAndroMaps-ZIP oder .map, Elevate-ZIP) statt GPX/KML/KMZ — gehört in den Karten-Import. */
enum class GeoError { UNKNOWN_FORMAT, UNREADABLE, UNSAFE, TOO_LARGE, EMPTY, READ_FAILED, MAP_FILE }

sealed interface GeoRead {
    data class Ok(val document: GeoDocument, val format: GeoFormat) : GeoRead
    data class Failed(val error: GeoError) : GeoRead
}

internal class GeoReadException(val error: GeoError) : Exception(error.name)

/**
 * Grenzen je Datei (T5/T6); großzügig über dem Mengentest (50 000 Trackpunkte, 2 000 Punkte ≈ 5 MB GPX; eine
 * 2-h-Wanderung hat ≈ 2 500 Punkte). 16 MB, weil der Parser einen einzelnen Textblock (z. B. KML-Koordinaten) ganz im
 * Speicher hält (2 Byte je Zeichen, dazu der String daraus).
 */
object GeoLimits {
    const val MAX_BYTES = 16L * 1024 * 1024
    const val MAX_TRACK_POINTS = 500_000
    const val MAX_WAYPOINTS = 20_000
    const val MAX_TRACKS = 2_000
    const val MAX_ZIP_ENTRIES = 200
    const val MAX_DEPTH = 32
    const val MAX_NAME = 200
    const val MAX_NOTE = 10_000
}

/** Zählt Objekte beim Lesen und bricht ab, sobald eine Grenze überschritten ist. */
internal class GeoBudget {
    private var trackPoints = 0
    private var waypoints = 0
    private var tracks = 0
    var skipped = 0

    fun trackPoint() {
        if (++trackPoints > GeoLimits.MAX_TRACK_POINTS) throw GeoReadException(GeoError.TOO_LARGE)
    }

    fun waypoint() {
        if (++waypoints > GeoLimits.MAX_WAYPOINTS) throw GeoReadException(GeoError.TOO_LARGE)
    }

    fun track() {
        if (++tracks > GeoLimits.MAX_TRACKS) throw GeoReadException(GeoError.TOO_LARGE)
    }

    /** Gültige Koordinate (endlich, im Wertebereich) oder null; ungültige werden gezählt (T10). */
    fun position(lat: Double?, lon: Double?): Pair<Double, Double>? {
        if (lat == null || lon == null || !lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) {
            skipped++
            return null
        }
        return lat to lon
    }
}
