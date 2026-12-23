package de.ctreitges.locuscraft.routing

import de.ctreitges.locuscraft.track.GeoPoint
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

/** Gebiet einer Routingkachel in ganzen Grad: [west] bis [west]+5 Ost, [south] bis [south]+5 Nord. */
data class TileArea(val west: Int, val south: Int)

/**
 * Namen der BRouter-Routingkacheln (5° × 5°, z. B. `E5_N50` = 5–10° O, 50–55° N).
 * Ein Name wird nur übernommen, wenn er dem Muster entspricht — so kann weder eine Engine-Meldung noch eine
 * Server-Antwort einen Dateipfad steuern (Bedrohungsmodell R5).
 */
object TileName {
    private val pattern = Regex("([EW])(\\d{1,3})_([NS])(\\d{1,2})")
    private val missingDatafile = Regex("datafile (\\S+)\\.rd5 not found")
    private val brokenDatafile = Regex("(?<![A-Za-z0-9])(${pattern.pattern})\\.rd5")
    private const val SIZE = 5

    /** Schrittweite beim Abtasten der Luftlinie zwischen zwei Punkten (Grad); klein gegen die Kachelgröße. */
    private const val STEP_DEG = 0.05

    /** So weit um einen Punkt sucht die Engine den nächsten Weg (0,0625°, `NodesCache.matchWaypointsToNodes`), aufgerundet. */
    private const val NEAR_DEG = 0.07

    /** Nord-/Ostrand eines Gebiets liegt knapp innerhalb (≈ 1 cm), damit ein Rand auf der 5°-Linie keine Kachel mehr braucht. */
    private const val EDGE_DEG = 1e-7

    fun isValid(name: String): Boolean = pattern.matches(name)

    /**
     * Kachelname aus der Fehlermeldung der Engine, z. B. „datafile E5_N45.rd5 not found“; `null`, wenn die Meldung
     * keine fehlende Kachel nennt oder der Name nicht dem Muster entspricht.
     * Quelle: Meldungen der Routing-Probe vom 01.12.2026 (`docs/routing.md` Abschnitt 6).
     */
    fun fromMissingMessage(message: String?): String? {
        val name = message?.let { missingDatafile.find(it)?.groupValues?.get(1) } ?: return null
        return name.takeIf(::isValid)
    }

    /**
     * Kachelname aus der Meldung zu einer kaputten Kachel, z. B. „lookup version mismatch (old rd5?) lookups.dat=11
     * E5_N45.rd5=10“; `null`, wenn sie keine nennt. „file of size … too short“ und die „… checksum error“ tragen keinen
     * Namen (gemessen: `BrokenTileMessagesTest`), dann hilft [TileCheck]. „error reading datafile …“ trägt einen, kommt
     * bei einem Lesefehler aber nicht: Dann gibt die Engine nur den Text der IOException weiter.
     * Quelle: BRouter 1.7.10, `btools.mapaccess.PhysicalFile` und `NodesCache.getSegmentFor`.
     */
    fun fromBrokenMessage(message: String): String? =
        brokenDatafile.find(message)?.groupValues?.get(1)?.takeIf { area(it) != null }

    /**
     * Kachel, in der ein Punkt liegt: Südwest-Ecke auf 5° abgerundet, Westen/Süden mit „W“/„S“. Die Ränder 180° O und
     * 90° N gehören zur letzten Kachel davor.
     * Quelle: BRouter 1.7.10, `btools.mapaccess.NodesCache.fileForSegment` (lon = lonDegree − 180 − lonDegree % 5).
     */
    fun forPoint(lat: Double, lon: Double): String {
        require(lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0) { "ungültige Koordinaten" }
        val west = (floor((lon + 180) / SIZE).toInt() * SIZE - 180).coerceAtMost(180 - SIZE)
        val south = (floor((lat + 90) / SIZE).toInt() * SIZE - 90).coerceAtMost(90 - SIZE)
        return name(west, south)
    }

    /**
     * Kacheln, die eine Route über [points] braucht: die Kacheln der Punkte und aller Kacheln, die die Luftlinie
     * zwischen zwei aufeinanderfolgenden Punkten kreuzt (z. B. Adenau → Bitburg über 50° N). Reihenfolge wie entlang
     * der Punkte, ohne Doppelte. Die echte Route kann davon abweichen; fehlt dann noch eine, meldet die Engine sie.
     */
    fun tilesFor(points: List<GeoPoint>): List<String> {
        val tiles = LinkedHashSet<String>()
        points.forEachIndexed { i, p ->
            if (i > 0) { // erst die Kacheln unterwegs, dann die des Punkts: Reihenfolge wie entlang der Linie
                val prev = points[i - 1]
                val steps = ceil(max(abs(p.lat - prev.lat), abs(p.lon - prev.lon)) / STEP_DEG).toInt()
                for (s in 1 until steps) {
                    val f = s.toDouble() / steps
                    tiles += forPoint(prev.lat + (p.lat - prev.lat) * f, prev.lon + (p.lon - prev.lon) * f)
                }
            }
            tiles += forPoint(p.lat, p.lon)
        }
        return tiles.toList()
    }

    /** Wie [tilesFor], danach die Kacheln im Umkreis der Luftlinie, die die Engine beim Suchen des nächsten Wegs öffnet. */
    fun tilesNear(points: List<GeoPoint>): List<String> {
        val shifts = listOf(0.0, -NEAR_DEG, NEAR_DEG)
        return shifts.flatMap { lat ->
            shifts.flatMap { lon ->
                tilesFor(points.map { GeoPoint((it.lat + lat).coerceIn(-90.0, 90.0), (it.lon + lon).coerceIn(-180.0, 180.0)) })
            }
        }.distinct()
    }

    /**
     * Kacheln, die ein Rechteck (z. B. das Gebiet der Kartendatei) abdecken, von Nordwest nach Südost. Ein Rand genau
     * auf einer 5°-Linie zählt nicht zur Nachbarkachel. Ungültige Werte (kaputter Kartenkopf) oder ein Gebiet über die
     * Datumsgrenze ergeben eine leere Liste statt eines Absturzes (Review PR #14).
     */
    fun tilesForArea(west: Double, south: Double, east: Double, north: Double): List<String> {
        val valid = listOf(south, north).all { it.isFinite() && it in -90.0..90.0 } &&
            listOf(west, east).all { it.isFinite() && it in -180.0..180.0 } && south <= north
        if (!valid || east < west) return emptyList() // Datumsgrenze kommt in der Eifel nicht vor
        val sw = area(forPoint(south, west))!!
        val ne = area(forPoint(maxOf(south, north - EDGE_DEG), maxOf(west, east - EDGE_DEG)))!!
        return (ne.south downTo sw.south step SIZE).flatMap { lat ->
            (sw.west..ne.west step SIZE).map { lon -> name(lon, lat) }
        }
    }

    /** Gebiet einer Kachel aus ihrem Namen, `null` bei ungültigem Namen. */
    fun area(name: String): TileArea? {
        val m = pattern.matchEntire(name) ?: return null
        val (ew, lon, ns, lat) = m.destructured
        val west = if (ew == "W") -lon.toInt() else lon.toInt()
        val south = if (ns == "S") -lat.toInt() else lat.toInt()
        if (west % SIZE != 0 || south % SIZE != 0 || west !in -180..(180 - SIZE) || south !in -90..(90 - SIZE)) return null
        return TileArea(west, south)
    }

    private fun name(west: Int, south: Int): String =
        (if (west < 0) "W${-west}" else "E$west") + "_" + (if (south < 0) "S${-south}" else "N$south")
}
