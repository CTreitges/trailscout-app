package de.ctreitges.locuscraft.area

import de.ctreitges.locuscraft.routing.Route
import de.ctreitges.locuscraft.routing.RouteResult
import de.ctreitges.locuscraft.routing.TileCheck
import de.ctreitges.locuscraft.routing.TileName
import de.ctreitges.locuscraft.routing.files.RoutingTiles
import de.ctreitges.locuscraft.routing.files.TileDownloader
import java.io.File
import java.io.IOException

/** Größe und Änderungszeit einer Datei; ändert sich eins davon, ist es eine andere Fassung. */
data class FileStamp(val bytes: Long, val modifiedMs: Long)

/**
 * Vermerk „Offline-Routen kaputt“ (`docs/design/data-and-guides.md` A.3): das Gebiet, das die Engine nennt, sonst die,
 * die sich nicht öffnen lassen ([Attempt]). Jedes Gebiet zählt für sich: Es fällt heraus, sobald sich seine Datei ändert
 * oder fehlt oder eine Route hindurch gelingt. Die anderen Gebiete des Vermerks bleiben kaputt.
 *
 * [file] = kleine Textdatei auf dem Handy, nicht in der Sicherung: je Zeile ein Vermerk, je Gebiet „Name Größe Zeit“.
 * [tileDir] = Ordner der Routing-Kacheln. Nicht auf dem Haupt-Thread aufrufen (liest Dateien).
 */
class BrokenRouteNotes(private val file: File, private val tileDir: File) {
    /**
     * Vor einer Berechnung aufrufen, danach [Attempt.finished]. [near] = Gebiete, durch die der Weg führen kann, samt
     * Umkreis ([TileName.tilesNear]).
     */
    fun attempt(near: List<String>) = Attempt(near, stamps(RoutingTiles.loaded(tileDir).keys))

    /** Eine Berechnung; [before] = alle Gebiete auf dem Handy, bevor sie begann. */
    inner class Attempt internal constructor(private val near: List<String>, private val before: Map<String, FileStamp>) {
        /** Merkt sich das Ergebnis. Bei kaputten Daten nennt der Rückgabewert genau die vermerkten Gebiete zum Neuladen. */
        fun finished(result: RouteResult): RouteResult {
            if (result !is RouteResult.BrokenTiles) return result.also { if (it is RouteResult.Success) worked(it.route) }
            val named = TileName.fromBrokenMessage(result.detail)?.takeIf { it in before }
            val tiles = if (named != null) listOf(named) else unnamed()
            report(before.filterKeys { it in tiles })
            return result.copy(tiles = tiles)
        }

        /**
         * Die Gebiete, die sich nicht öffnen lassen, zuerst nur die in der Nähe: Auf der Suche nach dem besten Weg öffnet
         * die Engine auch Nachbarn weit neben der Luftlinie (gemessen: 17 km). Lassen sich alle öffnen, liegt der Schaden
         * weiter hinten in einer Datei; dann zählen alle in der Nähe.
         */
        private fun unnamed(): List<String> {
            val loaded = near.filter { it in before }
            return unopenable(loaded).ifEmpty { unopenable(before.keys - loaded.toSet()) }.ifEmpty { loaded }
        }

        private fun unopenable(tiles: Collection<String>) = tiles.filterNot { TileCheck.opens(File(tileDir, it + TileDownloader.SUFFIX)) }

        fun worked(route: Route) {
            this@BrokenRouteNotes.worked(route.points.mapTo(HashSet()) { TileName.forPoint(it.lat, it.lon) })
        }
    }

    /** Die vorhandenen Dateien zu [tiles], vor dem Rechnen aufgenommen: Was währenddessen neu kommt, gilt nicht als kaputt. */
    fun stamps(tiles: Collection<String>): Map<String, FileStamp> = tiles.mapNotNull { tile -> stamp(tile)?.let { tile to it } }.toMap()

    /**
     * Der Planer hat für diese Gebiete „kaputt“ gemeldet. Kam eins davon während der Rechnung neu, kann es das kaputte
     * gewesen sein: Dann wird keins vermerkt, und die nächste Rechnung sagt es genau.
     */
    fun report(tiles: Map<String, FileStamp>): Unit = synchronized(LOCK) {
        if (tiles.isNotEmpty() && unchanged(tiles) == tiles) write((valid().filterNot { it.keys == tiles.keys } + tiles).takeLast(MAX_NOTES))
    }

    /** Eine Route durch diese Gebiete ist gelungen. */
    fun worked(tiles: Set<String>): Unit = synchronized(LOCK) {
        val before = read()
        if (before.any { note -> note.keys.any { it in tiles } }) write(before.map { it - tiles }.filter { it.isNotEmpty() })
    }

    /** Gebiete, die gerade als kaputt gelten. */
    fun broken(): Set<String> = synchronized(LOCK) { valid().flatMap { it.keys }.toSet() }

    private fun valid() = read().map(::unchanged).filter { it.isNotEmpty() }

    private fun unchanged(note: Map<String, FileStamp>) = note.filter { (tile, stamp) -> stamp(tile) == stamp }

    private fun stamp(tile: String): FileStamp? =
        File(tileDir, tile + TileDownloader.SUFFIX).takeIf { TileName.isValid(tile) && it.isFile }?.let { FileStamp(it.length(), it.lastModified()) }

    /** Unlesbare Zeilen fallen weg: Ohne Vermerk meldet der Planer die Daten beim nächsten Mal wieder. */
    private fun read(): List<Map<String, FileStamp>> = try {
        if (file.isFile) file.readLines().mapNotNull(::decode) else emptyList()
    } catch (_: IOException) {
        emptyList()
    }

    private fun decode(line: String): Map<String, FileStamp>? = line.split(';').associate { entry ->
        val parts = entry.split(' ')
        val bytes = parts.getOrNull(1)?.toLongOrNull() ?: return null
        val modifiedMs = parts.getOrNull(2)?.toLongOrNull() ?: return null
        parts[0] to FileStamp(bytes, modifiedMs)
    }

    /** Erst daneben schreiben, dann umbenennen: Das Blatt liest nie eine halbe Datei. */
    private fun write(notes: List<Map<String, FileStamp>>) {
        val part = File(file.path + ".part")
        try {
            part.writeText(notes.joinToString("\n") { note -> note.entries.joinToString(";") { (tile, stamp) -> "$tile ${stamp.bytes} ${stamp.modifiedMs}" } })
            if (!part.renameTo(file)) part.delete()
        } catch (_: IOException) { // Speicher voll: Der Vermerk fehlt dann nur
            part.delete()
        }
    }

    companion object {
        const val FILE_NAME = "broken-routes.txt"
        private const val MAX_NOTES = 20

        /** Planer und Führung schreiben mit je einem eigenen Objekt dieselbe Datei. */
        private val LOCK = Any()
    }
}
