package de.ctreitges.locuscraft.io

import org.xmlpull.v1.XmlPullParser

/**
 * Eigener KML-Leser für die Teilmenge Document/Folder/Placemark mit Point, LineString, MultiGeometry und den
 * Google-Erweiterungen gx:Track/gx:MultiTrack (Aufzeichnungen mit Zeiten). Ordner werden flach gelesen (alles landet
 * beim Import in einem Ordner); Stile, Polygone und fremde Namensräume werden übersprungen. Ein Placemark mit Linien
 * wird ein Track (je Linie ein Abschnitt), jeder Point ein Punkt.
 */
internal class KmlReader(private val p: XmlPullParser, private val budget: GeoBudget) {
    private val ns = p.namespace
    private var name: String? = null
    private val tracks = mutableListOf<GeoTrack>()
    private val waypoints = mutableListOf<GeoWaypoint>()

    /** Steht auf dem START_TAG `kml`. */
    fun read(): GeoDocument {
        readContainer(depth = 0)
        return GeoDocument(name, tracks, waypoints, budget.skipped)
    }

    private fun own(): String? = if (p.namespace == ns) p.name else null

    /** Art der Geometrie am aktuellen Element: KML-Namen wie sie sind, gx-Namen mit Vorsilbe „gx:“; sonst null. */
    private fun geometry(): String? = when (p.namespace) {
        ns -> p.name.takeIf { it in KML_GEOMETRIES }
        GX_NS -> p.name.takeIf { it in GX_GEOMETRIES }?.let { "gx:$it" }
        else -> null
    }

    /** `kml`, `Document` oder `Folder`: Name des ersten Containers merken, Inhalt durchsuchen. */
    private fun readContainer(depth: Int) {
        checkDepth(depth)
        p.children {
            when (own()) {
                "Document", "Folder" -> readContainer(depth + 1)
                "Placemark" -> readPlacemark()
                "name" -> p.readText(GeoLimits.MAX_NAME).let { if (name == null && it.isNotEmpty()) name = it }
                else -> p.skipElement()
            }
        }
    }

    private class Geometry {
        val points = mutableListOf<GeoPosition>()
        val lines = mutableListOf<List<GeoPosition>>()
    }

    private fun readPlacemark() {
        var name = ""
        var description = ""
        val found = Geometry()
        p.children {
            val kind = geometry()
            when {
                kind != null -> readGeometry(found, kind, depth = 0)
                own() == "name" -> name = p.readText(GeoLimits.MAX_NAME)
                own() == "description" -> description = p.readText(GeoLimits.MAX_NOTE)
                else -> p.skipElement()
            }
        }
        found.points.forEach { waypoints += GeoWaypoint(name, it.lat, it.lon, it.altitudeM, description) }
        if (found.lines.isNotEmpty()) {
            budget.track()
            tracks += GeoTrack(name, description, null, found.lines.toList())
        }
    }

    /** Steht auf einer Geometrie der Art [kind] (siehe [geometry]). */
    private fun readGeometry(into: Geometry, kind: String, depth: Int) {
        checkDepth(depth)
        when (kind) {
            "MultiGeometry", "gx:MultiTrack" -> p.children {
                val inner = geometry()
                if (inner != null) readGeometry(into, inner, depth + 1) else p.skipElement()
            }
            "Point" -> p.children {
                if (own() == "coordinates") {
                    budget.waypoint()
                    readCoordinates(countAsTrackPoints = false).firstOrNull()?.let { into.points += it }
                } else {
                    p.skipElement()
                }
            }
            "LineString" -> p.children {
                if (own() == "coordinates") {
                    readCoordinates(countAsTrackPoints = true).takeIf { it.isNotEmpty() }?.let { into.lines += it }
                } else {
                    p.skipElement()
                }
            }
            "gx:Track" -> readGxTrack()?.let { into.lines += it }
        }
    }

    /** gx:Track: `when` (Zeit, KML) und `gx:coord` („lon lat [alt]“) gehören über die Reihenfolge zusammen. */
    private fun readGxTrack(): List<GeoPosition>? {
        val times = mutableListOf<Long?>()
        val coords = mutableListOf<GeoPosition?>() // null = ungültig, Platz bleibt für die Zuordnung der Zeit
        p.children {
            when {
                own() == "when" -> times += parseTime(p.readText(GeoLimits.MAX_NAME))
                p.namespace == GX_NS && p.name == "coord" -> {
                    budget.trackPoint()
                    val parts = p.readText(GeoLimits.MAX_NAME).split(' ', '\t', '\n').filter { it.isNotEmpty() }
                    coords += budget.position(parts.getOrNull(1)?.toFiniteDouble(), parts.getOrNull(0)?.toFiniteDouble())
                        ?.let { GeoPosition(it.first, it.second, null, parts.getOrNull(2)?.toFiniteDouble()) }
                }
                else -> p.skipElement()
            }
        }
        return coords.mapIndexedNotNull { i, c -> c?.copy(timeMillis = times.getOrNull(i)) }.takeIf { it.isNotEmpty() }
    }

    /**
     * „lon,lat[,alt]“ durch Leerraum getrennt; ungültige Tupel werden übersprungen und gezählt. Liest die Textstücke
     * des Parsers direkt, ohne den ganzen (evtl. viele MB langen) Text noch einmal zu kopieren.
     */
    private fun readCoordinates(countAsTrackPoints: Boolean): List<GeoPosition> {
        val result = mutableListOf<GeoPosition>()
        val tuple = StringBuilder()
        fun flush() {
            if (tuple.isEmpty()) return
            if (countAsTrackPoints) budget.trackPoint()
            val parts = tuple.split(',')
            tuple.setLength(0)
            val pos = budget.position(parts.getOrNull(1)?.toFiniteDouble(), parts.getOrNull(0)?.toFiniteDouble()) ?: return
            result += GeoPosition(pos.first, pos.second, null, parts.getOrNull(2)?.toFiniteDouble())
        }
        while (true) {
            when (p.step()) {
                XmlPullParser.TEXT -> {
                    val text = p.text ?: throw GeoReadException(GeoError.UNREADABLE)
                    for (c in text) {
                        if (c.isWhitespace()) {
                            flush()
                        } else {
                            if (tuple.length >= MAX_TUPLE) throw GeoReadException(GeoError.UNREADABLE)
                            tuple.append(c)
                        }
                    }
                }
                XmlPullParser.START_TAG -> p.skipElement()
                XmlPullParser.END_TAG -> {
                    flush()
                    return result
                }
                XmlPullParser.END_DOCUMENT -> throw GeoReadException(GeoError.UNREADABLE)
            }
        }
    }

    /** Verschachtelte Ordner/MultiGeometry werden rekursiv gelesen; zu tief → Abbruch statt Stapelüberlauf (T16). */
    private fun checkDepth(depth: Int) {
        if (depth > GeoLimits.MAX_DEPTH) throw GeoReadException(GeoError.TOO_LARGE)
    }

    private companion object {
        const val GX_NS = "http://www.google.com/kml/ext/2.2"
        val KML_GEOMETRIES = setOf("Point", "LineString", "MultiGeometry")
        val GX_GEOMETRIES = setOf("Track", "MultiTrack")

        /** Ein Tupel „lon,lat,alt“ ist höchstens etwa 40 Zeichen lang; längere Blöcke ohne Leerraum sind kaputt. */
        const val MAX_TUPLE = 200
    }
}
