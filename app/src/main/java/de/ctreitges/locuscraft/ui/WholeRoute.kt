package de.ctreitges.locuscraft.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.map.MapArea
import de.ctreitges.locuscraft.track.GeoPoint

/**
 * Fertige Route aus „Rundtour“, „Route hierher“ oder „Andere Strecke“ einmal ganz auf die Karte holen
 * ([PlannerController.wholeRoute]). Läuft gerade eine Navigation, bleibt die Karte bei ihr. Bestimmt der Nutzer die Stelle
 * gerade selbst ([mapPoint] mit dem Fadenkreuz oder das [pointForm] offen), bleibt sie dort stehen, auch danach: Sonst würde
 * sein Punkt woanders gespeichert, oder die Karte spränge von ihm weg.
 */
@Composable
internal fun ShowWholeRoute(
    planner: PlannerController,
    mapPoint: MapPointController,
    mapReady: Boolean,
    navigating: Boolean,
    pointForm: () -> Boolean,
    show: (List<GeoPoint>) -> Unit,
) {
    val route = planner.wholeRoute
    LaunchedEffect(route, mapReady) {
        if (route == null || !mapReady) return@LaunchedEffect
        if (!navigating) {
            // Erst wenn die Leiste mit dem Ergebnis steht, ist klar, wie viel Karte frei ist.
            repeat(SETTLE_FRAMES) { withFrameNanos {} }
            // Erst hier gefragt: Das Kreuz kann auch in diesen Bildern noch gekommen sein.
            if (!mapPoint.active && !pointForm()) show(route)
        }
        planner.wholeRouteShown()
    }
}

/**
 * Wo auf der Karte über der Leiste ([width] × [height]) eine ganze Linie Platz hat: neben Plus/Minus und Folgen, unter
 * der Statusleiste ([statusBar]) und der Reihe mit Nadel und Hinweis ([topRow] hoch), über Maßstab und Quellenangabe
 * ([sources]). Wird es knapp, darf sie erst unten dichter an die Leiste und dann zwischen Nadel und Knöpfe.
 */
internal fun Density.lineArea(width: Dp, height: Dp, statusBar: Dp, topRow: Dp, sources: Dp): MapArea {
    val underRow = statusBar + NEEDLE_TOP + topRow + LINE_EDGE
    val right = width - BESIDE_BUTTONS
    return when {
        height - underRow - sources >= ROOMY -> area(LINE_EDGE, underRow, right, height - sources)
        height - underRow - LINE_EDGE >= ENOUGH -> area(LINE_EDGE, underRow, right, height - LINE_EDGE)
        else -> {
            val edge = minOf(LINE_EDGE, (height - statusBar) / 4)
            area(BESIDE_BUTTONS, statusBar + edge, right, height - edge)
        }
    }
}

private fun Density.area(left: Dp, top: Dp, right: Dp, bottom: Dp) = MapArea(left.roundToPx(), top.roundToPx(), right.roundToPx(), bottom.roundToPx())

/** Ein Bild für die neue Leiste, eines für die Reihe mit dem Hinweis, eines als Reserve. */
private const val SETTLE_FRAMES = 3

/** Abstand der Linie zum Rand; die Kreise an Start und Ziel haben 14 dp Radius. */
private val LINE_EDGE = 24.dp

/** Nadel links und Knöpfe rechts: 56 breit, je 12 Abstand. */
private val BESIDE_BUTTONS = 80.dp
internal val NEEDLE_TOP = 8.dp
private val ROOMY = 160.dp
private val ENOUGH = 120.dp
