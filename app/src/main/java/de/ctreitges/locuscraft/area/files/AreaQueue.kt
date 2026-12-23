package de.ctreitges.locuscraft.area.files

import android.content.Context
import de.ctreitges.locuscraft.area.AreaDownloads
import de.ctreitges.locuscraft.area.BrokenRouteNotes
import de.ctreitges.locuscraft.area.HereRule
import de.ctreitges.locuscraft.area.LoadPlanFile
import de.ctreitges.locuscraft.area.PartKind
import de.ctreitges.locuscraft.area.PartLoader
import de.ctreitges.locuscraft.area.PartResult
import de.ctreitges.locuscraft.area.asPart
import de.ctreitges.locuscraft.elevation.files.ElevationData
import de.ctreitges.locuscraft.map.MapManager
import de.ctreitges.locuscraft.routing.files.DownloadOwner
import de.ctreitges.locuscraft.routing.files.RoutingData
import de.ctreitges.locuscraft.ui.brokenRouteNotes
import kotlinx.coroutines.CompletableDeferred
import java.io.File

/** Android-Seite der Schlange „Daten für diese Gegend“: eine [AreaDownloads] je App-Prozess über [RoutingData] und [ElevationData]. */
object AreaQueue {
    @Volatile
    private var instance: AreaDownloads? = null

    /** Beim ersten Aufruf liest die Schlange ihren gespeicherten Plan, lädt aber noch nichts. */
    fun get(context: Context): AreaDownloads = instance ?: synchronized(this) {
        instance ?: create(context.applicationContext).also { instance = it }
    }

    /** Der Plan liegt im Ordner ohne Sicherung: Auf einem neuen Handy wäre er falsch. */
    internal fun create(app: Context) = AreaDownloads(
        scope = MapManager.processScope,
        loaders = mapOf(
            PartKind.ELEVATION to ElevationParts(ElevationData.get(app)),
            PartKind.ROUTING to RoutingParts(RoutingData.get(app), brokenRouteNotes(app)),
        ),
        network = NetworkWatch(app),
        planFile = LoadPlanFile(File(app.noBackupFilesDir, LoadPlanFile.FILE_NAME)),
        freeBytes = app.filesDir::getUsableSpace,
    )
}

/**
 * Offline-Routen für die Schlange. [isHere] liest den Vermerk „kaputt“ auf dem Haupt-Thread: höchstens zwanzig kurze Zeilen,
 * nur nach einem Tipp und zwischen zwei Teilen.
 */
internal class RoutingParts(private val routing: RoutingData, private val notes: BrokenRouteNotes) : PartLoader {
    override val owner get() = routing.owner
    override fun receivedBytes(name: String): Long = routing.progress?.takeIf { it.name == name }?.receivedBytes ?: 0

    override fun isHere(name: String) = HereRule.routing(routing.dir, name, notes.broken(), System.currentTimeMillis())

    override suspend fun load(name: String): PartResult {
        val result = CompletableDeferred<PartResult>()
        routing.download(name, DownloadOwner.AREA) { result.complete(it.asPart()) }
        return result.await()
    }
    override fun cancelOwn() = routing.cancelOwn(DownloadOwner.AREA)
    override fun reserve(on: Boolean) { routing.reserved = on }
}

/** Höhendaten für die Schlange. */
internal class ElevationParts(private val elevation: ElevationData) : PartLoader {
    override val owner get() = elevation.owner
    override fun receivedBytes(name: String): Long = elevation.progress?.takeIf { it.name == name }?.receivedBytes ?: 0
    override fun isHere(name: String) = HereRule.elevation(elevation.dir, name)
    override suspend fun load(name: String): PartResult {
        val result = CompletableDeferred<PartResult>()
        elevation.download(name, DownloadOwner.AREA) { result.complete(it.asPart()) }
        return result.await()
    }
    override fun cancelOwn() = elevation.cancelOwn(DownloadOwner.AREA)
    override fun reserve(on: Boolean) { elevation.reserved = on }
}
