package de.ctreitges.locuscraft.routing.files

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.ctreitges.locuscraft.NetworkState
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.map.MapFormat
import de.ctreitges.locuscraft.map.MapManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Laufender Download: [expectedBytes] ist `null`, bis der Server die Größe genannt hat. */
data class DownloadProgress(val name: String, val receivedBytes: Long, val expectedBytes: Long?)

/**
 * Verwaltung der Routing-Daten für die Einstellungen: geladene Kacheln, ein Download zur Zeit mit Fortschritt und
 * Abbrechen, Löschen. Lebt so lange wie der App-Prozess ([get]), damit ein Download das Drehen des Handys übersteht
 * und die neue Activity seinen Fortschritt sieht. [message] ist die letzte Rückmeldung für den Nutzer.
 *
 * [online]: hat das Gerät gerade geprüftes Internet? Nur dann ist eine gescheiterte Verbindung „kein Internet“, sonst
 * antwortet der Server nicht (TS-INTERNET); gefragt wird beim Fehler, nicht vorher.
 */
class RoutingData(
    context: Context,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    val dir: File = RoutingFiles.segmentDir(context),
    private val newDownloader: () -> TileDownloader = { TileDownloader(dir) },
    private val online: () -> Boolean = { NetworkState.isOnline(context) },
) {
    private val context = context.applicationContext

    var loaded by mutableStateOf(emptyMap<String, Long>())
        private set
    var progress by mutableStateOf<DownloadProgress?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    /** Downloader des laufenden Downloads; je Download ein neuer, damit ein frühes Abbrechen nicht verloren geht. */
    @Volatile
    private var running: TileDownloader? = null

    private val runningFor = MutableStateFlow<DownloadOwner?>(null)

    /** Für wen gerade geladen wird; null = frei. Lädt der Planer in `onDone` gleich die nächste Kachel, bleibt es durchgehend seins. */
    val owner: StateFlow<DownloadOwner?> = runningFor.asStateFlow()

    /** Die Schlange „Daten für diese Gegend“ lädt gerade, auch Höhendaten oder Karten; andere starten dann nichts. */
    var reserved by mutableStateOf(false)

    /** Beim Start der Activity: Reste abgebrochener Downloads löschen (nicht während eines Downloads), Liste lesen. */
    fun load() {
        if (progress == null) RoutingTiles.removeLeftovers(dir)
        refresh()
    }

    private fun refresh() {
        loaded = RoutingTiles.loaded(dir)
    }

    /**
     * Kachel laden; während ein Download läuft, wird ein zweiter ignoriert (Knöpfe sind dann gesperrt). [onDone] bekommt
     * das Ergebnis nach dem Aktualisieren der Liste (der Planer lädt so mehrere Kacheln nacheinander). Ist [reserved]
     * gesetzt, sagt die Meldung das, und das Ergebnis ist [TileDownload.Cancelled].
     */
    fun download(name: String, owner: DownloadOwner = DownloadOwner.SETTINGS, onDone: (TileDownload) -> Unit = {}) {
        if (progress != null) return
        if (reserved && owner != DownloadOwner.AREA) {
            message = context.getString(R.string.areaqueue_busy)
            return onDone(TileDownload.Cancelled)
        }
        progress = DownloadProgress(name, 0, null)
        message = null
        runningFor.value = owner
        val downloader = newDownloader().also { running = it }
        scope.launch {
            val result = try {
                withContext(io) {
                    downloader.download(name) { received, expected -> progress = DownloadProgress(name, received, expected) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // z. B. RuntimeException aus dem Netz-Stack: Meldung statt Absturz (Review PR #14)
                TileDownload.HttpError(-1)
            } finally {
                running = null
                progress = null
            }
            refresh()
            message = text(name, result)
            onDone(result)
            if (progress == null) runningFor.value = null
        }
    }

    /** Alte Rückmeldung vergessen (z. B. beim Öffnen des Planers, damit dort keine Meldung aus den Einstellungen steht). */
    fun clearMessage() {
        if (progress == null) message = null
    }

    /** Nur abbrechen, was [owner] selbst gestartet hat, auch vor dem Drehen; der Download eines anderen läuft weiter. */
    fun cancelOwn(owner: DownloadOwner) {
        if (runningFor.value == owner) cancel()
    }

    /** Laufenden Download abbrechen, gleich von wem (Knopf „Abbrechen“ neben dem Fortschritt); die halbe Datei verwirft der Downloader. */
    fun cancel() {
        running?.cancel()
    }

    /** Geladene Kachel löschen (nach Rückfrage in der Oberfläche); nicht die, die gerade lädt. */
    fun delete(name: String) {
        if (progress?.name == name) return
        val size = loaded[name] ?: return
        File(dir, name + TileDownloader.SUFFIX).delete()
        refresh()
        message = context.getString(R.string.routing_deleted, RoutingAreas.text(context.resources, name), MapFormat.size(size))
    }

    private fun text(name: String, result: TileDownload): String = when (result) {
        is TileDownload.Done -> context.getString(R.string.routing_loaded, RoutingAreas.text(context.resources, name), MapFormat.size(result.bytes))
        TileDownload.NotAvailable -> context.getString(R.string.routing_not_available)
        is TileDownload.NoSpace -> context.getString(
            R.string.routing_no_space, MapFormat.size(result.neededBytes), MapFormat.size(result.freeBytes),
        )
        is TileDownload.NoConnection ->
            context.getString(if (online()) R.string.routing_server_unreachable else R.string.routing_no_connection)
        is TileDownload.Interrupted -> context.getString(R.string.routing_interrupted)
        is TileDownload.BadSize, is TileDownload.HttpError -> context.getString(R.string.routing_server_error)
        is TileDownload.WriteFailed -> context.getString(R.string.routing_write_failed)
        TileDownload.Cancelled -> context.getString(R.string.routing_cancelled)
    }

    companion object {
        @Volatile
        private var instance: RoutingData? = null

        /** Eine Verwaltung je App-Prozess, Downloads laufen im Prozess-Bereich von [MapManager.processScope]. */
        fun get(context: Context): RoutingData = instance ?: synchronized(this) {
            instance ?: RoutingData(context.applicationContext, MapManager.processScope).also { instance = it }
        }
    }
}
