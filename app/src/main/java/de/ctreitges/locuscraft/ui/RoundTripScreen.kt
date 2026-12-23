package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.planner.PlanFormat
import de.ctreitges.locuscraft.planner.RoundDirection
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.routing.TileName
import de.ctreitges.locuscraft.routing.files.DownloadProgress
import de.ctreitges.locuscraft.ui.components.TsHelpButton
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton

/** Was die Rundtour-Leiste gerade zeigt; [progress] und [downloadMessage] kommen vom Laden der Routing-Daten. */
data class RoundView(
    val profile: RoutingProfile = RoutingProfile.HIKING,
    val lengthM: Int = RoundTripController.DEFAULT_HIKING_M,
    val direction: RoundDirection? = null,
    val startOnMap: Boolean = false,
    val state: RoundState = RoundState.Choosing,
    val progress: DownloadProgress? = null,
    val downloadMessage: String? = null,
)

/** Rückmeldungen der Rundtour-Leiste. */
data class RoundActions(
    val onProfile: (RoutingProfile) -> Unit,
    val onLength: (Int) -> Unit,
    val onDirection: (RoundDirection?) -> Unit,
    val onStartHere: () -> Unit,
    val onSearch: () -> Unit,
    val onCancelSearch: () -> Unit,
    val onLoadTiles: () -> Unit,
    val onCancelLoad: () -> Unit,
    val onClose: () -> Unit,
)

internal fun RoundTripController.actions() = RoundActions(
    onProfile = ::chooseProfile,
    onLength = ::chooseLength,
    onDirection = ::chooseDirection,
    onStartHere = ::startHere,
    onSearch = ::search,
    onCancelSearch = ::cancelSearch,
    onLoadTiles = ::loadTiles,
    onCancelLoad = ::cancelLoad,
    onClose = ::close,
)

/**
 * Rundtour in der Leiste (map-screen.md §2.3): Die Zeile nennt Länge, Fortbewegung, Richtung und Start oder das, was
 * fehlt; darunter Ändern · Suchen · Beenden. Tippen auf die Karte setzt den Start. Alles andere läuft weiter.
 */
@Composable
fun roundWork(view: RoundView, actions: RoundActions): BarWork {
    val searching = view.state == RoundState.Searching
    val needsData = view.state is RoundState.NeedTiles
    return BarWork(
        id = ROUND_WORK,
        left = BarPlace(
            R.drawable.ic_edit, stringResource(R.string.rtui_change), stringResource(R.string.rtui_change_spoken),
            enabled = !searching, tinted = true, togglesDetails = true,
        ),
        middle = when {
            searching -> BarPlace(R.drawable.ic_close, stringResource(R.string.panel_cancel_load), tinted = true, onClick = actions.onCancelSearch)
            needsData && view.progress != null ->
                BarPlace(R.drawable.ic_close, stringResource(R.string.panel_cancel_load), tinted = true, onClick = actions.onCancelLoad)
            needsData -> BarPlace(
                R.drawable.ic_download, stringResource(R.string.panel_load), stringResource(R.string.planner_load_tiles),
                tinted = true, onClick = actions.onLoadTiles,
            )
            else -> BarPlace(
                R.drawable.ic_search, stringResource(R.string.rtui_search), stringResource(R.string.rtui_search_spoken),
                tinted = true, onClick = actions.onSearch,
            )
        },
        right = BarPlace(
            R.drawable.ic_close, stringResource(R.string.planner_close), stringResource(R.string.rtui_round_close_spoken),
            tinted = true, onClick = actions.onClose,
        ),
        tapHint = if (searching) null else stringResource(R.string.panel_tap_start),
        lineToggles = !searching,
        line = { RoundLine(view) },
        details = { RoundDetails(view, actions) },
    )
}

