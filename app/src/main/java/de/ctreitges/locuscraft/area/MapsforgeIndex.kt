package de.ctreitges.locuscraft.area

import de.ctreitges.locuscraft.map.MapBounds
import de.ctreitges.locuscraft.map.MapsforgeHeader
import de.ctreitges.locuscraft.map.WebMercator
import de.ctreitges.locuscraft.track.GeoPoint
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.BufferUnderflowException
import java.nio.ByteBuffer

/**
 * Kopf und Kachel-Index einer `.map`-Datei: wann sie hergestellt wurde und wo wirklich Karte ist. Das Rechteck im Kopf
 * ist größer als die Karte; wo sie aufhört, sind die Kacheln fast leer (`docs/design/data-and-guides.md` A.5). Liest nur
 * den Kopf und wenige Byte je Stelle, ohne die Mapsforge-Bibliothek. Format: github.com/mapsforge/mapsforge,
 * docs/Specification-Binary-Map-File.md.
 */
internal class MapsforgeIndex private constructor(
    private val file: File,
    private val bounds: MapBounds,
    /** Tag der Herstellung in Millisekunden seit 1970. */
    val madeMs: Long,
    private val tiles: Tiles,
) {
    /** Die feinste Unterdatei: Kacheln auf Zoomstufe [zoom], ihr Verzeichnis ab Byte [indexAt], zusammen [bytes] lang. */
    private class Tiles(val zoom: Int, val indexAt: Long, val bytes: Long, bounds: MapBounds) {
        val columns = column(bounds.west, zoom)..column(bounds.east, zoom)
        val rows = row(bounds.north, zoom)..row(bounds.south, zoom)
        val wide = columns.last - columns.first + 1
        val count = wide.toLong() * (rows.last - rows.first + 1)
    }

    /** Ist hier Karte? Die Kachel an dieser Stelle oder eine ihrer Nachbarn hat Inhalt. */
    fun hasData(at: GeoPoint): Boolean {
        if (!bounds.contains(at)) return false
        val columns = around(column(at.lon, tiles.zoom), tiles.columns)
        return try {
            RandomAccessFile(file, "r").use { input ->
                around(row(at.lat, tiles.zoom), tiles.rows).any { row -> tileBytes(input, row, columns).any { it >= MIN_TILE_BYTES } }
            }
        } catch (_: IOException) {
            false
        }
    }

    private fun around(middle: Int, all: IntRange) = maxOf(middle - 1, all.first)..minOf(middle + 1, all.last)

    /** Größen der Kacheln [columns] in [row]: Jede reicht vom eigenen Versatz bis zum nächsten, die letzte bis ans Ende. */
    private fun tileBytes(input: RandomAccessFile, row: Int, columns: IntRange): List<Long> {
        val first = (row - tiles.rows.first).toLong() * tiles.wide + columns.first - tiles.columns.first
        val wanted = columns.count() + 1
        val entries = minOf(wanted.toLong(), tiles.count - first).toInt()
        val raw = ByteArray(entries * ENTRY_BYTES)
        input.seek(tiles.indexAt + first * ENTRY_BYTES)
        input.readFully(raw)
        val offsets = raw.asList().chunked(ENTRY_BYTES) { entry -> entry.fold(0L) { sum, byte -> (sum shl 8) or (byte.toLong() and 0xff) } and OFFSET_MASK }
        return (if (entries < wanted) offsets + tiles.bytes else offsets).zipWithNext { from, to -> to - from }
    }

    companion object {
        /** Ab dieser Größe zeigt eine Kachel etwas; gemessen an Rheinland-Pfalz, Berlin und Luxemburg. */
        private const val MIN_TILE_BYTES = 1000
        private const val ENTRY_BYTES = 5

        /** Das oberste Bit eines Eintrags heißt „nur Wasser“ und gehört nicht zum Versatz. */
        private const val OFFSET_MASK = 0x7f_ffff_ffffL

        private const val HEAD_SIZE_AT = 20
        private const val FILE_SIZE_AT = 28
        private const val MADE_AT = 36

        /** Die Kopfgröße zählt ab hier. */
        private const val HEAD_FROM = 24
        private const val MAX_HEAD_BYTES = 1_000_000
        private const val MAX_TILE_ZOOM = 20
        private const val DEBUG_FLAG = 0x80
        private const val DEBUG_BYTES = 16

        /** `null` = kaputt: Kopf oder Verzeichnis unlesbar, oder die Datei ist nicht so groß, wie der Kopf sagt. */
        fun read(file: File): MapsforgeIndex? = try {
            RandomAccessFile(file, "r").use { input ->
                val start = ByteArray(MapsforgeHeader.SIZE).also(input::readFully)
                val bounds = MapsforgeHeader.readBounds(start)
                val fixed = ByteBuffer.wrap(start)
                val restBytes = fixed.getInt(HEAD_SIZE_AT) - (MapsforgeHeader.SIZE - HEAD_FROM)
                if (bounds == null || fixed.getLong(FILE_SIZE_AT) != file.length() || restBytes !in 1..MAX_HEAD_BYTES) return null
                val rest = ByteBuffer.wrap(ByteArray(restBytes).also(input::readFully))
                finestTiles(rest, bounds, file.length())?.let { MapsforgeIndex(file, bounds, fixed.getLong(MADE_AT), it) }
            }
        } catch (_: IOException) {
            null
        } catch (_: BufferUnderflowException) {
            null
        }

        /** [head] = der Kopf ab Byte 60: Kachelgröße, Projektion, Zusatzfelder, Merkmale, dann die Tabelle der Unterdateien. */
        private fun finestTiles(head: ByteBuffer, bounds: MapBounds, fileBytes: Long): Tiles? {
            head.skip(2)
            head.skipText()
            val flags = head.get().toInt()
            if (flags and 0x40 != 0) head.skip(8) // Startpunkt
            if (flags and 0x20 != 0) head.skip(1) // Startzoom
            for (text in listOf(0x10, 0x08, 0x04)) if (flags and text != 0) head.skipText() // Sprache, Kommentar, Hersteller
            repeat(2) { repeat(head.getShort().toInt() and 0xffff) { head.skipText() } } // Merkmale der Punkte und Wege
            val debug = if (flags and DEBUG_FLAG != 0) DEBUG_BYTES else 0
            return List(head.get().toInt() and 0xff) {
                val zoom = head.get().toInt()
                head.skip(2) // kleinste und größte Zoomstufe
                val start = head.getLong()
                val bytes = head.getLong()
                if (zoom !in 0..MAX_TILE_ZOOM || start !in 0..fileBytes || bytes !in 0..fileBytes - start) return null
                Tiles(zoom, start + debug, bytes, bounds)
            }.maxByOrNull { it.zoom }?.takeIf { debug + it.count * ENTRY_BYTES <= it.bytes }
        }

        private fun ByteBuffer.skip(bytes: Int) {
            if (bytes !in 0..remaining()) throw BufferUnderflowException()
            position(position() + bytes)
        }

        /** Texte tragen ihre Länge vorn: je Byte 7 Bit, das niedrigste zuerst, das oberste Bit heißt „es folgt noch ein Byte“. */
        private fun ByteBuffer.skipText() {
            var length = 0
            var shift = 0
            do {
                val byte = get().toInt()
                length = length or ((byte and 0x7f) shl shift)
                shift += 7
            } while (byte and 0x80 != 0)
            skip(length)
        }

        private fun column(lon: Double, zoom: Int) = tile(WebMercator.x(lon), zoom)

        private fun row(lat: Double, zoom: Int) = tile(WebMercator.y(lat), zoom)

        private fun tile(world: Double, zoom: Int) = (1 shl zoom).let { (world * it).toInt().coerceIn(0, it - 1) }
    }
}
