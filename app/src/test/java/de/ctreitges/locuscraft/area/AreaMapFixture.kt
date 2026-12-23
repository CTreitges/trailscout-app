package de.ctreitges.locuscraft.area

import de.ctreitges.locuscraft.map.MapBounds
import de.ctreitges.locuscraft.map.PmtilesFixture
import de.ctreitges.locuscraft.map.WebMercator
import de.ctreitges.locuscraft.track.GeoPoint
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.sinh

/**
 * Kartendateien für die Regeln der Zeile „Karte“: echter Kopf und echtes Kachel-Verzeichnis, die Kacheln selbst sind
 * Löcher in der Datei. Aufbau: github.com/mapsforge/mapsforge, docs/Specification-Binary-Map-File.md.
 */
internal object AreaMapFixture {
    private const val ZOOM = 12
    private const val FULL_TILE = 5_000

    /** So klein ist eine Kachel, wo die Karte Rheinland-Pfalz aufhört. */
    private const val EMPTY_TILE = 79

    /**
     * `.map`-Datei für [bounds], hergestellt am Tag [madeMs]. [isMap] sagt für die Mitte jeder Kachel, ob dort Karte ist,
     * [tileBytes] geht dem vor. [extras] = alle Zusatzfelder im Kopf und das Verzeichnis mit Prüfzeichen (Debug-Fassung).
     */
    fun openAndroMap(
        file: File,
        bounds: MapBounds,
        madeMs: Long,
        extras: Boolean = false,
        tileBytes: ((column: Int, row: Int) -> Int)? = null,
        isMap: (GeoPoint) -> Boolean = { true },
    ): File {
        val columns = tile(WebMercator.x(bounds.west))..tile(WebMercator.x(bounds.east))
        val rows = tile(WebMercator.y(bounds.north))..tile(WebMercator.y(bounds.south))
        val sizes = rows.flatMap { row ->
            columns.map { column -> tileBytes?.invoke(column - columns.first, row - rows.first) ?: if (isMap(middle(column, row))) FULL_TILE else EMPTY_TILE }
        }
        val index = bytes {
            if (extras) write("+++IndexStart+++".toByteArray())
            var offset = size() + sizes.size * 5L
            for (size in sizes) {
                writeByte((offset shr 32).toInt() or 0x80) // „nur Wasser“, gehört nicht zum Versatz
                writeInt(offset.toInt())
                offset += size
            }
        }
        val tilesEnd = index.size + sizes.sumOf { it.toLong() }
        val overview = 5L * 4 // eine zweite, gröbere Unterdatei steht davor, ohne brauchbares Verzeichnis
        val headBytes = head(0, 0, bounds, madeMs, extras, overview, tilesEnd).size
        val fileBytes = headBytes + overview + tilesEnd
        file.writeBytes(head(headBytes, fileBytes, bounds, madeMs, extras, overview, tilesEnd) + ByteArray(overview.toInt()) + index)
        RandomAccessFile(file, "rw").use { it.setLength(fileBytes) }
        return file
    }

    private fun head(size: Int, fileBytes: Long, bounds: MapBounds, madeMs: Long, extras: Boolean, overview: Long, tiles: Long) = bytes {
        write("mapsforge binary OSM".toByteArray())
        writeInt(size - 24)
        writeInt(5)
        writeLong(fileBytes)
        writeLong(madeMs)
        for (degrees in listOf(bounds.south, bounds.west, bounds.north, bounds.east)) writeInt(Math.round(degrees * 1e6).toInt())
        writeShort(256)
        text("Mercator")
        writeByte(if (extras) 0xfc else 0)
        if (extras) {
            writeLong(0)
            writeByte(12)
            text("de")
            text("Kommentar ".repeat(20)) // Länge braucht zwei Byte
            text("Test")
        }
        for (tags in listOf(listOf("place=town"), listOf("highway=path", "landuse=forest"))) {
            writeShort(tags.size)
            tags.forEach { text(it) }
        }
        writeByte(2)
        write(byteArrayOf(5, 0, 7))
        writeLong(size.toLong())
        writeLong(overview)
        write(byteArrayOf(ZOOM.toByte(), 8, 21))
        writeLong(size + overview)
        writeLong(tiles)
    }

    /** PMTiles-Karte für [bounds] mit Kacheln bis Zoomstufe [maxZoom]. */
    fun pmtiles(file: File, bounds: MapBounds, maxZoom: Int = 15): File {
        val head = PmtilesFixture.withBounds(bounds.west, bounds.south, bounds.east, bounds.north)
        ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN).putLong(64, 1_000)
        head[101] = maxZoom.toByte()
        file.writeBytes(head)
        RandomAccessFile(file, "rw").use { it.setLength(61_746) }
        return file
    }

    private fun tile(world: Double) = (world * (1 shl ZOOM)).toInt()

    private fun middle(column: Int, row: Int) = GeoPoint(
        lat = Math.toDegrees(atan(sinh(PI * (1 - 2 * (row + 0.5) / (1 shl ZOOM))))),
        lon = (column + 0.5) / (1 shl ZOOM) * 360 - 180,
    )

    private fun bytes(fill: DataOutputStream.() -> Unit): ByteArray = ByteArrayOutputStream().also { DataOutputStream(it).fill() }.toByteArray()

    private fun DataOutputStream.text(text: String) {
        val raw = text.toByteArray()
        if (raw.size > 0x7f) writeByte((raw.size and 0x7f) or 0x80)
        writeByte(if (raw.size > 0x7f) raw.size shr 7 else raw.size)
        write(raw)
    }
}
