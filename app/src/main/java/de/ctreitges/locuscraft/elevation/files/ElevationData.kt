package de.ctreitges.locuscraft.elevation.files

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.ctreitges.locuscraft.NetworkState
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.map.MapFormat
import de.ctreitges.locuscraft.map.MapManager
import de.ctreitges.locuscraft.routing.files.DownloadOwner
import de.ctreitges.locuscraft.routing.files.DownloadProgress
import de.ctreitges.locuscraft.elevation.DemDownload
import de.ctreitges.locuscraft.elevation.DemDownloader
import de.ctreitges.locuscraft.elevation.DemTile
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

/**
 * Verwaltung der Höhendaten für die Einstellungen, gebaut wie `RoutingData`: geladene Gebiete, ein Download zur Zeit mit
 * Fortschritt und Abbrechen, Löschen. Lebt so lange wie der App-Prozess ([get]). Nach jedem Laden und Löschen meldet
 * [onChanged], dass die Karte ihren Bergschatten neu zeichnen soll.
 */
class ElevationData(
    context: Context,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    val dir: File = dir(context),
    private val newDownloader: () -> DemDownloader = { DemDownloader(dir) },
    private val online: () -> Boolean = { NetworkState.isOnline(context) },
    private val onChanged: () -> Unit = MapManager::lookChanged,
) {
    private val context = context.applicationContext

    /** Geladene Gebiete (`N50E006`), nach Namen. */
    var loaded by mutableStateOf(emptyList<String>())
        private set
    var progress by mutableStateOf<DownloadProgress?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    /** Je Download ein neuer Downloader, damit ein frühes Abbrechen nicht verloren geht. */
    @Volatile
    private var running: DemDownloader? = null

    private val runningFor = MutableStateFlow<DownloadOwner?>(null)

    /** Für wen gerade geladen wird; null = frei. */
    val owner: StateFlow<DownloadOwner?> = runningFor.asStateFlow()

    /** Wie `RoutingData.reserved`: Die Schlange „Daten für diese Gegend“ lädt gerade, andere starten dann nichts. */
    var reserved by mutableStateOf(false)

    /** Beim Start der Activity: Ordner anlegen, Reste abgebrochener Downloads löschen (nicht während eines Downloads). */
    fun load() {
        dir.mkdirs()
        if (progress == null) DemTile.removeLeftovers(dir)
        loaded = DemTile.loaded(dir)
    }

    /**
     * Gebiet laden; während ein Download läuft, wird ein zweiter ignoriert (Knöpfe sind dann gesperrt). Ist [reserved]
     * gesetzt, sagt die Meldung das, und das Ergebnis für [onDone] ist [DemDownload.Cancelled].
     */
    fun download(name: String, owner: DownloadOwner = DownloadOwner.SETTINGS, onDone: (DemDownload) -> Unit = {}) {
        if (progress != null) return
        if (reserved && owner != DownloadOwner.AREA) {
            message = context.getString(R.string.areaqueue_busy)
            return onDone(DemDownload.Cancelled)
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
            } catch (e: Exception) { // z. B. RuntimeException aus dem Netz-Stack: Meldung statt Absturz
                DemDownload.HttpError(-1)
            } finally {
                running = null
                progress = null
            }
            loaded = DemTile.loaded(dir)
            message = text(name, result)
            if (result is DemDownload.Done) onChanged()
            onDone(result)
            if (progress == null) runningFor.value = null
        }
    }

    /** Nur abbrechen, was [owner] selbst gestartet hat; der Download eines anderen läuft weiter. */
    fun cancelOwn(owner: DownloadOwner) {
        if (runningFor.value == owner) cancel()
    }

    /** Laufenden Download abbrechen, gleich von wem; die halbe Datei verwirft der Downloader. */
    fun cancel() {
        running?.cancel()
    }

    /** Geladenes Gebiet löschen (nach Rückfrage in der Oberfläche); nicht das, das gerade lädt. */
    fun delete(name: String) {
        if (progress?.name == name || name !in loaded) return
        val deleted = DemTile.file(dir, name).delete()
        loaded = DemTile.loaded(dir)
        val area = ElevationAreas.text(context.resources, name)
        message = context.getString(if (deleted) R.string.view_dem_deleted else R.string.view_dem_delete_failed, area)
        if (deleted) onChanged()
    }

    private fun text(name: String, result: DemDownload): String = when (result) {
        is DemDownload.Done -> context.getString(R.string.view_dem_done, ElevationAreas.text(context.resources, name))
        DemDownload.NotAvailable -> context.getString(R.string.view_dem_not_available)
        is DemDownload.NoSpace ->
            context.getString(R.string.routing_no_space, MapFormat.size(result.neededBytes), MapFormat.size(result.freeBytes))
        is DemDownload.NoConnection ->
            context.getString(if (online()) R.string.view_dem_server_unreachable else R.string.routing_no_connection)
        is DemDownload.Interrupted -> context.getString(R.string.routing_interrupted)
        is DemDownload.Damaged -> context.getString(R.string.view_dem_damaged)
        is DemDownload.BadSize, is DemDownload.HttpError -> context.getString(R.string.routing_server_error)
        is DemDownload.WriteFailed -> context.getString(R.string.view_dem_write_failed)
        DemDownload.Cancelled -> context.getString(R.string.routing_cancelled)
    }

    companion object {
        @Volatile
        private var instance: ElevationData? = null

        fun dir(context: Context) = File(context.filesDir, "dem")

        /** Eine Verwaltung je App-Prozess, Downloads laufen im Prozess-Bereich von [MapManager.processScope]. */
        fun get(context: Context): ElevationData = instance ?: synchronized(this) {
            instance ?: ElevationData(context.applicationContext, MapManager.processScope).also { instance = it }
        }
    }
}
