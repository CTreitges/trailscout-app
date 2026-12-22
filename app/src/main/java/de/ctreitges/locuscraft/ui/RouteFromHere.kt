package de.ctreitges.locuscraft.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.components.TsConfirmDialog

/**
 * Gemeinsame Regel für „Route hierher“ (Suche) und „Zum Auto“: Der Weg beginnt immer am Standort. Ist schon etwas
 * geplant, auch für die Navigation weggelegt, wird vorher gefragt. Vorher ersetzte der Knopf still das letzte Ziel,
 * und die Route begann am alten Start (Prüfer TF-FIND). Messen und Rundtour enden erst, wenn der Weg wirklich kommt.
 */
class RouteFromHere(private val planner: PlannerController, private val works: WorkSwitch) {
    private var pending by mutableStateOf<(() -> Unit)?>(null)
    val asking: Boolean get() = pending != null

    /** Weg von [here] nach [to]; [then] folgt nur, wenn er wirklich in den Planer kommt. */
    fun start(to: GeoPoint, here: GeoPoint, then: () -> Unit) {
        val go = {
            works.toPlanner {
                planner.routeFrom(here, to)
                then()
            }
        }
        // Fragt schon das Messen, reicht das: „Rückgängig“ holt auch dann den alten Plan zurück.
        if (planner.plan.points.isEmpty() || works.asksFirst) go() else pending = go
    }

    fun replace() {
        val go = pending
        pending = null
        go?.invoke()
    }

    fun keep() {
        pending = null
    }
}

@Composable
fun RouteFromHereDialog(route: RouteFromHere) {
    if (!route.asking) return
    TsConfirmDialog(
        title = stringResource(R.string.parking_replace_title),
        text = stringResource(R.string.parking_replace_text),
        confirmLabel = stringResource(R.string.parking_replace),
        onConfirm = route::replace,
        onDismiss = route::keep,
        dismissLabel = stringResource(R.string.parking_replace_keep),
    )
}
