package de.ctreitges.locuscraft.ui.area

import androidx.compose.runtime.snapshotFlow
import de.ctreitges.locuscraft.area.AreaRegion
import de.ctreitges.locuscraft.map.MapPosition
import de.ctreitges.locuscraft.share.GeoBox
import de.ctreitges.locuscraft.track.GeoPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.ceil
import kotlin.math.log2

/** Welche Gegend das Blatt „Daten für diese Gegend“ meint (`docs/design/data-and-guides.md` A.2). */
internal class AreaFinder(
    private val hasMap: () -> Boolean,
    /** Compose-Zustand: Die Karte steht. */
    private val isReady: () -> Boolean,
    private val visibleBox: () -> GeoBox?,
    private val position: () -> MapPosition?,
    private val setPosition: (MapPosition) -> Unit,
    private val here: () -> GeoPoint?,
) {
    /** Der sichtbare Ausschnitt, ohne Karte ein Feld um den Standort. Null = beides fehlt, dann muss der Nutzer wählen. */
    suspend fun find(): AreaRegion? {
        if (hasMap()) {
            awaitMap()
            visible()?.let { return it }
        }
        return here()?.let { AreaRegion.around(it.lat, it.lon) }
    }

    /**
     * „Näher heran“: Die Kartenmitte bleibt, die längere Kante wird höchstens 1,0 Grad. Mehrere Schritte, weil sich die
     * Breite nicht genau mit dem Zoom ändert und OpenAndroMaps nur ganze Stufen kennt und sonst stehen bliebe. Macht die
     * Karte nicht mit, gilt ein Feld um die Mitte von [from]: Der Knopf tut immer etwas.
     */
    suspend fun closer(from: AreaRegion): AreaRegion {
        awaitMap()
        repeat(CLOSER_STEPS) { step ->
            val region = visible() ?: return@repeat
            if (!region.isTooLarge) return region
            val now = position() ?: return@repeat
            val more = log2(maxOf(region.box.north - region.box.south, region.box.lonSpan) / CLOSER_EDGE_DEG)
            setPosition(now.copy(zoom = now.zoom + if (step < EXACT_STEPS) more else ceil(more)))
        }
        return visible()?.takeIf { !it.isTooLarge } ?: AreaRegion.around(from.centerLat, from.centerLon)
    }

    /** Gleich nach dem Start und nach dem Drehen lädt die Karte noch, ihre Kamera steht dann woanders. */
    private suspend fun awaitMap() {
        withTimeoutOrNull(READY_MS) { snapshotFlow(isReady).first { it } }
    }

    private fun visible() = visibleBox()?.let(AreaRegion::visible)

    private companion object {
        const val READY_MS = 3_000L
        const val CLOSER_STEPS = 5
        const val EXACT_STEPS = 2

        /** Knapp unter [AreaRegion.MAX_EDGE_DEG]: So reicht meist ein Schritt. */
        const val CLOSER_EDGE_DEG = 0.98
    }
}
