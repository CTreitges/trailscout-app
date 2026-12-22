package de.ctreitges.locuscraft.offline

import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.TrackStats
import org.mapsforge.core.model.LatLong
import org.mapsforge.core.model.Tag
import org.mapsforge.core.model.Tile
import org.mapsforge.core.util.MercatorProjection
import org.mapsforge.map.reader.MapFile
import java.io.File
import kotlin.math.abs
import kotlin.math.cos

/** Art eines Ziels: acht für „In der Nähe“, [RESCUE_POINT] und [DEFIBRILLATOR] für die Notfall-Seite. */
enum class NearbyKind {
    FOOD,
    WATER,
    SHELTER,
    TOILET,
    TRANSIT,
    PARKING,
    VIEWPOINT,
    MEDICAL,
    RESCUE_POINT,
    DEFIBRILLATOR,
}

/**
 * Darf man hin? [UNKNOWN]: Die Karte sagt nichts dazu, das ist der Normalfall (OpenAndroMaps lässt `access=yes` weg).
 * [RESTRICTED]: privat, verboten, nur mit Erlaubnis oder nur für Kunden.
 */
enum class NearbyAccess { FREE, RESTRICTED, UNKNOWN }

/** Wie viel vom Umkreis die Karten abdecken, siehe [NearbyResult]. */
enum class NearbyCoverage { COMPLETE, PARTIAL, NONE }

/**
 * Ein Ziel im Umkreis. [name] fehlt oft (Schutzhütte, Parkplatz, Trinkwasser); beim Rettungspunkt ist es seine Nummer.
 * [type] ist der OSM-Wert für die genauere Bezeichnung, z. B. `cafe`, `bus_stop`, `pharmacy`. [bearingDeg]: 0 = Nord,
 * 90 = Ost; das Wort dazu liefert `GuidanceSession.compassWord`.
 */
data class NearbyPlace(
    val name: String?,
    val kind: NearbyKind,
    val type: String,
    val point: GeoPoint,
    val distanceM: Double,
    val bearingDeg: Double,
    val access: NearbyAccess,
)

/**
 * Ziele nach Entfernung, das nächste zuerst. [coverage] sagt, ob der ganze Umkreis geprüft ist:
 * - [NearbyCoverage.COMPLETE]: überall Kartendaten. Nur dann heißt eine leere Liste „nichts in der Nähe“.
 * - [NearbyCoverage.PARTIAL]: Ein Teil liegt außerhalb der Karten oder seine Daten fehlen. Die Ziele gelten, aber es kann
 *   weitere und nähere geben.
 * - [NearbyCoverage.NONE]: keine Kartendaten, keine Ziele.
 *
 * [unreadable] sind Karten, die sich nicht oder nur zum Teil lesen ließen.
 */
data class NearbyResult(val places: List<NearbyPlace>, val coverage: NearbyCoverage, val unreadable: List<File>)

/**
 * Liest Ziele im Umkreis direkt aus den OpenAndroMaps-Karten (`.map`), ohne Internet und ohne Zwischenspeicher
 * (Bedrohungsmodell R30, R31, R33, R35). Gasthäuser, Hütten und Parkplätze stehen dort teils als Punkt, teils als Fläche.
 *
 * Blockiert; im Hintergrund mit `runInterruptible` aufrufen, dann endet ein Abbruch das Lesen sofort.
 *
 * Quelle: Mapsforge 0.25.0, `MapFile.readMapData`. `readNamedItems` reicht nicht: Es lässt Flächen ohne Namen weg, also
 * die meisten Parkplätze und viele Hütten.
 */
class NearbyReader(private val maxPlaces: Int = MAX_PLACES) {
    /**
     * Ziele der Arten [kinds] höchstens [radiusM] Meter um [center], bei mehreren Karten ohne Doppelte.
     *
     * @throws InterruptedException wenn der Thread unterbrochen wird.
     */
    fun read(maps: List<File>, center: GeoPoint, radiusM: Double, kinds: Set<NearbyKind>): NearbyResult {
        require(radiusM in 1.0..MAX_RADIUS_M) { "Umkreis $radiusM m" }
        val search = Search(center, radiusM, kinds)
        val unreadable = maps.filterNot { read(it, search) }
        return NearbyResult(withoutDuplicates(search.found), search.coverage(), unreadable)
    }

    private class Search(val center: GeoPoint, val radiusM: Double, val kinds: Set<NearbyKind>) {
        val found = mutableListOf<NearbyPlace>()

        /** Alle Kacheln, die der Kreis berührt, die nächste zuerst; auch solche, die keine Karte enthält. */
        val tiles: List<MapTile> = tilesAround(center, radiusM)
        private val open = tiles.associateWith { listOf(it.area) }.toMutableMap()

