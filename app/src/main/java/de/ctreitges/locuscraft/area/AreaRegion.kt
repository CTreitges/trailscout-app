package de.ctreitges.locuscraft.area

import de.ctreitges.locuscraft.elevation.DemArea
import de.ctreitges.locuscraft.elevation.DemTile
import de.ctreitges.locuscraft.map.MapBounds
import de.ctreitges.locuscraft.routing.TileName
import de.ctreitges.locuscraft.share.GeoBox
import de.ctreitges.locuscraft.track.GeoPoint
import kotlin.math.floor

/**
 * Die Gegend, für die das Blatt „Daten für diese Gegend“ gilt: ein fester Ausschnitt und welche Gebiete er braucht
 * (`docs/design/data-and-guides.md` A.2). [box] liegt immer auf der Erde; Ost westlich von West heißt: über 180°.
 */
class AreaRegion private constructor(val box: MapBounds) {
    val centerLat: Double = box.centerLat
    val centerLon: Double = box.centerLon

    /** Zu weit herausgezoomt: Die App bietet dann nichts zum Laden an, die Gebiete sind leer. */
    val isTooLarge: Boolean = box.north - box.south > MAX_EDGE_DEG + EDGE_DEG || box.lonSpan > MAX_EDGE_DEG + EDGE_DEG

    /** Höhengebiete (1° × 1°) von Nordwest nach Südost, höchstens vier. */
    val elevation: List<String> = if (isTooLarge) emptyList() else inner().flatMap(::elevationIn)

    /** Routing-Kacheln (5° × 5°) von Nordwest nach Südost, höchstens vier. */
    val routing: List<String> = if (isTooLarge) emptyList() else inner().flatMap { TileName.tilesForArea(it.west, it.south, it.east, it.north) }

    /** 5 × 5 gleichmäßig verteilte Punkte bis an den Rand, für „zeigt nur einen Teil dieser Gegend“. */
    val samplePoints: List<GeoPoint>
        get() = (0..SAMPLE_STEPS).flatMap { row ->
            (0..SAMPLE_STEPS).map { column ->
                GeoPoint(
                    lat = box.north - (box.north - box.south) * row / SAMPLE_STEPS,
                    lon = wrap(box.west + box.lonSpan * column / SAMPLE_STEPS),
                )
            }
        }

    /**
     * Der Ausschnitt ohne einen Rand von etwa 10 cm, an 180° geteilt. Ohne den Rand zählt ein Gebiet nicht mit, das
     * nur an der Grenzlinie berührt wird, und Rundungsfehler ergeben nie ein fünftes Gebiet.
     */
    private fun inner(): List<MapBounds> {
        val latEdge = minOf(EDGE_DEG, (box.north - box.south) / 2)
        val lonEdge = minOf(EDGE_DEG, box.lonSpan / 2)
        val south = box.south + latEdge
        val north = box.north - latEdge
        val west = wrap(box.west + lonEdge)
        val east = west + box.lonSpan - 2 * lonEdge
        return if (east <= 180) listOf(MapBounds(west, south, east, north))
        else listOf(MapBounds(west, south, 180.0, north), MapBounds(-180.0, south, east - 360, north))
    }

    private fun elevationIn(part: MapBounds): List<String> =
        (cell(part.north, 89) downTo cell(part.south, 89)).flatMap { south ->
            (cell(part.west, 179)..cell(part.east, 179)).map { west -> DemTile.name(DemArea(south, west)) }
        }

    /** 90° N und 180° O gehören zum letzten Gebiet davor. */
    private fun cell(degrees: Double, last: Int) = floor(degrees).toInt().coerceAtMost(last)

    companion object {
        /** Längste erlaubte Kante. Genau so groß wird der Ausschnitt nach „Näher heran“, darum gilt er noch. */
        const val MAX_EDGE_DEG = 1.0

        /** Kantenlänge des Felds um den Standort, solange keine Karte da ist. */
        private const val AROUND_EDGE_DEG = 0.5
        private const val EDGE_DEG = 1e-6
        private const val SAMPLE_STEPS = 4

        /** Der sichtbare Kartenausschnitt (bei gedrehter Karte das umschließende Rechteck), Längen auch über ±180 hinaus. */
        fun visible(box: GeoBox): AreaRegion {
            val span = if (box.east < box.west) box.east - box.west + 360 else box.east - box.west
            val west = if (span >= 360) -180.0 else wrap(box.west)
            val east = if (span >= 360) 180.0 else west + span
            return AreaRegion(MapBounds(west, box.south.coerceIn(-90.0, 90.0), if (east > 180) east - 360 else east, box.north.coerceIn(-90.0, 90.0)))
        }

        /** Ohne Karte: ein Feld um den Standort oder um die Mitte des angetippten Teils ([MapPart.bounds]). */
        fun around(lat: Double, lon: Double): AreaRegion = (AROUND_EDGE_DEG / 2).let { visible(GeoBox(lat - it, lon - it, lat + it, lon + it)) }

        /** Länge in −180 bis unter 180. */
        private fun wrap(lon: Double): Double = lon - 360 * floor((lon + 180) / 360)
    }
}
