package de.ctreitges.locuscraft.ui

import android.os.Bundle
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.measure.MeasureState
import de.ctreitges.locuscraft.planner.OffRoad
import de.ctreitges.locuscraft.planner.PlanFormat
import de.ctreitges.locuscraft.planner.RoutePlan
import de.ctreitges.locuscraft.track.GeoPoint

/** „Strecke messen“: offen oder zu und die angetippten Punkte; zeichnet auf der Ebene des Planers, nie zugleich mit ihm. */
class MeasureController(private val showPlan: (route: List<GeoPoint>, offRoad: List<OffRoad>, plan: RoutePlan?) -> Unit) {
    var active by mutableStateOf(false)
        private set
    var state by mutableStateOf(MeasureState())
        private set

    fun open() {
        active = true
        render()
    }

    /** „Fertig“: Die Messlinie verschwindet ohne Rückfrage. */
    fun close() {
        if (!active) return
        active = false
        state = MeasureState()
        showPlan(emptyList(), emptyList(), null)
    }

    /** Tippen auf die Karte; ist in der Leiste etwas aufgeklappt ([closePanel]), klappt es nur das zu (wie im Planer). */
    fun tapMap(point: GeoPoint, closePanel: (() -> Unit)?) {
        if (closePanel != null) return closePanel()
        state = state.tap(point)
        render()
    }

    fun undo() {
        state = state.undo()
        render()
    }

    /** Die Punkte gehen als Plan mit: Sonst wäre der erste Tipp auf der Karte nicht zu sehen. */
    private fun render() = showPlan(emptyList(), state.lines, RoutePlan(state.points))

    fun saveState(out: Bundle) {
        if (!active) return
        out.putDoubleArray(KEY_LAT, state.points.map { it.lat }.toDoubleArray())
        out.putDoubleArray(KEY_LON, state.points.map { it.lon }.toDoubleArray())
    }

    fun restoreState(saved: Bundle?) {
        val lat = saved?.getDoubleArray(KEY_LAT) ?: return
        val lon = saved.getDoubleArray(KEY_LON) ?: return
        state = MeasureState(lat.zip(lon, ::GeoPoint))
        open()
    }

    private companion object {
        const val KEY_LAT = "measure.lat"
        const val KEY_LON = "measure.lon"
    }
}

/** Messen in der Leiste (map-screen.md §2.3): Entfernung, darunter Rückgängig · Fertig; der rechte Platz bleibt leer. */
@Composable
fun measureWork(state: MeasureState, onUndo: () -> Unit, onDone: () -> Unit): BarWork = BarWork(
    id = MEASURE_WORK,
    left = BarPlace(R.drawable.ic_undo, stringResource(R.string.panel_undo), enabled = state.canUndo, tinted = true, onClick = onUndo),
    middle = BarPlace(
        R.drawable.ic_check, stringResource(R.string.planner_done), stringResource(R.string.rtui_measure_done_spoken),
        tinted = true, onClick = onDone,
    ),
    right = null,
    tapHint = stringResource(if (state.points.isEmpty()) R.string.rtui_measure_tap_first else R.string.rtui_measure_tap_next),
    line = {
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            Text(
                when (state.points.size) {
                    0 -> stringResource(R.string.rtui_measure_first)
                    1 -> stringResource(R.string.rtui_measure_next)
                    else -> stringResource(R.string.rtui_measure_length, PlanFormat.distance(state.lengthM))
                },
                style = MaterialTheme.typography.titleMedium,
            )
        }
    },
    details = { Text(stringResource(R.string.rtui_measure_about), style = MaterialTheme.typography.bodyLarge) },
)

private const val MEASURE_WORK = "work-measure"
