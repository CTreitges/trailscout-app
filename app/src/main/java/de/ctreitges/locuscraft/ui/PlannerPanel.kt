package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.planner.NextTap
import de.ctreitges.locuscraft.planner.PlanError
import de.ctreitges.locuscraft.planner.PlanFormat
import de.ctreitges.locuscraft.planner.PlanRole
import de.ctreitges.locuscraft.planner.PlanState
import de.ctreitges.locuscraft.planner.RoutePlan
import de.ctreitges.locuscraft.planner.elevationProfile
import de.ctreitges.locuscraft.routing.Route
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.routing.TileName
import de.ctreitges.locuscraft.routing.files.DownloadProgress
import de.ctreitges.locuscraft.track.ProfilePoint
import de.ctreitges.locuscraft.ui.components.TsHelpButton
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.theme.TsDimens
import de.ctreitges.locuscraft.ui.theme.TsOutlinedButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Rückmeldungen der Planer-Leiste an Controller bzw. Activity. */
data class PlannerActions(
    val onProfile: (RoutingProfile) -> Unit,
    val onUseLocation: () -> Unit,
    val onDeleteSelected: () -> Unit,
    val onDeselect: () -> Unit,
    val onLoadTiles: (List<String>) -> Unit,
    val onCancelLoad: () -> Unit,
    val onSave: () -> Unit,
    val onShare: () -> Unit,
    val onClose: () -> Unit,
    /** Fertige Route abfahren (M2b): öffnet die Navigation, der Planer schließt. */
    val onNavigate: () -> Unit = {},
    val onUndo: () -> Unit = {},
    val onReverse: () -> Unit = {},
    val onBackToStart: () -> Unit = {},
    val onSearch: () -> Unit = {},
    val onCoordinates: () -> Unit = {},
    val onOtherRoute: () -> Unit = {},
    val onAnotherRound: () -> Unit = {},
    /** „Andere Strecke“ oder „Andere Runde“ abbrechen; die gezeigte Route bleibt. */
    val onCancelSearch: () -> Unit = {},
    /** Angetippte Stelle des Höhenprofils auf der Karte zeigen. */
    val onSpot: (ProfilePoint) -> Unit = {},
)

/** Was der Planer gerade zeigt; [storing] = Route wird in die Datenbank geschrieben. */
data class PlannerView(
    val plan: RoutePlan,
    val state: PlanState,
    val canUndo: Boolean = false,
    val progress: DownloadProgress? = null,
    val downloadMessage: String? = null,
    val notice: String? = null,
    val storing: Boolean = false,
    /** „Andere Strecke“ wird gesucht. */
    val searchingRoute: Boolean = false,
    /** „Andere Runde“ wird gesucht. */
    val searchingRound: Boolean = false,
    /** Der Plan ist genau die vorgeschlagene Rundtour: „Andere Runde“ steht statt „Rückgängig“ da. */
    val anotherRound: Boolean = false,
) {
    val searching: Boolean get() = searchingRoute || searchingRound

    /** Zwei Punkte an derselben Stelle: Dafür gibt es keine Route, die Meldung nennt den Grund. */
    val samePlace: Boolean get() = plan.points.size == 2 && plan.points.first() == plan.points.last()
    val ready: PlanState.Ready? get() = (state as? PlanState.Ready)?.takeIf { !samePlace }
}

/**
 * Planen in der Leiste (map-screen.md §2.3): Zeile mit Strecke, Zeit und Anstieg oder dem, was fehlt; darunter
 * Rückgängig · der nächste Schritt · Beenden. Alles Weitere steht in der aufgeklappten Zeile.
 */
