package de.ctreitges.locuscraft.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.coordinates.CoordinateFormat
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.navigation.GuidanceSession
import de.ctreitges.locuscraft.offline.NearbyKind
import de.ctreitges.locuscraft.offline.PlaceKind
import de.ctreitges.locuscraft.search.Place
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.components.TsHelpButton
import de.ctreitges.locuscraft.ui.components.TsPrimaryButton
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.components.TsTopBar
import de.ctreitges.locuscraft.ui.theme.TsDimens

@StringRes
fun PlaceKind.label(): Int = when (this) {
    PlaceKind.CITY, PlaceKind.TOWN -> R.string.find_place_town
    PlaceKind.VILLAGE -> R.string.find_place_village
    PlaceKind.SUBURB, PlaceKind.QUARTER -> R.string.find_place_suburb
    PlaceKind.HAMLET -> R.string.find_place_hamlet
}

/**
 * „Ort suchen“, ein Einstieg für drei Wege: Namen eintippen (erst die Karte auf dem Handy, dann auf Wunsch das
 * Internet), Koordinaten einfügen (werden im Feld erkannt) oder eine Art „In der Nähe“ antippen ([onNearby]). Die
 * Tastatur geht erst beim Antippen des Felds auf: Sie würde die Kacheln verdecken. Entfernung und Richtung rechnet die
 * App selbst aus [here], der Standort geht nicht ins Netz.
 */
@Composable
fun SearchScreen(
    search: SearchController,
    here: () -> GeoPoint?,
    places: PlaceActions,
    onNearby: (NearbyKind) -> Unit,
    onEnterCoordinates: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val point = search.coordinate
    val submit = {
        keyboard?.hide()
        if (point != null) places.onShow(coordinatePlace(point)) else search.submit()
    }
    Column(modifier.fillMaxSize()) {
        TsTopBar(stringResource(R.string.search_title), onBack = search::close, help = HelpPlace.SEARCH)
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = TsDimens.screenPadding, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = search.input,
                onValueChange = search::edit,
                label = { Text(stringResource(R.string.find_label)) },
                isError = search.status == SearchStatus.TOO_SHORT,
                singleLine = true,
                textStyle = MaterialTheme.typography.titleLarge,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit() }),
                modifier = Modifier.fillMaxWidth(),
            )
            if (point != null) {
                CoordinateHit(point, here(), places)
            } else {
                TsPrimaryButton(
                    stringResource(R.string.search_go), submit, Modifier.fillMaxWidth(),
                    enabled = search.status != SearchStatus.READING && search.status != SearchStatus.LOADING,
                )
                StatusLine(search)
                if (search.offersOnline) {
                    TsSecondaryButton(
                        stringResource(R.string.find_online),
                        onClick = {
                            keyboard?.hide()
                            search.submitOnline()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        stringResource(R.string.find_privacy),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TsHelpButton(HelpPlace.SEARCH_ONLINE, Modifier.fillMaxWidth(), stringResource(R.string.wire_help_online))
                } else if (search.withheld && search.status == SearchStatus.MAP_HITS) {
                    Text(stringResource(R.string.find_withheld), style = MaterialTheme.typography.bodyLarge)
                }
                Hits(search.hits, here(), places)
                if (search.hits.isEmpty()) {
                    Heading(R.string.find_nearby)
                    NearbyTiles(onNearby)
                }
            }
            TsSecondaryButton(stringResource(R.string.coordinates_title), onEnterCoordinates, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun Heading(@StringRes text: Int) =
    Text(stringResource(text), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })

/** Ohne Namen: Die Leiste auf der Karte zeigt dann die Koordinaten selbst. */
private fun coordinatePlace(point: GeoPoint) = Place("", "", point)

@Composable
private fun CoordinateHit(point: GeoPoint, here: GeoPoint?, places: PlaceActions) {
    Text(
        stringResource(R.string.find_coordinate),
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
    Text(stringResource(R.string.find_coordinate_private), style = MaterialTheme.typography.bodyLarge)
    HitCard(
        title = CoordinateFormat.line(point, LocalAppSettings.current.coordinates),
        lines = listOfNotNull(here?.let { distanceFrom(it, point) }),
        place = coordinatePlace(point),
        expanded = true,
        actions = places,
    )
}

@Composable
private fun Hits(hits: List<Place>, here: GeoPoint?, places: PlaceActions) {
    var open by remember(hits) { mutableStateOf<Int?>(null) }
    hits.forEachIndexed { i, place ->
        HitCard(
            title = place.name,
            lines = listOfNotNull(place.area.takeIf { it.isNotEmpty() }, here?.let { distanceFrom(it, place.point) }),
            place = place,
            expanded = open == i,
            actions = places,
            onToggle = { open = if (open == i) null else i },
        )
    }
}

@Composable
private fun distanceFrom(here: GeoPoint, point: GeoPoint): String =
    GuidanceSession.beeline(here, point).let { distanceText(it.distanceM, it.bearingDeg) }

/** Stand unter dem Knopf, vorgelesen (Live-Region): läuft, zu kurz, keine Karte, nichts gefunden, kein Netz, n Treffer. */
@Composable
private fun StatusLine(search: SearchController) {
    val status = search.status
    val progress = search.progress
    val text = when (status) {
        SearchStatus.IDLE -> return
        SearchStatus.TOO_SHORT -> stringResource(R.string.search_too_short, search.minChars)
        SearchStatus.READING -> if (progress == null) stringResource(R.string.find_reading) else stringResource(R.string.find_building, progress)
        SearchStatus.NO_MAP -> stringResource(R.string.find_no_map)
        SearchStatus.NO_PLACES -> stringResource(R.string.find_no_places)
        SearchStatus.MAP_EMPTY -> stringResource(R.string.find_map_empty)
        SearchStatus.MAP_HITS -> stringResource(R.string.find_map_hits, search.hits.size)
        SearchStatus.WITHHELD -> stringResource(R.string.find_withheld)
        SearchStatus.LOADING -> stringResource(R.string.find_online_loading)
        SearchStatus.NO_CONNECTION -> stringResource(R.string.find_no_connection)
        SearchStatus.SLOW -> stringResource(R.string.search_slow)
        SearchStatus.FAILED -> stringResource(R.string.search_failed)
        SearchStatus.EMPTY -> stringResource(R.string.search_empty)
        SearchStatus.HITS -> stringResource(R.string.find_online_hits, search.hits.size)
    }
    val problem = status in PROBLEMS
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.semantics { liveRegion = if (problem) LiveRegionMode.Assertive else LiveRegionMode.Polite },
    ) {
        if (status == SearchStatus.LOADING || status == SearchStatus.READING) CircularProgressIndicator(modifier = Modifier.size(28.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = if (problem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
    }
    if (search.mapIncomplete && (status == SearchStatus.MAP_HITS || status == SearchStatus.MAP_EMPTY)) {
        Text(stringResource(R.string.find_map_incomplete), style = MaterialTheme.typography.bodyLarge)
    }
}

private val PROBLEMS = setOf(SearchStatus.TOO_SHORT, SearchStatus.NO_CONNECTION, SearchStatus.SLOW, SearchStatus.FAILED)
