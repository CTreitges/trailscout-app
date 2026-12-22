package de.ctreitges.locuscraft.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import de.ctreitges.locuscraft.ui.components.LocalHelp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.coordinates.CoordinateError
import de.ctreitges.locuscraft.coordinates.CoordinateFormat
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.components.TsFormScaffold
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.theme.TsDimens

@StringRes
fun CoordinateError.message(): Int = when (this) {
    CoordinateError.EMPTY -> R.string.coordinates_error_empty
    CoordinateError.UNKNOWN_CHARACTER -> R.string.coordinates_error_character
    CoordinateError.NOT_TWO_VALUES -> R.string.coordinates_error_two
    CoordinateError.BAD_FORMAT -> R.string.coordinates_error_format
    CoordinateError.MINUTES -> R.string.coordinates_error_minutes
    CoordinateError.SECONDS -> R.string.coordinates_error_seconds
    CoordinateError.HEMISPHERE -> R.string.coordinates_error_hemisphere
    CoordinateError.LATITUDE -> R.string.coordinates_error_latitude
    CoordinateError.LONGITUDE -> R.string.coordinates_error_longitude
}

/**
 * „Koordinaten eingeben“: ein großes Feld (Tastatur gleich offen), Beispiele darunter, Fehlertext am Feld statt der
 * Beispiele (vorgelesen); „Auf Karte zeigen“ bzw. die Eingabetaste prüfen, „Abbrechen“ und der Pfeil oben schließen.
 * Muster für [TsFormScaffold].
 */
@Composable
fun CoordinateEntryScreen(coords: CoordinatesController, modifier: Modifier = Modifier, onJump: (GeoPoint) -> Unit) {
    CoordinateEntryScreen(
        input = coords.input,
        error = coords.error,
        onInput = coords::edit,
        onShow = { coords.submit()?.let(onJump) },
        onCancel = coords::closeEntry,
        modifier = modifier,
    )
}

@Composable
fun CoordinateEntryScreen(
    input: String,
    error: CoordinateError?,
    onInput: (String) -> Unit,
    onShow: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = remember { FocusRequester() }
    val help = LocalHelp.current
    // Neu aufgebaut unter der offenen Hilfe: Die Tastatur bliebe sonst über ihr stehen.
    LaunchedEffect(Unit) { if (help?.isOpen != true) focus.requestFocus() }
    TsFormScaffold(
        title = stringResource(R.string.coordinates_title),
        onCancel = onCancel,
        onSave = onShow,
        modifier = modifier,
        saveLabel = stringResource(R.string.coordinates_show),
        cancelLabel = stringResource(R.string.coordinates_cancel),
        help = HelpPlace.COORDINATES,
    ) {
        OutlinedTextField(
            value = input,
            onValueChange = onInput,
            label = { Text(stringResource(R.string.coordinates_label)) },
            isError = error != null,
            // Fehler oben, die Beispiele bleiben darunter stehen — gerade nach einem Fehler braucht man sie (App-Prüfung F11).
            supportingText = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (error != null) {
                        Text(
                            stringResource(error.message()),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                        )
                    }
                    Text(
                        stringResource(R.string.coordinates_examples),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            singleLine = true,
            textStyle = MaterialTheme.typography.titleLarge,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Text,
                imeAction = ImeAction.Go,
            ),
            keyboardActions = KeyboardActions(onGo = { onShow() }),
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
        )
    }
}

/** Markiertes Ziel als Ziel der Route übernehmen. Fehlt ein Start, bleibt es markiert und die Leiste nennt den Grund. */
internal fun routeToTarget(coords: CoordinatesController, planner: PlannerController, here: GeoPoint?): Boolean {
    val point = coords.target ?: return false
    if (!planner.useAsDestination(point, here)) {
        coords.noStart()
        return false
    }
    coords.clearTarget()
    return true
}

/**
 * „Route hierher“ an einem Treffer und in der Ziel-Leiste: Route vom Standort nach der Regel von [RouteFromHere]; ein
 * einzelner Start im Planer bekommt sein Ziel. Ohne beides bleibt alles, wie es ist, und der Treffer wird das markierte
 * Ziel mit dem Hinweis, dass ein Start fehlt. [then] folgt danach, mit false bei fehlendem Start, und gar nicht bei „Alte behalten“.
 */
internal fun routeToPlace(
    point: GeoPoint,
    name: String?,
    coords: CoordinatesController,
    route: RouteFromHere,
    here: GeoPoint?,
    then: (routed: Boolean) -> Unit,
) {
    val routed = {
        coords.routed()
        then(true)
    }
    when {
        route.completeLoneStart(point, here, routed) -> Unit
        here != null -> route.start(point, here, then = routed)
        else -> {
            coords.showFound(point, name)
            coords.noStart()
            then(false)
        }
    }
}

/**
 * „Route planen“ aus dem Menü: Ein markiertes Ziel kommt mit in den Plan, statt verloren zu gehen (Befund K8). Fehlt
 * der Standort, geht der Planer trotzdem auf und das Ziel wartet, bis ein Start gesetzt ist ([settleHeldTarget]).
 * [hint] sagt, wenn der Plan an einem alten Standort beginnt.
 */
internal fun planFromMenu(coords: CoordinatesController, planner: PlannerController, here: GeoPoint?, hint: StartHint) {
    if (routeToTarget(coords, planner, here)) {
        hint.showForKept(planner.plan.points.first(), here)
        return
    }
    coords.holdTarget()
    planner.open()
}

