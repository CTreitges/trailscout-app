package de.ctreitges.locuscraft.ui.area

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import de.ctreitges.locuscraft.area.AreaData
import de.ctreitges.locuscraft.area.AreaDownloads
import de.ctreitges.locuscraft.area.AreaRegion
import de.ctreitges.locuscraft.area.NetworkKind
import de.ctreitges.locuscraft.area.PartKind
import de.ctreitges.locuscraft.area.PhoneMaps
import de.ctreitges.locuscraft.area.QueueState
import de.ctreitges.locuscraft.area.files.AreaQueue
import de.ctreitges.locuscraft.area.files.NetworkWatch
import de.ctreitges.locuscraft.elevation.files.ElevationData
import de.ctreitges.locuscraft.map.MapFiles
import de.ctreitges.locuscraft.map.MapImporter
import de.ctreitges.locuscraft.map.MapManager
import de.ctreitges.locuscraft.map.MapSource
import de.ctreitges.locuscraft.routing.files.RoutingData
import de.ctreitges.locuscraft.ui.brokenRouteNotes
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.withContext

/** Stand der Dateien für [region] samt dem Stand der Schlange und den laufenden Downloads, zu denen er gehört. */
class AreaReading(val region: AreaRegion, val data: AreaData, val queue: QueueState, val loads: Map<PartKind, RunningLoad>)

/**
 * Woher das Blatt „Daten für diese Gegend“ seine Werte nimmt. [changes] meldet, dass sich an Karten, Offline-Routen oder
 * Höhendaten etwas geändert hat; der Wert selbst zählt nicht. [read] liest Dateien und läuft darum nur auf [io].
 */
class AreaSource(
    val queue: AreaDownloads,
    private val changes: Flow<Any?>,
    private val loads: Flow<Map<PartKind, RunningLoad>>,
    private val read: (region: AreaRegion, unavailable: Set<String>) -> AreaData?,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** Hat die App gerade Internet? Beginnt mit dem Stand von jetzt. */
    val online: Flow<Boolean> = flowOf(true),
) {
    /**
     * Schlange, Downloads und Dateien immer zusammen: Kämen sie einzeln, stünde ein eben geladenes Teil kurz auf „Fehlt“.
     * Nur der Fortschritt läuft dazwischen weiter; endet der Download, bleibt sein letzter Wert bis zur nächsten Lesung.
     */
    fun readings(region: AreaRegion): Flow<AreaReading> =
        combine(files(region), loads, ::Pair).runningFold(null as AreaReading?) { shown, (reading, now) ->
            AreaReading(region, reading.data, reading.queue, reading.loads.mapValues { (kind, load) ->
                listOf(now[kind], shown?.loads?.get(kind)).firstOrNull { it?.download == load.download } ?: load
            })
        }.filterNotNull()

    /**
     * Eine Lesung je Änderung, nicht je Fortschritt. Erst wird der Stand von Schlange und Downloads gemerkt, dann gelesen:
     * Ist dort ein Teil fertig, liegt seine Datei schon da.
     */
    private fun files(region: AreaRegion): Flow<AreaReading> {
        val downloads = loads.distinctUntilChangedBy { all -> all.mapValues { it.value.download } }
        return combine(queue.state, queue.unavailable, changes, downloads) { _, _, _, running -> running }
            .conflate()
            .mapNotNull { running ->
                val state = queue.state.value
                val unavailable = queue.unavailable.value
                withContext(io) { read(region, unavailable) }?.let { AreaReading(region, it, state, running) }
            }
    }

    companion object {
        /** Liest beim ersten Mal den gespeicherten Plan der Schlange: nicht auf dem Haupt-Faden aufrufen. */
        fun of(
            context: Context, maps: MapManager, routing: RoutingData, elevation: ElevationData, queue: AreaDownloads = AreaQueue.get(context),
        ) = AreaSource(
            queue = queue,
            // Eine neu geladene Datei gleicher Größe ändert die Liste nicht; dann führt das Ende des Downloads zur Lesung.
            changes = snapshotFlow { listOf(routing.loaded, elevation.loaded, maps.maps, maps.oamParts, maps.active) },
            loads = combine(
                routing.owner, snapshotFlow { routing.progress }, elevation.owner, snapshotFlow { elevation.progress },
            ) { routingOwner, routingProgress, elevationOwner, elevationProgress ->
                mapOf(
                    PartKind.ROUTING to RunningLoad(routingOwner, routingProgress),
                    PartKind.ELEVATION to RunningLoad(elevationOwner, elevationProgress),
                )
            },
            read = { region, unavailable ->
                val dirs = MapImporter.dirs(context)
                AreaData.read(
                    region, PhoneMaps.read(dirs.pmtiles, dirs.oam, choiceOf(maps.active)), routing.dir, elevation.dir,
                    broken = brokenRouteNotes(context).broken(), unavailable = unavailable, nowMs = System.currentTimeMillis(),
                )
            },
            online = NetworkWatch(context).changes.map { it != NetworkKind.NONE },
        )

        /** Gespeicherte Wahl zur gezeigten Karte, wie [PhoneMaps] sie erwartet. */
        private fun choiceOf(active: MapSource?): String? = when (active) {
            is MapSource.OpenAndroMaps -> MapFiles.OAM_CHOICE
            is MapSource.Pmtiles -> active.name
            null -> null
        }
    }
}

/** Bis das Netz gemeldet ist, gilt es als da: „Kein Internet“ steht nie nur aus Vorsicht im Blatt. */
@Composable
internal fun AreaSource?.isOnline(): Boolean {
    val online by remember(this) { this?.online ?: flowOf(true) }.collectAsState(true)
    return online
}

/** Was das Blatt für [region] zeigt; null, solange noch gelesen wird. */
@Composable
internal fun AreaSource.viewOf(region: AreaRegion): AreaView? {
    val reading by remember(this, region) { readings(region) }.collectAsState(null)
    val current = reading?.takeIf { it.region === region } ?: return null
    return remember(current) { AreaView.of(region, current.data, current.queue, current.loads, queue.canLoadMaps) }
}