@Composable
private fun RoundLine(view: RoundView) {
    val style = MaterialTheme.typography.titleMedium
    val state = view.state
    val problem = when (state) {
        is RoundState.Failed -> when (state.problem) {
            RoundProblem.NO_LOCATION -> stringResource(R.string.planner_no_location)
            RoundProblem.NO_FIT -> stringResource(R.string.rtui_no_fit)
            RoundProblem.START_TOO_FAR -> stringResource(R.string.rtui_start_too_far, PlanFormat.distance(state.gapM))
            RoundProblem.TIMEOUT -> stringResource(R.string.rtui_timeout)
            RoundProblem.FAILED -> stringResource(R.string.rtui_failed)
        }
        is RoundState.NeedTiles -> when {
            view.progress != null -> null
            view.downloadMessage != null -> view.downloadMessage
            else -> stringResource(if (state.broken) R.string.panel_plan_broken else R.string.panel_plan_missing)
        }
        else -> null
    }
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        when {
            state == RoundState.Searching -> {
                Text(stringResource(R.string.rtui_searching), style = style)
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 4.dp))
            }
            state is RoundState.NeedTiles && view.progress != null -> Text(progressText(view.progress), style = style)
            else -> {
                Text(
                    stringResource(R.string.rtui_wish, kilometers(view.lengthM), profileName(view.profile), directionLine(view.direction)),
                    style = style,
                )
                if (problem == null) {
                    Text(
                        stringResource(if (view.startOnMap) R.string.rtui_start_map else R.string.rtui_start_here),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                } else {
                    Text(problem, style = style, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun RoundDetails(view: RoundView, actions: RoundActions) {
    val body = MaterialTheme.typography.bodyLarge
    (view.state as? RoundState.NeedTiles)?.let { state ->
        val areas = state.tiles.mapNotNull { name -> TileName.area(name)?.let { areaText(it) } }.joinToString("; ")
        Text(stringResource(if (state.broken) R.string.planner_broken else R.string.planner_missing, areas), style = body)
    }
    ButtonPair(
        first = { BigChip(profileName(RoutingProfile.HIKING), view.profile == RoutingProfile.HIKING, R.drawable.ic_hiking) { actions.onProfile(RoutingProfile.HIKING) } },
        second = { BigChip(profileName(RoutingProfile.BIKE), view.profile == RoutingProfile.BIKE, R.drawable.ic_directions_bike) { actions.onProfile(RoutingProfile.BIKE) } },
    )
    Choices(stringResource(R.string.rtui_length)) {
        RoundTripController.lengths(view.profile).forEach { m -> BigChip(kilometers(m), view.lengthM == m) { actions.onLength(m) } }
    }
    Choices(stringResource(R.string.rtui_direction)) {
        BigChip(stringResource(R.string.rtui_any), view.direction == null) { actions.onDirection(null) }
        RoundDirection.entries.forEach { d -> BigChip(directionName(d), view.direction == d) { actions.onDirection(d) } }
    }
    Heading(stringResource(R.string.planner_role_start))
    Text(stringResource(R.string.rtui_start_help), style = body)
    if (view.startOnMap) {
        TsSecondaryButton(stringResource(R.string.planner_use_location), actions.onStartHere, Modifier.fillMaxWidth(), R.drawable.ic_my_location)
    }
    TsHelpButton(HelpPlace.ROUND_TRIP, Modifier.fillMaxWidth())
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choices(title: String, chips: @Composable () -> Unit) {
    Heading(title)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { chips() }
}

@Composable
private fun Heading(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })

@Composable
private fun kilometers(meters: Int) = stringResource(R.string.rtui_km, meters / 1000)

@Composable
private fun profileName(profile: RoutingProfile) =
    stringResource(if (profile == RoutingProfile.BIKE) R.string.planner_bike else R.string.planner_hiking)

@Composable
private fun directionLine(direction: RoundDirection?) =
    if (direction == null) stringResource(R.string.rtui_any_line) else stringResource(R.string.rtui_direction_line, directionName(direction))

@Composable
private fun directionName(direction: RoundDirection) = stringResource(
    when (direction) {
        RoundDirection.NORTH -> R.string.rtui_north
        RoundDirection.NORTH_EAST -> R.string.rtui_north_east
        RoundDirection.EAST -> R.string.rtui_east
        RoundDirection.SOUTH_EAST -> R.string.rtui_south_east
        RoundDirection.SOUTH -> R.string.rtui_south
        RoundDirection.SOUTH_WEST -> R.string.rtui_south_west
        RoundDirection.WEST -> R.string.rtui_west
        RoundDirection.NORTH_WEST -> R.string.rtui_north_west
    },
)

private const val ROUND_WORK = "work-round"