        /** In [tile] liefert eine Karte mit dem Gebiet [map] Daten. */
        fun covered(tile: MapTile, map: Area) {
            open[tile] = open.getValue(tile).flatMap { it.minus(map) }
        }

        fun coverage(): NearbyCoverage {
            val missing = open.values.flatten().any { inReach(it) }
            val nothingCovered = tiles.all { open[it] == listOf(it.area) }
            return when {
                nothingCovered && found.isEmpty() -> NearbyCoverage.NONE
                nothingCovered || missing -> NearbyCoverage.PARTIAL
                else -> NearbyCoverage.COMPLETE
            }
        }

        fun inReach(area: Area) = TrackStats.distanceMeters(center, area.nearest(center)) <= radiusM
    }

    /** Eine Kachel der Stufe [TILE_ZOOM] mit ihrem Gebiet. */
    private data class MapTile(val x: Int, val y: Int) {
        val area = Area(
            MercatorProjection.tileYToLatitude(y + 1L, TILE_ZOOM), MercatorProjection.tileXToLongitude(x.toLong(), TILE_ZOOM),
            MercatorProjection.tileYToLatitude(y.toLong(), TILE_ZOOM), MercatorProjection.tileXToLongitude(x + 1L, TILE_ZOOM),
        )
    }

    /** Rechteck in Grad. */
    private data class Area(val south: Double, val west: Double, val north: Double, val east: Double) {
        val size get() = (north - south) * (east - west)

        fun nearest(p: GeoPoint) = GeoPoint(p.lat.coerceIn(south, north), p.lon.coerceIn(west, east))

        fun intersect(o: Area): Area? = Area(maxOf(south, o.south), maxOf(west, o.west), minOf(north, o.north), minOf(east, o.east))
            .takeIf { it.south <= it.north && it.west <= it.east }

        /** Was von diesem Rechteck außerhalb von [o] liegt: unten, oben, links, rechts. */
        fun minus(o: Area): List<Area> {
            val both = intersect(o) ?: return listOf(this)
            return listOf(
                copy(north = both.south), copy(south = both.north),
                both.copy(west = west, east = both.west), both.copy(west = both.east, east = east),
            ).filter { it.north - it.south > SEAM_DEGREES && it.east - it.west > SEAM_DEGREES }
        }
    }

    /** false, wenn die Karte oder ein Teil davon nicht lesbar ist; Treffer aus dem lesbaren Teil gelten trotzdem. */
    private fun read(map: File, search: Search): Boolean = try {
        val reader = MapFile(map, LANGUAGE)
        try {
            var complete = true
            var count = 0
            val area = reader.boundingBox().let { Area(it.minLatitude, it.minLongitude, it.maxLatitude, it.maxLongitude) }
            for (tile in search.tiles) {
                val part = tile.area.intersect(area)?.takeIf { search.inReach(it) } ?: continue
                val before = search.found.size
                val objects = readTile(reader, tile.x, tile.y, search)
                if (objects == null) complete = false
                // Ragt die Kachel über den Kartenrand, genügen entsprechend weniger Objekte.
                else if (objects > 0 && objects >= MIN_OBJECTS * part.size / tile.area.size) search.covered(tile, area)
                count += search.found.size - before
                if (count >= maxPlaces) break // die Kacheln kommen von innen nach außen: es fehlt nur das Fernste
            }
            complete
        } finally {
            reader.close()
        }
    } catch (e: InterruptedException) {
        throw e
    } catch (e: Exception) { // fremde Datei: kein Kartenkopf, unmögliches Gebiet … (R30)
        if (Thread.interrupted()) throw InterruptedException() // ein Abbruch ist keine kaputte Karte
        false
    } catch (e: OutOfMemoryError) { // Mapsforge legt alles aus einer Kachel an, bevor hier gezählt wird (R31)
        false
    }

