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
 * Gemeinsame Regel für „Route hierher“ (Suche, „In der Nähe“, Ziel-Leiste) und „Zum Auto“: Der Weg beginnt immer am Standort. Ist schon etwas
 * geplant, auch für die Navigation weggelegt, wird vorher gefragt. Vorher ersetzte der Knopf still das letzte Ziel,
 * und die Route begann am alten Start (Prüfer TF-FIND). Messen und Rundtour enden erst, wenn der Weg wirklich kommt.
 */
class RouteFromHere(private val planner: PlannerController, private val works: WorkSwitch, private val hint: StartHint) {
    private var pending by mutableStateOf<(() -> Unit)?>(null)
    val asking: Boolean get() = pending != null

    /** Weg von [here] nach [to]; [then] folgt nur, wenn er wirklich in den Planer kommt, danach der Hinweis auf einen alten Start ([StartHint]). */
    fun start(to: GeoPoint, here: GeoPoint, inexactToo: Boolean = false, then: () -> Unit) {
        val text = hint.capture(inexactToo) // zu genau dieser Position, auch wenn die Rückfrage dauert
        val go = {
            works.toPlanner {
                planner.routeFrom(here, to)
                then()
                hint.show(here, text())
            }
        }
        // Fragt schon das Messen, reicht das: „Rückgängig“ holt auch dann den alten Plan zurück.
        if (planner.plan.points.isEmpty() || works.asksFirst) go() else pending = go
    }

    /**
     * Hat der offene Plan nur seinen Start („Als Start“), wird [to] ohne Frage das Ziel: Es geht nichts verloren. false =
     * kein solcher Plan. Gilt nicht für „Zum Auto“, das immer am Standort [here] beginnt.
     */
    fun completeLoneStart(to: GeoPoint, here: GeoPoint?, then: () -> Unit): Boolean {
        val start = planner.plan.points.singleOrNull()?.takeIf { planner.active } ?: return false
        works.toPlanner {
            planner.useAsDestination(to, here = null, showWhole = true)
            then()
            hint.showForKept(start, here)
        }
        return true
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
