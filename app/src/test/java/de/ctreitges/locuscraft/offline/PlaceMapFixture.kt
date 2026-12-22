package de.ctreitges.locuscraft.offline

import org.mapsforge.core.util.MercatorProjection
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.math.abs

/**
 * Schreibt kleine, gültige Mapsforge-Karten (Version 3, eine Zoomgruppe) mit Punkten und Flächen, damit die Tests den
 * echten Mapsforge-Leser benutzen. Aufbau: github.com/mapsforge/mapsforge, docs/Specification-Binary-Map-File.md.
 */
object PlaceMapFixture {
    /** Ein Punkt der Karte; [tag] wie `place=town`, mehrere mit `;`, [name] null = ohne Namen, sichtbar ab [minZoom]. */
    class Poi(val tag: String, val name: String?, val lat: Double, val lon: Double, val minZoom: Int = 0) {
        val tags = tag.split(';').filter { it.isNotEmpty() } // leer: Punkt ohne Merkmale, wie in einem genullten Kartenstück
    }

    /** Eine Fläche mit den Ecken [ring] (Breite, Länge); [label] ist der Beschriftungspunkt, sonst null. */
    class Area(val tag: String, val name: String?, val ring: List<Pair<Double, Double>>, val label: Pair<Double, Double>? = null) {
        val tags = tag.split(';')
    }

    private const val BASE_ZOOM = 10
    private const val FILLER = "landuse=forest"

    /** Spalte und Zeile des Kartenblocks an dieser Stelle. */
    private fun block(lat: Double, lon: Double) =
        MercatorProjection.longitudeToTileX(lon, BASE_ZOOM.toByte()) to MercatorProjection.latitudeToTileY(lat, BASE_ZOOM.toByte())

    /**
     * Karte mit [pois] und [areas] im Gebiet 50,0–50,8° N, 6,5–7,5° O (Eifel) oder in [box] (Süd, West, Nord, Ost).
     * Mit [damage] bleiben Kopf und Verzeichnis heil, aber jedes Byte der Kartenblöcke hat diesen Wert; [damagedAt]
     * (Breite, Länge) beschränkt das auf den Block an dieser Stelle. [filler] Waldflächen füllen jeden Block ganz aus.
     */
    fun write(
        file: File,
        pois: List<Poi>,
        box: List<Double> = listOf(50.0, 6.5, 50.8, 7.5),
        areas: List<Area> = emptyList(),
        damage: Byte? = null,
        damagedAt: Pair<Double, Double>? = null,
        filler: Int = 0,
    ): File {
        val tags = Tags(pois.flatMap { it.tags }.distinct(), (areas.flatMap { it.tags } + FILLER).distinct())
        val body = subFile(pois, areas, tags, box, filler) { lat, lon -> damage.takeIf { damagedAt == null || block(damagedAt.first, damagedAt.second) == block(lat, lon) } }
        val fixed = head(0, 0, tags, box, body.size) // Länge des Kopfs hängt nicht von den Werten ab
        val fileSize = fixed.size.toLong() + body.size
        file.writeBytes(head(fixed.size, fileSize, tags, box, body.size) + body)
        return file
    }

    /** Merkmale im Kartenkopf, für Punkte und Flächen getrennt. */
    private class Tags(val poi: List<String>, val way: List<String>)

    private fun head(size: Int, fileSize: Long, tags: Tags, box: List<Double>, bodySize: Int): ByteArray = bytes {
        write("mapsforge binary OSM".toByteArray())
        writeInt(size - 24) // ab hier gezählt: ohne Kennung und ohne dieses Feld
        writeInt(3)
        writeLong(fileSize)
        writeLong(1_796_151_670_969)
        box.forEach { writeInt(Math.round(it * 1e6).toInt()) }
        writeShort(256)
        text("Mercator")
        writeByte(0) // keine Zusatzfelder
        for (list in listOf(tags.poi, tags.way)) {
            writeShort(list.size)
            list.forEach { text(it) }
        }
        writeByte(1) // eine Zoomgruppe
        writeByte(BASE_ZOOM)
        writeByte(0)
        writeByte(21)
        writeLong(size.toLong())
        writeLong(bodySize.toLong())
    }