    /**
     * Liest die Ziele einer Kachel und zählt ihre Objekte ohne die Grundfläche; null, wenn sie nicht lesbar ist. Einen
     * zerstörten oder zu großen Block (ab 10 MB) meldet Mapsforge nur im Log: Er sieht aus wie eine leere Kachel. Ein
     * genulltes Stück mitten im Block ergibt Punkte ohne Merkmale; solche gibt es sonst nicht, also gilt auch das als Schaden.
     */
    private fun readTile(reader: MapFile, x: Int, y: Int, search: Search): Int? {
        val last = (1 shl DETAIL) - 1
        val zoom = (TILE_ZOOM + DETAIL).toByte()
        val result = try {
            reader.readMapData(
                Tile(x shl DETAIL, y shl DETAIL, zoom, TILE_SIZE),
                Tile((x shl DETAIL) + last, (y shl DETAIL) + last, zoom, TILE_SIZE),
            )
        } catch (e: RuntimeException) { // zerstörte Kachel, die anderen gelten weiter
            null
        }
        // Danach prüfen: Eine Unterbrechung schließt den Dateikanal, und Mapsforge meldet das nur als null.
        if (Thread.interrupted()) throw InterruptedException()
        if (result == null) return null
        result.pois.forEach { add(it.tags, search) { it.position } }
        result.ways.forEach { way -> add(way.tags, search) { way.labelPosition ?: middle(way.latLongs[0]) } }
        if (result.pois.any { it.tags.isEmpty() }) return null // die Ziele von oben gelten trotzdem
        return result.pois.size + result.ways.count { value(it.tags, "natural") !in GROUND }
    }

    private fun add(tags: List<Tag>, search: Search, position: () -> LatLong) {
        for (kind in search.kinds) {
            val type = typeOf(kind, tags) ?: continue
            val point = position().let { GeoPoint(it.latitude, it.longitude) }
            val distance = TrackStats.distanceMeters(search.center, point)
            if (distance > search.radiusM) continue
            search.found += NearbyPlace(nameOf(kind, tags), kind, type, point, distance, PlaceSearch.bearing(search.center, point), accessOf(tags))
        }
    }

    /** Mitte des umschließenden Rechtecks. */
    private fun middle(ring: Array<LatLong>) = LatLong(
        (ring.minOf { it.latitude } + ring.maxOf { it.latitude }) / 2,
        (ring.minOf { it.longitude } + ring.maxOf { it.longitude }) / 2,
    )

    /** OpenAndroMaps legt die Nummer eines Rettungspunkts („5608-528“) im Feld der Hausnummer ab. */
    private fun nameOf(kind: NearbyKind, tags: List<Tag>): String? {
        val keys = if (kind == NearbyKind.RESCUE_POINT) listOf("addr:housenumber", "ref", "name") else listOf("name")
        return keys.firstNotNullOfOrNull { key -> PlaceIndex.cleanName(value(tags, key).orEmpty()).ifEmpty { null } }
    }

    /**
     * Sortiert nach Entfernung und lässt Doppelte weg. Dasselbe Ziel steht mehrfach da: als Punkt und als Fläche, am
     * Kachelrand in zwei Stücke geschnitten, in zwei Karten, als Haltestelle auf beiden Straßenseiten. Ein Ziel mit
     * eingeschränktem Zugang verdeckt kein anderes: Neben dem Defibrillator in der Firma kann ein öffentlicher hängen.
     */
    private fun withoutDuplicates(found: List<NearbyPlace>): List<NearbyPlace> {
        val kept = mutableListOf<NearbyPlace>()
        val groups = HashMap<Pair<NearbyKind, String?>, MutableList<NearbyPlace>>()
        for (place in found.sortedBy { it.distanceM }) {
            val group = groups.getOrPut(place.kind to place.name) { mutableListOf() }
            val limit = when {
                place.name == null -> SAME_UNNAMED_M
                place.kind == NearbyKind.TRANSIT -> SAME_STOP_M
                else -> SAME_NAMED_M
            }
            // Wer viel näher am Standort liegt, kann nicht nebenan liegen: Rückwärts suchen, bis der Abstand reicht.
            val known = group.asReversed().asSequence().takeWhile { place.distanceM - it.distanceM <= limit }
                .any {
                    (it.access != NearbyAccess.RESTRICTED || place.access == NearbyAccess.RESTRICTED) &&
                        TrackStats.distanceMeters(it.point, place.point) <= limit
                }
            if (!known) {
                group += place
                kept += place
            }
        }
        return kept
    }

