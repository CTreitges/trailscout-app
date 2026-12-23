package de.ctreitges.locuscraft.ui.area

import de.ctreitges.locuscraft.area.AreaData
import de.ctreitges.locuscraft.area.AreaRegion
import de.ctreitges.locuscraft.area.Closing
import de.ctreitges.locuscraft.area.DataState
import de.ctreitges.locuscraft.area.LoadFailure
import de.ctreitges.locuscraft.area.LoadPart
import de.ctreitges.locuscraft.area.LoadPlan
import de.ctreitges.locuscraft.area.LoadSize
import de.ctreitges.locuscraft.area.MapCase
import de.ctreitges.locuscraft.area.MapPart
import de.ctreitges.locuscraft.area.MapRow
import de.ctreitges.locuscraft.area.PartKind
import de.ctreitges.locuscraft.area.QueuePhase
import de.ctreitges.locuscraft.area.QueueState
import de.ctreitges.locuscraft.area.TileRow
import de.ctreitges.locuscraft.routing.files.DownloadOwner
import de.ctreitges.locuscraft.routing.files.DownloadProgress

/** Was eine Zeile des Blatts gerade zeigt (`docs/design/data-and-guides.md` A.3 und A.4). */
sealed interface RowStand {
    /** Stand der Dateien; [sinceMs] nur bei „alt“. */
    data class OnPhone(val state: DataState, val sinceMs: Long? = null) : RowStand

    /** Karte M2: „Ist da, aber nicht ausgewählt“ */
    data object NotChosen : RowStand

    /** Karte M4 und M5: „Zeigt nur einen Teil dieser Gegend“ */
    data object ShowsPart : RowStand

    /** Karte M8: „Diese Gegend liegt nicht in Deutschland.“ */
    data object Abroad : RowStand

    /** [progress] fehlt beim Aufbau der Verbindung; [foreign] = wer sonst lädt, null = die eigene Schlange. */
    data class Loading(val progress: DownloadProgress?, val foreign: DownloadOwner? = null) : RowStand

    /** „Kommt gleich dran“ */
    data object Next : RowStand
    data object WaitsForWifi : RowStand
    data object WaitsForInternet : RowStand
    data class Failed(val failure: LoadFailure) : RowStand
}

/** Der eine Knopf einer Zeile. [loads] = geht ohne Internet nicht. */
enum class RowButton(val loads: Boolean = false) {
    LOAD(loads = true),
    RELOAD(loads = true),

    /** „Noch einmal“ nach einem Fehler: alles, was die Schlange noch offen hat. */
    AGAIN(loads = true),

    /** „Trotzdem laden“ bei „Wartet auf WLAN“; gilt für alles Offene. */
    ANYWAY,

    /** „Karte holen“, bis die App Karten selbst lädt. */
    GET_MAP,

    /** „Diese Karte zeigen“ */
    SHOW_MAP,

    /** „Karte im Browser holen“ */
    BROWSER,
}

/** Eine Zeile. [parts] = was „Laden“ holt, [size] gehört dazu; [mapPart] und [choice] nur bei der Karte. */
data class AreaRow(
    val kind: PartKind,
    val stand: RowStand,
    val button: RowButton? = null,
    val parts: List<LoadPart> = emptyList(),
    val size: LoadSize = LoadSize.NONE,
    val mapPart: MapPart? = null,
    val mapCase: MapCase? = null,
    val choice: String? = null,
)

/** Was der Knopf unter den Zeilen verspricht: nie mehr, als er lädt. */
enum class AllLabel { ALL, ROUTES_AND_ELEVATION, ROUTES, ELEVATION }

/** Was unter den drei Zeilen steht. */
sealed interface AreaFooter {
    data class LoadAll(val plan: LoadPlan, val label: AllLabel) : AreaFooter

    /** [elsewhere] = die Schlange lädt nur für eine andere Gegend. */
    data class Cancel(val elsewhere: Boolean) : AreaFooter
    data class Done(val closing: Closing) : AreaFooter

