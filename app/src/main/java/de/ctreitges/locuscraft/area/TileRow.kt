package de.ctreitges.locuscraft.area

import de.ctreitges.locuscraft.elevation.DemTile
import de.ctreitges.locuscraft.routing.files.TileDownloader
import java.io.File

/**
 * Zeile „Offline-Routen“ oder „Höhendaten“ für eine Gegend. [toLoad] = was der Knopf der Zeile holt: was fehlt oder
 * kaputt ist, bei „alt“ die alten Gebiete, sonst nichts. [size] gehört zu [toLoad]. [sinceMs] steht nur bei „alt“:
 * der älteste Stand.
 */
data class TileRow(val state: DataState, val toLoad: List<String>, val size: LoadSize, val sinceMs: Long? = null) {
    companion object {
        /**
         * Offline-Routen aus den Dateien in [dir]. [broken] = vom Planer als kaputt gemeldet ([BrokenRouteNotes]),
         * [unavailable] = der Server hat sie nicht (404).
         */
        fun routing(region: AreaRegion, dir: File, broken: Set<String>, unavailable: Set<String>, nowMs: Long): TileRow {
            fun file(tile: String) = File(dir, tile + TileDownloader.SUFFIX)
            val row = of(region.routing, AreaSizes::routing) { tile ->
                when {
                    !file(tile).isFile -> if (tile in unavailable) DataState.UNAVAILABLE else DataState.MISSING
                    tile in broken -> DataState.BROKEN
                    DataAge.isOld(file(tile).lastModified(), DataAge.ROUTING_MONTHS, nowMs) -> DataState.OLD
                    else -> DataState.PRESENT
                }
            }
            return if (row.state == DataState.OLD) row.copy(sinceMs = row.toLoad.minOf { file(it).lastModified() }) else row
        }

        /** Höhendaten aus den Dateien in [dir]; sie altern nicht. */
        fun elevation(region: AreaRegion, dir: File, unavailable: Set<String>): TileRow {
            val loaded = DemTile.loaded(dir)
            val broken = DemTile.broken(dir)
            return of(region.elevation, AreaSizes::elevation) { area ->
                when (area) {
                    in loaded -> DataState.PRESENT
                    in broken -> DataState.BROKEN
                    in unavailable -> DataState.UNAVAILABLE
                    else -> DataState.MISSING
                }
            }
        }

        /** Aus dem Stand je Gebiet der Stand der Zeile: Was der Nutzer beheben kann, geht vor. */
        private fun of(names: List<String>, size: (List<String>) -> LoadSize, stateOf: (String) -> DataState): TileRow {
            val states = names.associateWith(stateOf)
            fun named(vararg wanted: DataState) = names.filter { states[it] in wanted }
            val state = when {
                DataState.BROKEN in states.values -> DataState.BROKEN
                DataState.MISSING in states.values -> if (states.values.any { it.isHere }) DataState.PARTIAL else DataState.MISSING
                DataState.OLD in states.values -> DataState.OLD
                DataState.PRESENT in states.values -> DataState.PRESENT
                else -> DataState.UNAVAILABLE
            }
            val toLoad = if (state == DataState.OLD) named(DataState.OLD) else named(DataState.BROKEN, DataState.MISSING)
            return TileRow(state, toLoad, size(toLoad))
        }
    }
}