    companion object {
        const val MAX_RADIUS_M = 15_000.0

        /** Je Karte. Am Nürburgring liegen im Umkreis von 15 km rund 1 800 Ziele aller Arten. */
        const val MAX_PLACES = 20_000

        /** Zugeschnitten wie die Blöcke der OpenAndroMaps-Karte, damit jeder Block nur einmal gelesen wird. */
        private const val TILE_ZOOM: Byte = 14

        /** So viele Stufen tiefer wird gefragt: Imbiss, Aussicht und die meisten Parkplätze erscheinen erst ab Stufe 16. */
        private const val DETAIL = 3
        private const val TILE_SIZE = 256
        private const val LANGUAGE = "de"
        private const val METERS_PER_DEGREE = 111_000.0 // etwas zu klein, damit kein Rand fehlt
        private const val SEAM_DEGREES = 1e-5 // 1 m: Karten, die aneinanderstoßen, lassen keine Lücke

        /**
         * So viele Objekte hat eine Kachel (2,4 × 1,6 km) mindestens, wenn die Karte dort Daten enthält. Karte
         * Rheinland-Pfalz: im Inneren nie unter 60; rund um das Kartengebiet 2 824 Kacheln nur mit Grundfläche und 1 301 mit
         * weniger als 20 Objekten (lange Leitungen, Flüsse, einzelne Straßen).
         */
        private const val MIN_OBJECTS = 20
        private const val SAME_NAMED_M = 100.0
        private const val SAME_UNNAMED_M = 50.0
        private const val SAME_STOP_M = 250.0

        private val FOOD = setOf("restaurant", "cafe", "pub", "biergarten", "fast_food")
        private val MEDICAL = setOf("doctors", "pharmacy", "hospital")
        private val STATIONS = setOf("station", "halt", "tram_stop")
        private val GROUND = setOf("sea", "nosea") // liegt auch dort, wo die Karte sonst nichts enthält

        /** OpenAndroMaps schreibt `acc_no` statt `no`. */
        private val CLOSED = setOf("private", "no", "acc_no", "permit")
        private val OPEN = setOf("yes", "permissive", "public")

        /** Zählen im Notfall immer; der Zugang steht in [NearbyPlace.access]. */
        private val EMERGENCY = setOf(NearbyKind.RESCUE_POINT, NearbyKind.DEFIBRILLATOR, NearbyKind.MEDICAL)

        /** Kacheln, die der Kreis berührt, die nächste zuerst. */
        private fun tilesAround(c: GeoPoint, radiusM: Double): List<MapTile> {
            val dLat = radiusM / METERS_PER_DEGREE
            val dLon = dLat / cos(Math.toRadians(abs(c.lat) + dLat)).coerceAtLeast(0.01)
            val rows = MercatorProjection.latitudeToTileY(c.lat + dLat, TILE_ZOOM)..MercatorProjection.latitudeToTileY(c.lat - dLat, TILE_ZOOM)
            val columns = MercatorProjection.longitudeToTileX(c.lon - dLon, TILE_ZOOM)..MercatorProjection.longitudeToTileX(c.lon + dLon, TILE_ZOOM)
            return columns.flatMap { x -> rows.map { y -> MapTile(x, y) } }
                .map { it to TrackStats.distanceMeters(c, it.area.nearest(c)) }
                .filter { it.second <= radiusM }
                .sortedBy { it.second }
                .map { it.first }
        }

        private fun accessOf(tags: List<Tag>): NearbyAccess = when (value(tags, "access")) {
            null -> NearbyAccess.UNKNOWN
            in OPEN -> NearbyAccess.FREE
            else -> NearbyAccess.RESTRICTED
        }

        private fun value(tags: List<Tag>, key: String): String? = tags.firstOrNull { it.key == key }?.value

        /** Der OSM-Wert, wenn das Objekt zur Art [kind] gehört, sonst null. */
        internal fun typeOf(kind: NearbyKind, tags: List<Tag>): String? {
            val amenity = value(tags, "amenity")
            val tourism = value(tags, "tourism")
            if (kind !in EMERGENCY && value(tags, "access") in CLOSED) return null
            return when (kind) {
                NearbyKind.FOOD -> amenity.takeIf { it in FOOD } ?: tourism.takeIf { it == "alpine_hut" }
                NearbyKind.WATER -> "drinking_water".takeIf {
                    val drinkable = value(tags, "drinking_water")
                    drinkable == "yes" || (amenity == "drinking_water" && drinkable != "no")
                }
                // Das Wartehäuschen an der Bushaltestelle heißt in OSM ebenfalls „shelter“.
                NearbyKind.SHELTER -> amenity.takeIf { it == "shelter" && value(tags, "shelter_type") != "public_transport" }
                    ?: tourism.takeIf { it == "wilderness_hut" }
                NearbyKind.TOILET -> amenity.takeIf { it == "toilets" }
                NearbyKind.TRANSIT -> value(tags, "railway").takeIf { it in STATIONS }
                    ?: amenity.takeIf { it == "bus_station" } ?: value(tags, "highway").takeIf { it == "bus_stop" }
                NearbyKind.PARKING -> amenity.takeIf { it == "parking" }
                NearbyKind.VIEWPOINT -> tourism.takeIf { it == "viewpoint" }
                NearbyKind.MEDICAL -> amenity.takeIf { it in MEDICAL }
                NearbyKind.RESCUE_POINT -> value(tags, "highway").takeIf { it == "emergency_access_point" }
                NearbyKind.DEFIBRILLATOR -> value(tags, "emergency").takeIf { it == "defibrillator" }
            }
        }
    }
}