    /** Den Rest lädt gerade jemand anders; hier gibt es nichts zu tippen. */
    data object None : AreaFooter
}

/** Wer eine Datenart gerade lädt, von `RoutingData` und `ElevationData`. */
data class RunningLoad(val owner: DownloadOwner?, val progress: DownloadProgress?) {
    /** Welcher Download es ist, gleich wie weit er ist. */
    val download get() = owner to progress?.name
}

/** Das ganze Blatt als Werte. [isLoading] = die eigene Schlange kommt voran oder wartet nur auf einen anderen Download, nicht auf ein Netz. */
data class AreaView(val rows: List<AreaRow>, val footer: AreaFooter, val isLoading: Boolean = false) {
    /** Gibt es einen Knopf, der ohne Internet nicht geht? Nur dann steht „Kein Internet“ da. */
    val offersLoading: Boolean get() = footer is AreaFooter.LoadAll || rows.any { it.button?.loads == true }

    companion object {
        /**
         * [data] und [queue] müssen zusammengehören: Ist ein Teil in der Schlange fertig, kennt [data] die Datei schon. Reihenfolge der
         * Zeilen: Karte, Offline-Routen, Höhendaten.
         */
        fun of(region: AreaRegion, data: AreaData, queue: QueueState, loads: Map<PartKind, RunningLoad>, canLoadMaps: Boolean): AreaView {
            val mine = regionParts(region, data)
            val rows = listOf(
                mapRow(data.map, queue, loads[PartKind.MAP], canLoadMaps),
                tileRow(PartKind.ROUTING, region.routing, data.routing, queue, loads[PartKind.ROUTING]),
                tileRow(PartKind.ELEVATION, region.elevation, data.elevation, queue, loads[PartKind.ELEVATION]),
            )
            val anyway = rows.firstOrNull { it.button == RowButton.ANYWAY }
            return AreaView(
                rows.map { if (it.button == RowButton.ANYWAY && it !== anyway) it.copy(button = null) else it },
                footer(data, queue, mine, loads, canLoadMaps),
                isLoading = queue.phase == QueuePhase.LOADING || queue.phase == QueuePhase.WAITS_FOR_OTHER,
            )
        }

        private fun regionParts(region: AreaRegion, data: AreaData): Set<LoadPart> = buildSet {
            region.routing.forEach { add(LoadPart(PartKind.ROUTING, it)) }
            region.elevation.forEach { add(LoadPart(PartKind.ELEVATION, it)) }
            data.map.part?.let { add(LoadPart(PartKind.MAP, it.name)) }
        }

        private fun tileRow(kind: PartKind, names: List<String>, row: TileRow, queue: QueueState, load: RunningLoad?): AreaRow {
            val stand = queueStand(kind, names, row.toLoad, queue, load) ?: RowStand.OnPhone(row.state, row.sinceMs)
            val button = buttonFor(stand) ?: when ((stand as? RowStand.OnPhone)?.state) {
                DataState.MISSING, DataState.PARTIAL -> RowButton.LOAD
                DataState.BROKEN, DataState.OLD -> RowButton.RELOAD
                DataState.PRESENT, DataState.UNAVAILABLE, null -> null
            }
            return AreaRow(kind, stand, button, row.toLoad.map { LoadPart(kind, it) }, row.size)
        }

        private fun mapRow(row: MapRow, queue: QueueState, load: RunningLoad?, canLoadMaps: Boolean): AreaRow {
            val names = listOfNotNull(row.part?.name)
            val stand = queueStand(PartKind.MAP, names, names, queue, load) ?: when (row.case) {
                MapCase.NOT_CHOSEN -> RowStand.NotChosen
                MapCase.PARTIAL, MapCase.PARTIAL_ONLY -> RowStand.ShowsPart
                MapCase.ABROAD -> RowStand.Abroad
                MapCase.SHOWN, MapCase.BROKEN, MapCase.MISSING, MapCase.GERMAN_EDGE, MapCase.NOTHING_HERE -> RowStand.OnPhone(row.state, row.sinceMs)
            }
            val button = buttonFor(stand) ?: when {
                stand is RowStand.Loading || stand == RowStand.Next || stand == RowStand.WaitsForInternet -> null
                row.case == MapCase.NOT_CHOSEN -> RowButton.SHOW_MAP
                row.case == MapCase.ABROAD -> RowButton.BROWSER
                row.part == null -> null
                !canLoadMaps -> RowButton.GET_MAP
                row.state == DataState.BROKEN || row.state == DataState.OLD -> RowButton.RELOAD
                else -> RowButton.LOAD
            }
            return AreaRow(
                PartKind.MAP, stand, button, names.map { LoadPart(PartKind.MAP, it) },
                size = LoadSize(row.part?.zipBytes ?: 0), mapPart = row.part, mapCase = row.case, choice = row.choice,
            )
        }

        private fun buttonFor(stand: RowStand) = when (stand) {
            is RowStand.Failed -> RowButton.AGAIN
            RowStand.WaitsForWifi -> RowButton.ANYWAY
            else -> null
        }

        /** Was über den Dateien steht: ein Download, die Schlange oder ihr Fehler; null = nur der Stand der Dateien zählt. */
        private fun queueStand(kind: PartKind, names: List<String>, toLoad: List<String>, queue: QueueState, load: RunningLoad?): RowStand? {
            val foreign = load?.owner?.takeIf { it != DownloadOwner.AREA }
            val here = queue.part?.takeIf { it.kind == kind && it.name in names }
            return when {
                foreign != null && load.progress?.name in names -> RowStand.Loading(load.progress, foreign)
                queue.isRunning && queue.open.any { it.kind == kind && it.name in names } -> when (queue.phase) {
                    QueuePhase.LOADING -> if (here != null) RowStand.Loading(load?.progress?.takeIf { it.name == here.name }) else RowStand.Next
                    QueuePhase.WAITS_FOR_WIFI -> RowStand.WaitsForWifi
                    QueuePhase.WAITS_FOR_INTERNET -> RowStand.WaitsForInternet
                    QueuePhase.WAITS_FOR_OTHER, QueuePhase.IDLE, QueuePhase.STOPPED -> RowStand.Next
                }
                // Nur ein Fehler dieser Gegend, und nur solange das Teil noch fehlt.
                queue.phase == QueuePhase.STOPPED && queue.failure != null && here != null && here.name in toLoad -> RowStand.Failed(queue.failure)
                else -> null
            }
        }

        private fun footer(data: AreaData, queue: QueueState, mine: Set<LoadPart>, loads: Map<PartKind, RunningLoad>, canLoadMaps: Boolean): AreaFooter {
            if (queue.isRunning) return AreaFooter.Cancel(elsewhere = queue.open.none { it in mine })
            data.closing(canLoadMaps)?.let { return AreaFooter.Done(it) }
            fun foreign(kind: PartKind) = loads[kind]?.takeIf { it.owner != null && it.owner != DownloadOwner.AREA }?.progress?.name
            val plan = data.loadAll(canLoadMaps).run {
                copy(elevation = elevation - setOfNotNull(foreign(PartKind.ELEVATION)), routing = routing - setOfNotNull(foreign(PartKind.ROUTING)))
            }
            return if (plan.isEmpty) AreaFooter.None else AreaFooter.LoadAll(plan, label(data, plan))
        }

        /** „Alles laden“ nur, wenn danach auch bei der Karte nichts mehr zu holen ist. */
        private fun label(data: AreaData, plan: LoadPlan): AllLabel = when {
            plan.map != null || data.map.state.isHere || data.map.case == MapCase.PARTIAL_ONLY || data.map.case == MapCase.NOTHING_HERE -> AllLabel.ALL
            plan.elevation.isEmpty() -> AllLabel.ROUTES
            plan.routing.isEmpty() -> AllLabel.ELEVATION
            else -> AllLabel.ROUTES_AND_ELEVATION
        }
    }
}
