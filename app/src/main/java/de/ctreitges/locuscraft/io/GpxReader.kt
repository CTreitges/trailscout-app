package de.ctreitges.locuscraft.io

import de.ctreitges.locuscraft.library.TrackActivity
import org.xmlpull.v1.XmlPullParser

/**
 * Eigener GPX-Leser (1.0 und 1.1): Wegpunkte (`wpt`), Tracks (`trk`/`trkseg`/`trkpt`) und Routen (`rte`, als Track mit
 * einem Abschnitt). Gelesen werden nur Elemente im Namensraum der Wurzel; Erweiterungen und fremde Namensräume werden
 * samt Inhalt übersprungen.
 */
internal class GpxReader(private val p: XmlPullParser, private val budget: GeoBudget) {
    private val ns = p.namespace // Namensraum der Wurzel: GPX 1.0, 1.1 oder keiner
    private var name: String? = null
    private val tracks = mutableListOf<GeoTrack>()
    private val waypoints = mutableListOf<GeoWaypoint>()

    /** Steht auf dem START_TAG `gpx`. */
    fun read(): GeoDocument {
        p.children {
            when (own()) {
                "metadata" -> readMetadata()
                "name" -> name = p.readText(GeoLimits.MAX_NAME) // GPX 1.0: Name direkt unter gpx
                "wpt" -> readWaypoint()?.let { waypoints += it }
                "trk" -> readTrack()?.let { tracks += it }
                "rte" -> readRoute()?.let { tracks += it }
                else -> p.skipElement()
            }
        }
        return GeoDocument(name, tracks, waypoints, budget.skipped)
    }

    /** Lokaler Name, wenn das Element zum GPX-Namensraum gehört; sonst null (wird übersprungen). */
    private fun own(): String? = if (p.namespace == ns) p.name else null

    private fun readMetadata() {
        p.children {
            if (own() == "name") name = p.readText(GeoLimits.MAX_NAME) else p.skipElement()
        }
    }

    private fun readWaypoint(): GeoWaypoint? {
        budget.waypoint()
        val pos = budget.position(attr("lat"), attr("lon"))
        var name = ""
        var desc = ""
        var cmt = ""
        var sym: String? = null
        var ele: Double? = null
        p.children {
            when (own()) {
                "name" -> name = p.readText(GeoLimits.MAX_NAME)
                "desc" -> desc = p.readText(GeoLimits.MAX_NOTE)
                "cmt" -> cmt = p.readText(GeoLimits.MAX_NOTE)
                "sym" -> sym = p.readText(GeoLimits.MAX_NAME)
                "ele" -> ele = p.readText(GeoLimits.MAX_NAME).toFiniteDouble()
                else -> p.skipElement()
            }
        }
        pos ?: return null
        return GeoWaypoint(name, pos.first, pos.second, ele, desc.ifEmpty { cmt }, sym)
    }

    private fun readTrack(): GeoTrack? {
        budget.track()
        var name = ""
        var desc = ""
        var type = ""
        val segments = mutableListOf<List<GeoPosition>>()
        p.children {
            when (own()) {
                "name" -> name = p.readText(GeoLimits.MAX_NAME)
                "desc" -> desc = p.readText(GeoLimits.MAX_NOTE)
                "type" -> type = p.readText(GeoLimits.MAX_NAME)
                "trkseg" -> readPoints("trkpt").takeIf { it.isNotEmpty() }?.let { segments += it }
                else -> p.skipElement()
            }
        }
        if (segments.isEmpty()) return null
        return GeoTrack(name, desc, activityOf(type), segments)
    }

    private fun readRoute(): GeoTrack? {
        budget.track()
        var name = ""
        var desc = ""
        val points = mutableListOf<GeoPosition>()
        p.children {
            when (own()) {
                "name" -> name = p.readText(GeoLimits.MAX_NAME)
                "desc" -> desc = p.readText(GeoLimits.MAX_NOTE)
                "rtept" -> readPoint()?.let { points += it }
                else -> p.skipElement()
            }
        }
        if (points.isEmpty()) return null
        return GeoTrack(name, desc, null, listOf(points))
    }

    /** Steht auf `trkseg`: alle Punkte mit Elementnamen [pointTag]. */
    private fun readPoints(pointTag: String): List<GeoPosition> {
        val points = mutableListOf<GeoPosition>()
        p.children {
            if (own() == pointTag) readPoint()?.let { points += it } else p.skipElement()
        }
        return points
    }

    private fun readPoint(): GeoPosition? {
        budget.trackPoint()
        val pos = budget.position(attr("lat"), attr("lon"))
        var time: Long? = null
        var ele: Double? = null
        p.children {
            when (own()) {
                "time" -> time = parseTime(p.readText(GeoLimits.MAX_NAME))
                "ele" -> ele = p.readText(GeoLimits.MAX_NAME).toFiniteDouble()
                else -> p.skipElement()
            }
        }
        pos ?: return null
        return GeoPosition(pos.first, pos.second, time, ele)
    }

    private fun attr(name: String): Double? = p.getAttributeValue(null, name)?.toFiniteDouble()

    companion object {
        /** Unser Export schreibt `walking`/`cycling`; fremde Bezeichnungen werden grob zugeordnet, sonst unbekannt. */
        fun activityOf(type: String): TrackActivity? {
            val t = type.lowercase()
            return when {
                listOf("walk", "hik", "wander", "foot").any { it in t } -> TrackActivity.WALK
                listOf("cycl", "bik", "rad").any { it in t } -> TrackActivity.BIKE
                else -> null
            }
        }

        fun typeOf(activity: TrackActivity): String = when (activity) {
            TrackActivity.WALK -> "walking"
            TrackActivity.BIKE -> "cycling"
        }
    }
}