/**
 * Weggelegtes Ziel: Sobald der Planer einen Start hat, wird es sein Ziel. Nimmt „Rückgängig“ den Start zurück, wartet es
 * wieder; endet der Planer ohne Start, ist es wieder markiert. Wer Ziel und Start löscht, bekommt es nicht zurück.
 */
internal fun settleHeldTarget(coords: CoordinatesController, planner: PlannerController) {
    val held = coords.held ?: return
    val takenAt = coords.heldTakenAt
    when {
        // Weggelegt für eine Navigation: Der Plan kommt samt „Rückgängig“ wieder.
        planner.suspended -> Unit
        !planner.active -> coords.returnHeld()
        planner.plan.points.isEmpty() -> if (takenAt != null && planner.undoSteps <= takenAt) coords.heldTakenAt = null
        // Plan im Ganzen geladen: „Rückgängig“ führt nicht mehr zum leeren Plan.
        !planner.canUndo -> coords.dropHeld()
        takenAt == null -> {
            // Zwei Punkte: Der Plan hat schon ein anderes Ziel.
            if (planner.plan.points.size == 1) planner.completeStart(held)
            coords.heldTakenAt = planner.undoSteps - 1
        }
    }
}

/** Der Hinweis auf einen alten oder ungenauen Start geht und kommt mit der Route, die dort beginnt ([StartHint.settle]). */
@Composable
internal fun SettleStartHint(hint: StartHint, planner: PlannerController, round: RoundTripController) {
    val waiting = planner.routeStart
    val start = round.searchStart ?: waiting
    val canUndo = planner.canUndo
    LaunchedEffect(hint.current, start, waiting, canUndo) { hint.settle(start, waiting, canUndo) }
}

/** Ziel-Leiste mit Planer; null ohne markiertes Ziel. [onUsed] nach der Übernahme in den Planer. */
@Composable
fun targetWork(
    coords: CoordinatesController,
    planner: PlannerController,
    route: RouteFromHere,
    navigating: Boolean,
    here: () -> GeoPoint?,
    onUsed: () -> Unit,
    onSavePoint: (GeoPoint, String?) -> Unit,
    onDirection: (GeoPoint, String?) -> Unit,
    /** Wechsel zum Planer für „Als Start“: beendet vorher Messen oder Rundtour, falls nötig mit Rückfrage ([WorkSwitch]). */
    toPlanner: (then: () -> Unit) -> Unit = { it() },
): BarWork? {
    val point = coords.target ?: return null
    val label = coords.label
    return targetWork(
        point = point,
        label = label,
        noStart = coords.notice == CoordinateNotice.NO_START,
        navigating = navigating,
        actions = TargetActions(
            onStart = {
                toPlanner {
                    coords.clearTarget()
                    onUsed()
                    planner.useAsStart(point)
                }
            },
            onDestination = { routeToPlace(point, label, coords, route, here()) { routed -> if (routed) onUsed() } },
            onClose = coords::clearTarget,
            // Das Ziel bleibt, bis der Punkt gespeichert ist ([newPointSaved]).
            onSavePoint = { onSavePoint(point, label) },
            onDirection = { onDirection(point, label) },
        ),
    )
}

/** Was die Ziel-Leiste auslöst. */
data class TargetActions(
    val onStart: () -> Unit = {},
    val onDestination: () -> Unit = {},
    val onClose: () -> Unit = {},
    val onSavePoint: () -> Unit = {},
    val onDirection: () -> Unit = {},
)

/**
 * Suchtreffer oder eingegebene Koordinaten in der Leiste (map-screen.md §2.3): Name, darunter die Koordinaten, rechts
 * „Schließen“; Plätze Als Start · Route hierher (beim Navigieren „Neues Ziel“) · Mehr.
 */
@Composable
fun targetWork(point: GeoPoint, label: String?, noStart: Boolean, navigating: Boolean, actions: TargetActions): BarWork = BarWork(
    id = TARGET_WORK,
    left = BarPlace(R.drawable.ic_trip_origin, stringResource(R.string.coordinates_as_start), tinted = true, onClick = actions.onStart),
    middle = BarPlace(
        R.drawable.ic_directions,
        stringResource(if (navigating) R.string.panel_new_destination else R.string.panel_route_here),
        tinted = true,
        onClick = actions.onDestination,
    ),
    right = BarPlace(R.drawable.ic_more_vert, stringResource(R.string.panel_more), tinted = true, togglesDetails = true),
    lineToggles = false,
    line = { TargetLine(point, label, noStart, actions.onClose) },
    details = { close ->
        TsSecondaryButton(
            stringResource(R.string.panel_save_point),
            {
                close()
                actions.onSavePoint()
            },
            Modifier.fillMaxWidth(), R.drawable.ic_save,
        )
        TsSecondaryButton(
            stringResource(R.string.panel_direction),
            {
                close()
                actions.onDirection()
            },
            Modifier.fillMaxWidth(), R.drawable.ic_explore,
        )
    },
)

@Composable
private fun TargetLine(point: GeoPoint, label: String?, noStart: Boolean, onClose: () -> Unit) {
    val style = LocalAppSettings.current.coordinates
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label ?: CoordinateFormat.line(point, style), style = MaterialTheme.typography.titleLarge)
            Text(
                if (label == null) CoordinateFormat.secondLine(point, style) else CoordinateFormat.line(point, style),
                style = MaterialTheme.typography.bodyLarge,
            )
            if (noStart) {
                Text(
                    stringResource(R.string.panel_no_start),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        IconButton(onClick = onClose, modifier = Modifier.size(TsDimens.minTouch)) {
            Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.coordinates_close))
        }
    }
}

private const val TARGET_WORK = "work-target"
