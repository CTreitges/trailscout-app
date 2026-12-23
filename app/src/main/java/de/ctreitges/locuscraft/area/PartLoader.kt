package de.ctreitges.locuscraft.area

import de.ctreitges.locuscraft.elevation.DemTile
import de.ctreitges.locuscraft.routing.files.DownloadOwner
import de.ctreitges.locuscraft.routing.files.TileDownloader
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/** Lädt eine Datenart für die Schlange [AreaDownloads]: Höhendaten, Offline-Routen, ab MAP-DOWNLOAD auch Karten. */
interface PartLoader {
    /** Für wen hier gerade geladen wird, auch für andere als die Schlange; null = frei. */
    val owner: StateFlow<DownloadOwner?>

    /** Was vom laufenden Download von [name] schon auf dem Handy liegt; 0, wenn etwas anderes oder nichts lädt. */
    fun receivedBytes(name: String): Long

    /** Vorhanden, nicht kaputt und nicht alt: Die Schlange überspringt es. */
    fun isHere(name: String): Boolean

    /** Lädt [name]; nur aufrufen, wenn [owner] null ist. */
    suspend fun load(name: String): PartResult

    /** Bricht nur ab, was die Schlange selbst lädt; [load] meldet dann [PartResult.Cancelled]. */
    fun cancelOwn()

    /** Die Schlange lädt gerade, auch eine andere Datenart: Planer, Rundtour und Einstellungen starten hier so lange nichts. */
    fun reserve(on: Boolean)
}

/** Netz aus Sicht der Kosten. [METERED] = kann Geld kosten, meist das mobile Netz. [NONE] = keins, oder Android sperrt es für die App. */
enum class NetworkKind { NONE, METERED, UNMETERED }

interface AreaNetwork {
    /** Für die Antwort auf einen Tipp. */
    fun now(): NetworkKind

    /** Jede Änderung, auch Beginn und Ende einer Sperre; beginnt mit dem Stand von jetzt und endet nie. */
    val changes: Flow<NetworkKind>

    /** Hat das Handy geprüftes Internet? Nur dann liegt eine gescheiterte Verbindung am Server. */
    fun online(): Boolean
}

/** Was schon da ist, nach denselben Regeln wie die Zeilen im Blatt ([TileRow], „Ist da“). */
internal object HereRule {
    fun elevation(dir: File, name: String): Boolean = DemTile.file(dir, name).length() == DemTile.HGT_BYTES

    /** [broken] = [BrokenRouteNotes.broken]; nach dem Neuladen gilt der Vermerk nicht mehr, und die Datei ist neu. */
    fun routing(dir: File, name: String, broken: Set<String>, nowMs: Long): Boolean {
        val file = File(dir, name + TileDownloader.SUFFIX)
        return file.isFile && name !in broken && !DataAge.isOld(file.lastModified(), DataAge.ROUTING_MONTHS, nowMs)
    }
}
