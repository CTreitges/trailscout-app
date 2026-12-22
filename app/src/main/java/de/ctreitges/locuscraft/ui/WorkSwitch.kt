package de.ctreitges.locuscraft.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.routing.files.RoutingData
import de.ctreitges.locuscraft.track.GeoPoint

/**
 * Wechsel zwischen Planen, Rundtour und Messen: nie zwei zugleich, sie teilen sich Tippen und Kartenebene
 * (map-screen.md §2.4). Was verloren ginge, wird vorher erfragt.
 */
class WorkSwitch(
    private val planner: PlannerController,
    private val round: RoundTripController,
    private val measure: MeasureController,
    /** Das Fadenkreuz liegt über jeder Arbeit: Es endet, wenn eine neue beginnt, sonst wäre sie nicht zu sehen. */
    private val mapPoint: MapPointController,
) {
    /** Eine der drei ist offen; das Tippen auf die Karte gehört dann ihr. */
    val active: Boolean get() = planner.active || measure.active || round.active

    /** Was nach „Messen beenden?“ geschieht; null = keine Rückfrage offen. */
    var afterMeasuring by mutableStateOf<(() -> Unit)?>(null)
        private set

    /** Zum Planer ([then] öffnet ihn): „Route planen“, „Route hierher“, „Als Start“. */
    fun toPlanner(then: () -> Unit) {
        mapPoint.close()
        leaveMeasuring {
            round.close()
            then()
        }
    }

    /**
     * „Route hierher“ an einem Treffer aus Suche oder „In der Nähe“; [then] plant oder nennt den fehlenden Start. Ohne
     * möglichen Start läuft die offene Arbeit weiter: Es gibt nichts, wofür sie enden müsste.
     */
    fun routeTo(point: GeoPoint, here: () -> GeoPoint?, then: () -> Unit) =
        if (planner.canRouteTo(point, here())) toPlanner(then) else then()

    /**
     * Die offene Arbeit für die Leiste. Eigene Funktion, weil `targetWork(…) ?: when { … }` beim Wechsel zum Ziel die
     * Karte ein zweites Mal einhängte und abstürzte (WorkSwitchTest).
     */
    @Composable
    fun openWork(routing: RoutingData, plannerActions: PlannerActions): BarWork? = when {
        planner.active -> plannerWork(
            planner.view(routing).copy(searchingRound = round.searchingAnother, anotherRound = round.offersAnother),
            plannerActions,
        )
        measure.active -> measureWork(measure.state, measure::undo, measure::close)
        round.active -> roundWork(round.view(), round.actions())
        else -> null
    }

    /** Messen oder Rundtour steht in der Leiste; nur dann gehört ihnen die Zurück-Taste. */
    val otherShown: Boolean get() = !planner.active && (measure.active || round.active)

    /** Zurück-Taste beim Messen oder bei der Rundtour. */
    fun backFromOther() = when {
        measure.active -> measure.close()
        round.state == RoundState.Searching -> round.cancelSearch()
        else -> round.close()
    }

    fun toRound() {
        mapPoint.close()
        if (round.active) return
        leaveMeasuring { planner.requestClose(then = round::open) }
    }

    fun toMeasure() {
        mapPoint.close()
        if (measure.active) return
        round.close()
        // Ein für die Navigation weggelegter Plan stört nicht: Er kommt erst nach ihr und nach dem Messen wieder.
        if (planner.active) planner.requestClose(then = measure::open) else measure.open()
    }

    private fun leaveMeasuring(then: () -> Unit) {
        if (measure.active && measure.state.points.size >= 2) {
            afterMeasuring = then
        } else {
            measure.close()
            then()
        }
    }

    fun endMeasuring() {
        val then = afterMeasuring
        afterMeasuring = null
        measure.close()
        then?.invoke()
    }

    fun keepMeasuring() {
        afterMeasuring = null
    }
}

@Composable
fun WorkSwitchDialog(switch: WorkSwitch) {
    if (switch.afterMeasuring == null) return
    EndDialog(
        title = stringResource(R.string.rtui_measure_end_title),
        text = stringResource(R.string.rtui_measure_end_text),
        keepLabel = stringResource(R.string.rtui_measure_keep),
        endLabel = stringResource(R.string.rtui_measure_end),
        onKeep = switch::keepMeasuring,
        onEnd = switch::endMeasuring,
    )
}