@Composable
fun plannerWork(view: PlannerView, actions: PlannerActions): BarWork {
    val plan = view.plan
    val tiles = view.state as? PlanState.NeedTiles
    return BarWork(
        id = PLANNER_WORK,
        left = if (view.anotherRound && plan.selected == null) {
            BarPlace(R.drawable.ic_ts_round, stringResource(R.string.rtui_other_round), enabled = !view.searching && !view.storing, onClick = actions.onAnotherRound)
        } else {
            BarPlace(R.drawable.ic_undo, stringResource(R.string.panel_undo), enabled = view.canUndo, tinted = true, onClick = actions.onUndo)
        },
        middle = when {
            view.searching -> BarPlace(R.drawable.ic_close, stringResource(R.string.panel_cancel_load), tinted = true, onClick = actions.onCancelSearch)
            plan.selected != null -> BarPlace(R.drawable.ic_check, stringResource(R.string.planner_done), tinted = true, onClick = actions.onDeselect)
            plan.points.isEmpty() -> BarPlace(
                R.drawable.ic_my_location, stringResource(R.string.panel_from_here), stringResource(R.string.planner_use_location),
                tinted = true, onClick = actions.onUseLocation,
            )
            tiles != null && view.progress != null -> BarPlace(
                R.drawable.ic_close, stringResource(R.string.panel_cancel_load), tinted = true, onClick = actions.onCancelLoad,
            )
            tiles != null -> BarPlace(
                R.drawable.ic_download, stringResource(R.string.panel_load), stringResource(R.string.planner_load_tiles),
                tinted = true, onClick = { actions.onLoadTiles(tiles.tiles) },
            )
            else -> BarPlace(
                R.drawable.ic_navigation, stringResource(R.string.panel_start), stringResource(R.string.nav_start),
                enabled = view.ready != null && !view.storing, tinted = true, onClick = actions.onNavigate,
            )
        },
        right = if (plan.selected != null) {
            BarPlace(
                R.drawable.ic_delete, stringResource(R.string.panel_delete), stringResource(R.string.planner_delete_point),
                tinted = true, onClick = actions.onDeleteSelected,
            )
        } else {
            BarPlace(
                R.drawable.ic_close, stringResource(R.string.planner_close), stringResource(R.string.panel_plan_close_spoken),
                tinted = true, onClick = actions.onClose,
            )
        },
        tapHint = tapHint(plan),
        line = { PlannerLine(view) },
        details = { close -> PlannerDetails(view, actions, close) },
    )
}

@Composable
private fun tapHint(plan: RoutePlan): String = when (plan.nextTap) {
    NextTap.SET_START -> stringResource(R.string.panel_tap_start)
    NextTap.SET_DESTINATION -> stringResource(R.string.panel_tap_destination)
    NextTap.ADD_VIA -> stringResource(R.string.panel_tap_via)
    NextTap.MOVE_SELECTED -> stringResource(R.string.panel_tap_move, roleName(plan, plan.selected ?: 0))
}

@Composable
private fun roleName(plan: RoutePlan, index: Int): String = when (plan.role(index)) {
    PlanRole.START -> stringResource(R.string.planner_role_start)
    PlanRole.DESTINATION -> stringResource(R.string.planner_role_destination)
    PlanRole.VIA -> stringResource(R.string.planner_role_via, index)
}

/** Eine Zeile mit dem Stand; nur Meldungen brechen um. Jede Änderung wird vorgelesen. */
@Composable
private fun PlannerLine(view: PlannerView) {
    val error = MaterialTheme.colorScheme.error
    val style = MaterialTheme.typography.titleMedium
    val state = view.state
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        when {
            view.searchingRoute -> Text(stringResource(R.string.rtui_other_route_searching), style = style)
            view.searchingRound -> Text(stringResource(R.string.rtui_other_round_searching), style = style)
            state == PlanState.Computing -> Text(stringResource(R.string.planner_computing), style = style)
            view.samePlace -> Text(stringResource(R.string.panel_plan_same), style = style, color = error)
            state is PlanState.Ready -> Text(
                stringResource(
                    R.string.panel_plan_summary,
                    PlanFormat.distance(state.totalM), PlanFormat.duration(state.route.durationS), state.route.ascentM,
                ),
                style = style,
            )
            state is PlanState.Failed -> Text(
                stringResource(
                    when (state.error) {
                        PlanError.TIMEOUT -> R.string.planner_timeout
                        PlanError.NO_ROUTE -> R.string.planner_no_route
                        PlanError.FAILED -> R.string.planner_failed
                    },
                ),
                style = style,
                color = error,
            )
            state is PlanState.NeedTiles -> when {
                view.progress != null -> Text(progressText(view.progress), style = style)
                view.downloadMessage != null -> Text(view.downloadMessage, style = style, color = error)
                else -> Text(stringResource(if (state.broken) R.string.panel_plan_broken else R.string.panel_plan_missing), style = style, color = error)
            }
            // Eine Meldung wie „Dein Standort ist noch nicht bekannt“ sagt selbst, was zu tun ist.
            view.notice != null -> Unit
            else -> Text(stringResource(if (view.plan.points.isEmpty()) R.string.panel_plan_empty else R.string.panel_plan_destination), style = style)
        }
        view.notice?.let { Text(it, style = style, color = error) }
    }
}

