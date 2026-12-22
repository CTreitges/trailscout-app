package de.ctreitges.locuscraft.offline

import de.ctreitges.locuscraft.track.GeoPoint
import org.mapsforge.core.model.Tag
import org.mapsforge.core.model.Tile
import org.mapsforge.core.util.MercatorProjection
import org.mapsforge.map.reader.MapFile
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.CheckedInputStream
import java.util.zip.CheckedOutputStream

/** Art eines Orts, von groß nach klein; [tag] ist der OSM-Wert von `place`. Die Reihenfolge steht so in der Indexdatei. */
enum class PlaceKind(val tag: String) {
    CITY("city"),
    TOWN("town"),
    VILLAGE("village"),
    SUBURB("suburb"),
    QUARTER("quarter"),
    HAMLET("hamlet"),
}

/** Ein Ort aus der Offline-Karte. */
data class MapPlace(val name: String, val kind: PlaceKind, val point: GeoPoint)

/**
 * Alle Orte der Karten; [unreadable] sind Karten, die sich nicht lesen ließen (R30), die übrigen gelten trotzdem.
 * [withoutPlaces] sind Karten, in denen kein einziger Ort gefunden wurde: „In dieser Karte wurden keine Orte gefunden“.
 * Das kann eine Karte ohne Orte sein oder eine mit zerstörten Kartenblöcken, denn Mapsforge meldet solche Blöcke nicht.
 */
data class IndexedPlaces(
    val places: List<MapPlace>,
    val unreadable: List<File>,
    val withoutPlaces: List<File> = emptyList(),
)

/**
 * Ortsliste aus den OpenAndroMaps-Karten (`.map`) für die Suche ohne Internet (Bedrohungsmodell R30–R35). Der erste
 * Aufbau liest die ganze Karte und dauert Sekunden; das Ergebnis liegt danach je Karte als kleine Datei in [dir] (Cache).
 * Die Karte wird mit einem eigenen Leser geöffnet, nie mit dem des Kartenmotors.
 *
 * Blockiert; im Hintergrund mit `runInterruptible` aufrufen, dann endet ein Abbruch den Aufbau sofort.
 *
 * Quelle: Mapsforge 0.25.0, `MapFile.readPoiData`; Spezifikation docs/Specification-Binary-Map-File.md.
 */