    private fun subFile(pois: List<Poi>, areas: List<Area>, tags: Tags, box: List<Double>, filler: Int, damage: (Double, Double) -> Byte?): ByteArray {
        val z = BASE_ZOOM.toByte()
        val (south, west, north, east) = box
        val blocks = mutableListOf<ByteArray>()
        for (y in MercatorProjection.latitudeToTileY(north, z)..MercatorProjection.latitudeToTileY(south, z)) {
            for (x in MercatorProjection.longitudeToTileX(west, z)..MercatorProjection.longitudeToTileX(east, z)) {
                fun inside(lat: Double, lon: Double) = block(lat, lon) == x to y
                val (top, bottom) = MercatorProjection.tileYToLatitude(y.toLong(), z) to MercatorProjection.tileYToLatitude(y + 1L, z)
                val (left, right) = MercatorProjection.tileXToLongitude(x.toLong(), z) to MercatorProjection.tileXToLongitude(x + 1L, z)
                val fill = List(filler) { Area(FILLER, null, listOf(bottom to left, bottom to right, top to right, top to left)) }
                val mine = pois.filter { inside(it.lat, it.lon) }
                val touching = areas.filter { it.ring.any { (lat, lon) -> inside(lat, lon) } } + fill // steht in jeder berührten Kachel
                val data = if (mine.isEmpty() && touching.isEmpty()) ByteArray(0) else tile(mine, touching, tags, x, y)
                blocks += damage((top + bottom) / 2, (left + right) / 2)?.let { d -> ByteArray(data.size) { d } } ?: data
            }
        }
        return bytes {
            var offset = blocks.size * 5L
            for (b in blocks) { // Verzeichnis: 5 Byte je Kachel
                writeByte((offset shr 32).toInt())
                writeInt(offset.toInt())
                offset += b.size
            }
            blocks.forEach { write(it) }
        }
    }

    private fun tile(unsorted: List<Poi>, areas: List<Area>, tags: Tags, x: Int, y: Int): ByteArray = bytes {
        val north = Math.round(MercatorProjection.tileYToLatitude(y.toLong(), BASE_ZOOM.toByte()) * 1e6)
        val west = Math.round(MercatorProjection.tileXToLongitude(x.toLong(), BASE_ZOOM.toByte()) * 1e6)
        val pois = unsorted.sortedBy { it.minZoom }
        for (zoom in 0..21) { // Zahl der Punkte und Wege, die auf dieser Stufe dazukommen
            unsigned(pois.count { it.minZoom == zoom })
            unsigned(if (zoom == 0) areas.size else 0)
        }
        val data = bytes {
            for (p in pois) {
                signed((Math.round(p.lat * 1e6) - north).toInt())
                signed((Math.round(p.lon * 1e6) - west).toInt())
                writeByte((5 shl 4) or p.tags.size) // Ebene 0
                p.tags.forEach { unsigned(tags.poi.indexOf(it)) }
                writeByte(if (p.name == null) 0 else 0x80)
                p.name?.let { text(it) }
            }
        }
        unsigned(data.size) // Abstand zum ersten Weg
        write(data)
        areas.forEach { a ->
            val way = area(a, tags, north, west)
            unsigned(way.size)
            write(way)
        }
    }

    private fun area(a: Area, tags: Tags, north: Long, west: Long): ByteArray = bytes {
        writeShort(0xffff) // liegt in jeder Unterkachel
        writeByte((5 shl 4) or a.tags.size)
        a.tags.forEach { unsigned(tags.way.indexOf(it)) }
        writeByte((if (a.name == null) 0 else 0x80) or (if (a.label == null) 0 else 0x10))
        a.name?.let { text(it) }
        val nodes = (a.ring + a.ring.first()).map { (lat, lon) -> Math.round(lat * 1e6) to Math.round(lon * 1e6) }
        a.label?.let { (lat, lon) -> // vom ersten Knoten aus
            signed((Math.round(lat * 1e6) - nodes[0].first).toInt())
            signed((Math.round(lon * 1e6) - nodes[0].second).toInt())
        }
        unsigned(1) // ein Ring
        unsigned(nodes.size)
        var last = north to west
        for (n in nodes) {
            signed((n.first - last.first).toInt())
            signed((n.second - last.second).toInt())
            last = n
        }
    }

    private fun bytes(fill: DataOutputStream.() -> Unit): ByteArray =
        ByteArrayOutputStream().also { DataOutputStream(it).fill() }.toByteArray()

    private fun DataOutputStream.text(s: String) {
        val b = s.toByteArray()
        unsigned(b.size)
        write(b)
    }

    /** VBE-U: je Byte 7 Bit, das niedrigste zuerst, oberstes Bit = es folgt noch ein Byte. */
    private fun DataOutputStream.unsigned(value: Int) {
        var v = value
        while (v > 0x7f) {
            writeByte((v and 0x7f) or 0x80)
            v = v ushr 7
        }
        writeByte(v)
    }

    /** VBE-S: wie VBE-U, das letzte Byte trägt 6 Bit und das Vorzeichen. */
    private fun DataOutputStream.signed(value: Int) {
        var v = abs(value)
        while (v > 0x3f) {
            writeByte((v and 0x7f) or 0x80)
            v = v ushr 7
        }
        writeByte(if (value < 0) v or 0x40 else v)
    }
}