@Composable
private fun PlannerDetails(view: PlannerView, actions: PlannerActions, close: () -> Unit) {
    val plan = view.plan
    val ready = view.ready
    val body = MaterialTheme.typography.bodyLarge
    (view.state as? PlanState.NeedTiles)?.let { state ->
        val areas = state.tiles.mapNotNull { name -> TileName.area(name)?.let { areaText(it) } }.joinToString("; ")
        Text(stringResource(if (state.broken) R.string.planner_broken else R.string.planner_missing, areas), style = body)
    }
    if (ready != null && ready.offRoadM > 0) {
        Text(stringResource(R.string.planner_off_road, PlanFormat.distance(ready.offRoadM)), style = body)
    }
    ButtonPair(
        first = { BigChip(stringResource(R.string.planner_hiking), plan.profile == RoutingProfile.HIKING, R.drawable.ic_hiking) { actions.onProfile(RoutingProfile.HIKING) } },
        second = { BigChip(stringResource(R.string.planner_bike), plan.profile == RoutingProfile.BIKE, R.drawable.ic_directions_bike) { actions.onProfile(RoutingProfile.BIKE) } },
    )
    val canKeep = ready != null && !view.storing
    ButtonPair(
        first = { TsSecondaryButton(stringResource(R.string.planner_save), actions.onSave, it, R.drawable.ic_save, enabled = canKeep) },
        second = { TsSecondaryButton(stringResource(R.string.share), actions.onShare, it, R.drawable.ic_share, enabled = canKeep) },
    )
    var showProfile by rememberSaveable { mutableStateOf(false) }
    TsSecondaryButton(
        stringResource(if (showProfile && ready != null) R.string.panel_profile_hide else R.string.panel_profile),
        { showProfile = !showProfile }, Modifier.fillMaxWidth(), R.drawable.ic_landscape, enabled = ready != null,
    )
    if (showProfile && ready != null) RouteProfile(ready.route, actions.onSpot)
    // Was die Route ändert, klappt zu: Das Ergebnis steht auf der Karte.
    TsSecondaryButton(
        stringResource(R.string.rtui_other_route),
        {
            close()
            actions.onOtherRoute()
        },
        Modifier.fillMaxWidth(), R.drawable.ic_route, enabled = canKeep && !view.searching,
    )
    TsSecondaryButton(
        stringResource(R.string.panel_reverse),
        {
            close()
            actions.onReverse()
        },
        Modifier.fillMaxWidth(), R.drawable.ic_u_turn_left, enabled = plan.canRoute,
    )
    TsSecondaryButton(
        stringResource(R.string.panel_back_to_start),
        {
            close()
            actions.onBackToStart()
        },
        Modifier.fillMaxWidth(), R.drawable.ic_home, enabled = plan.canRoute && plan.points.first() != plan.points.last(),
    )
    TsSecondaryButton(stringResource(R.string.search_open), actions.onSearch, Modifier.fillMaxWidth(), R.drawable.ic_search)
    TsSecondaryButton(stringResource(R.string.coordinates_open), actions.onCoordinates, Modifier.fillMaxWidth(), R.drawable.ic_pin_drop)
    TsHelpButton(HelpPlace.PLANNER, Modifier.fillMaxWidth())
}

/** Höhenprofil der geplanten Route; der Anstieg steht schon in der Planzeile. Gerechnet wird im Hintergrund. */
@Composable
private fun RouteProfile(route: Route, onSpot: (ProfilePoint) -> Unit) {
    val state by produceState<ElevationUi>(ElevationUi.Loading, route) {
        value = ElevationUi.Loading
        value = withContext(Dispatchers.Default) { route.elevationProfile() }?.let { ElevationUi.Ready(it) } ?: ElevationUi.NoHeights
    }
    ElevationContent(state, showClimb = false, onPick = onSpot)
}

/**
 * Beenden mit Punkten: Verwerfen nur ausdrücklich; Speichern direkt anbieten, wenn eine Route da ist. Die Antworten
 * stehen untereinander in voller Breite — „Weiter planen“ (sicher) oben gefüllt, „Speichern“ umrandet, „Verwerfen“
 * rot und schlicht ganz unten (App-Prüfung F10; vorher verstreut zwischen Text und rechter unterer Ecke).
 */
@Composable
fun PlannerCloseDialog(canSave: Boolean, onSave: () -> Unit, onDiscard: () -> Unit, onKeep: () -> Unit) {
    val wide = Modifier.fillMaxWidth().heightIn(min = TsDimens.buttonHeight)
    AlertDialog(
        onDismissRequest = onKeep,
        title = { Text(stringResource(R.string.planner_close_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.planner_close_text), style = MaterialTheme.typography.bodyLarge)
                Button(onClick = onKeep, modifier = wide) { Text(stringResource(R.string.planner_keep), fontSize = 18.sp) }
                if (canSave) {
                    TsOutlinedButton(onClick = onSave, modifier = wide) { Text(stringResource(R.string.planner_save), fontSize = 18.sp) }
                }
                TextButton(
                    onClick = onDiscard,
                    modifier = wide,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.planner_discard), fontSize = 18.sp) }
            }
        },
        confirmButton = {},
    )
}

private const val PLANNER_WORK = "work-planner"