class PlaceIndex(
    private val dir: File,
    private val maxTiles: Long = MAX_TILES,
    private val maxPlaces: Int = MAX_PLACES,
) {
    /**
     * true, wenn [load] für diese Karten nichts mehr aufbauen muss (sonst vorher einen Hinweis zeigen). Für Karten aus
     * `unreadable` und `withoutPlaces` bleibt es false, sie werden bei jedem [load] neu versucht.
     */
    fun isReady(maps: List<File>): Boolean = maps.all { indexFile(it).isFile }

    /**
     * Orte aus [maps]; fehlende, veraltete oder beschädigte Indexdateien werden neu gebaut. [onProgress] bekommt den
     * Fortschritt des Aufbaus über alle Karten in Prozent (0–100), auf dem aufrufenden Thread.
     *
     * @throws InterruptedException wenn der Thread unterbrochen wird; eine halbe Indexdatei bleibt nicht zurück.
     */
    fun load(maps: List<File>, onProgress: (Int) -> Unit = {}): IndexedPlaces {
        removeStale(maps)
        val places = mutableListOf<MapPlace>()
        val unreadable = mutableListOf<File>()
        val withoutPlaces = mutableListOf<File>()
        maps.forEachIndexed { i, map ->
            val file = indexFile(map)
            val found = read(file) ?: build(map) { onProgress(((i + it) * 100 / maps.size).toInt()) }
                ?.also { if (it.isNotEmpty()) write(file, it) }
            when {
                found == null -> unreadable += map
                found.isEmpty() -> withoutPlaces += map
                else -> places += found
            }
        }
        return IndexedPlaces(places, unreadable, withoutPlaces)
    }

    /** Name aus einer Prüfsumme über Name, Größe und Stand: Der Kartenname steuert keinen Pfad (R34). */
    private fun indexFile(map: File): File {
        val key = "${map.name}:${map.length()}:${map.lastModified()}".toByteArray()
        val hash = MessageDigest.getInstance("SHA-256").digest(key).take(HASH_BYTES).joinToString("") { "%02x".format(it) }
        return File(dir, PREFIX + hash + SUFFIX)
    }

    /** Orte einer Karte oder null, wenn sie nicht lesbar oder ihr Gebiet zu groß ist. */
    private fun build(map: File, onProgress: (Double) -> Unit): List<MapPlace>? = try {
        val reader = MapFile(map, LANGUAGE)
        try {
            readPlaces(reader, onProgress)
        } finally {
            reader.close()
        }
    } catch (e: InterruptedException) {
        throw e
    } catch (e: Exception) { // fremde Datei: MapFileException, Pufferfehler, unmögliche Koordinaten … (R30)
        if (Thread.interrupted()) throw InterruptedException() // ein Abbruch ist keine kaputte Karte
        null
    } catch (e: OutOfMemoryError) { // Mapsforge legt alle Punkte einer Kachel an, bevor [maxPlaces] greift (R31)
        null
    }

    private fun readPlaces(reader: MapFile, onProgress: (Double) -> Unit): List<MapPlace>? {
        val box = reader.boundingBox()
        val columns = MercatorProjection.longitudeToTileX(box.minLongitude, ZOOM)..MercatorProjection.longitudeToTileX(box.maxLongitude, ZOOM)
        val rows = MercatorProjection.latitudeToTileY(box.maxLatitude, ZOOM)..MercatorProjection.latitudeToTileY(box.minLatitude, ZOOM)
        val columnCount = columns.last - columns.first + 1
        if (columnCount.toLong() * (rows.last - rows.first + 1) > maxTiles) return null
        val places = LinkedHashSet<MapPlace>() // Mapsforge kann denselben Ort in zwei Kacheln nennen
        var failed = false
        for (x in columns) {
            onProgress((x - columns.first).toDouble() / columnCount)
            for (y in rows) {
                val result = reader.readPoiData(Tile(x, y, ZOOM, TILE_SIZE))
                // Danach prüfen: Eine Unterbrechung schließt den Dateikanal, und Mapsforge meldet das nur als null.
                if (Thread.interrupted()) throw InterruptedException()
                if (result == null) failed = true
                result?.pois?.forEach { poi -> place(poi.tags, poi.position.latitude, poi.position.longitude)?.let(places::add) }
                if (places.size >= maxPlaces) return places.take(maxPlaces)
            }
        }
        onProgress(1.0)
        return if (failed && places.isEmpty()) null else places.toList()
    }

    private fun place(tags: List<Tag>, lat: Double, lon: Double): MapPlace? {
        val value = tags.firstOrNull { it.key == "place" }?.value ?: return null
        val kind = PlaceKind.entries.firstOrNull { it.tag == value } ?: return null
        val name = cleanName(tags.firstOrNull { it.key == "name" }?.value.orEmpty())
        if (name.isEmpty() || lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        return MapPlace(name, kind, GeoPoint(lat, lon))
    }

    /** Liste aus der Indexdatei oder null, wenn sie fehlt oder beschädigt ist (R32). */
    private fun read(file: File): List<MapPlace>? = try {
        val sum = CheckedInputStream(BufferedInputStream(file.inputStream()), CRC32())
        DataInputStream(sum).use { input ->
            if (input.readInt() != FORMAT) return null
            val count = input.readInt()
            if (count !in 1..maxPlaces) return null
            val places = List(count) {
                val kind = PlaceKind.entries[input.readByte().toInt()]
                val point = GeoPoint(input.readInt() / MICRO, input.readInt() / MICRO)
                MapPlace(input.readUTF(), kind, point)
            }
            val expected = sum.checksum.value
            if (input.readLong() == expected) places else null
        }
    } catch (e: IOException) {
        null
    } catch (e: IndexOutOfBoundsException) { // unbekannte Ortsart
        null
    }

    /** Erst Zwischendatei, dann umbenennen. Klappt das nicht (Speicher voll), wird beim nächsten Mal neu gebaut. */
    private fun write(file: File, places: List<MapPlace>) {
        var part: File? = null
        try {
            dir.mkdirs()
            part = File.createTempFile(PREFIX, PART, dir)
            val sum = CheckedOutputStream(BufferedOutputStream(part.outputStream()), CRC32())
            DataOutputStream(sum).use { out ->
                out.writeInt(FORMAT)
                out.writeInt(places.size)
                for (p in places) {
                    out.writeByte(p.kind.ordinal)
                    out.writeInt(Math.round(p.point.lat * MICRO).toInt())
                    out.writeInt(Math.round(p.point.lon * MICRO).toInt())
                    out.writeUTF(p.name)
                }
                out.writeLong(sum.checksum.value)
            }
            Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (e: IOException) {
            part?.delete()
        }
    }

    /** Listen gelöschter oder ersetzter Karten und liegen gebliebene Zwischendateien weg. */
    private fun removeStale(maps: List<File>) {
        val current = maps.map { indexFile(it).name }.toSet()
        val old = System.currentTimeMillis() - PART_MAX_AGE_MS
        dir.listFiles { f -> f.name.startsWith(PREFIX) }.orEmpty()
            .filter { if (it.name.endsWith(PART)) it.lastModified() < old else it.name !in current }
            .forEach { it.delete() }
    }

    companion object {
        /**
         * Erst ab Zoom 13 nennt die OpenAndroMaps-Karte auch Weiler. Rheinland-Pfalz, 01.12.2026: Zoom 11 rund
         * 5 900 Orte ohne Weiler und mit wenigen Ortsteilen, Zoom 13 rund 9 500.
         */
        private const val ZOOM: Byte = 13
        private const val TILE_SIZE = 256
        private const val LANGUAGE = "de"

        /** Ganz Deutschland sind bei Zoom 13 rund 60 000 Kacheln. */
        const val MAX_TILES = 400_000L
        const val MAX_PLACES = 200_000
        const val MAX_NAME = 80

        private const val PREFIX = "places-"
        private const val SUFFIX = ".idx"
        private const val PART = ".part"
        private const val PART_MAX_AGE_MS = 24 * 60 * 60 * 1000L
        private const val HASH_BYTES = 12
        private const val MICRO = 1e6

        /** Kennung „TSP“ und Fassung des Formats; bei jeder Änderung an Format, [ZOOM] oder [PlaceKind] erhöhen. */
        private const val FORMAT = 0x54535001

        /** Ohne Steuer- und unsichtbare Zeichen (Richtungsmarken) und gekürzt, ohne ein Zeichenpaar zu trennen (R33). */
        internal fun cleanName(raw: String): String {
            val visible = raw.codePoints().toArray().filter { Character.getType(it) !in HIDDEN }
            return visible.take(MAX_NAME).joinToString("") { String(Character.toChars(it)) }.trim()
        }

        private val HIDDEN = listOf(Character.CONTROL, Character.FORMAT, Character.SURROGATE, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR)
            .map { it.toInt() }.toSet()
    }
}
