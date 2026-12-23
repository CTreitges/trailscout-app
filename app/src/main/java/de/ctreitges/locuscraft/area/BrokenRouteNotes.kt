package de.ctreitges.locuscraft.area

import de.ctreitges.locuscraft.routing.TileName
import de.ctreitges.locuscraft.routing.files.TileDownloader
import java.io.File
import java.io.IOException

/** Größe und Änderungszeit einer Datei; ändert sich eins davon, ist es eine andere Fassung. */
data class FileStamp(val bytes: Long, val modifiedMs: Long)

/**
 * Vermerk „Offline-Routen kaputt“ (`docs/design/data-and-guides.md` A.3). Der Planer nennt keine einzelne Datei, darum
 * merkt sich die App alle Gebiete der Route. Ein Vermerk gilt nicht mehr, sobald sich eine seiner Dateien ändert oder
 * fehlt; ein Gebiet fällt heraus, sobald eine Route hindurch gelingt.
 *
 * [file] = kleine Textdatei auf dem Handy, nicht in der Sicherung: je Zeile ein Vermerk, je Gebiet „Name Größe Zeit“.
 * [tileDir] = Ordner der Routing-Kacheln. Nicht auf dem Haupt-Thread aufrufen (liest Dateien).
 */
class BrokenRouteNotes(private val file: File, private val tileDir: File) {
    /** Die vorhandenen Dateien zu [tiles], vor dem Rechnen aufgenommen: Was währenddessen neu kommt, gilt nicht als kaputt. */
    fun stamps(tiles: Collection<String>): Map<String, FileStamp> = tiles.mapNotNull { tile -> stamp(tile)?.let { tile to it } }.toMap()

    /** Der Planer hat für diese Gebiete „kaputt“ gemeldet. */
    @Synchronized
    fun report(tiles: Map<String, FileStamp>) {
        if (tiles.isNotEmpty()) write((valid().filterNot { it.keys == tiles.keys } + tiles).takeLast(MAX_NOTES))
    }

    /** Eine Route durch diese Gebiete ist gelungen. */
    @Synchronized
    fun worked(tiles: Set<String>) {
        val before = read()
        if (before.any { note -> note.keys.any { it in tiles } }) write(before.map { it - tiles }.filter { it.isNotEmpty() })
    }

    /** Gebiete, die gerade als kaputt gelten. */
    @Synchronized
    fun broken(): Set<String> = valid().flatMap { it.keys }.toSet()

    private fun valid() = read().filter { note -> note.all { (tile, stamp) -> stamp(tile) == stamp } }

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
    }
}
