package de.ctreitges.locuscraft.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.offline.NearbyAccess
import de.ctreitges.locuscraft.offline.NearbyCoverage
import de.ctreitges.locuscraft.offline.NearbyKind
import de.ctreitges.locuscraft.offline.NearbyPlace
import de.ctreitges.locuscraft.offline.NearbyResult
import de.ctreitges.locuscraft.search.Place
import de.ctreitges.locuscraft.ui.components.TsPrimaryButton
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.components.TsTopBar
import de.ctreitges.locuscraft.ui.theme.TsDimens

/** Die acht Kacheln, in dieser Reihenfolge. */
enum class NearbyTile(val kind: NearbyKind, @param:DrawableRes val icon: Int, @param:StringRes val label: Int) {
    FOOD(NearbyKind.FOOD, R.drawable.ic_restaurant, R.string.find_kind_food),
    WATER(NearbyKind.WATER, R.drawable.ic_water_drop, R.string.find_kind_water),
    SHELTER(NearbyKind.SHELTER, R.drawable.ic_home, R.string.find_kind_shelter),
    TOILET(NearbyKind.TOILET, R.drawable.ic_wc, R.string.find_kind_toilet),
    TRANSIT(NearbyKind.TRANSIT, R.drawable.ic_directions_bus, R.string.find_kind_transit),
    PARKING(NearbyKind.PARKING, R.drawable.ic_local_parking, R.string.find_kind_parking),
    VIEWPOINT(NearbyKind.VIEWPOINT, R.drawable.ic_landscape, R.string.find_kind_viewpoint),
    MEDICAL(NearbyKind.MEDICAL, R.drawable.ic_medical_services, R.string.find_kind_medical),
}

@StringRes
private fun NearbyKind.label(): Int = NearbyTile.entries.firstOrNull { it.kind == this }?.label ?: R.string.find_nearby

/** Genauere Bezeichnung aus der Karte („Café“), sonst null. */
@StringRes
private fun typeLabel(type: String): Int? = when (type) {
    "restaurant" -> R.string.find_type_restaurant
    "cafe" -> R.string.find_type_cafe
    "pub" -> R.string.find_type_pub
    "biergarten" -> R.string.find_type_biergarten
    "fast_food" -> R.string.find_type_fast_food
    "alpine_hut" -> R.string.find_type_alpine_hut
    "wilderness_hut" -> R.string.find_type_wilderness_hut
    "station" -> R.string.find_type_station
    "halt" -> R.string.find_type_halt
    "tram_stop" -> R.string.find_type_tram_stop
    "bus_station" -> R.string.find_type_bus_station
    "bus_stop" -> R.string.find_type_bus_stop
    "viewpoint" -> R.string.find_type_viewpoint
    "doctors" -> R.string.find_type_doctors
    "pharmacy" -> R.string.find_type_pharmacy
    "hospital" -> R.string.find_type_hospital
    else -> null
}

/** Was „In der Nähe“ außer der Liste auslöst. */
class NearbyActions(val onAllowLocation: () -> Unit, val onOpenSettings: () -> Unit)

/**
 * „In der Nähe“: acht Kacheln, danach Umkreis und Liste der gewählten Art (nächstes zuerst, mit Entfernung und
 * Richtung). Alles aus der Karte auf dem Handy.
 */
@Composable
fun NearbyScreen(
    nearby: NearbyController,
    locationAllowed: Boolean,
    places: PlaceActions,
    actions: NearbyActions,
    modifier: Modifier = Modifier,
) {
    val kind = nearby.kind
    Column(modifier.fillMaxSize()) {
        TsTopBar(stringResource(kind?.label() ?: R.string.find_nearby), onBack = nearby::back, help = HelpPlace.NEARBY)
        if (kind == null) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = TsDimens.screenPadding, vertical = 12.dp),
            ) { NearbyTiles(nearby::show) }
        } else {
            NearbyList(nearby, kind, locationAllowed, places, actions)
        }
    }
}

/** Acht große Kacheln zu zweit nebeneinander, bei großer Schrift untereinander. */
@Composable
internal fun NearbyTiles(onPick: (NearbyKind) -> Unit) {
    val columns = if (LocalDensity.current.fontScale >= LARGE_FONT) 1 else 2
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (row in NearbyTile.entries.chunked(columns)) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (tile in row) Tile(tile, Modifier.weight(1f).fillMaxHeight()) { onPick(tile.kind) }
            }
        }
    }
}

@Composable
private fun Tile(tile: NearbyTile, modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier) {
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(min = 88.dp).padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        ) {
            Icon(painterResource(tile.icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
            Text(stringResource(tile.label), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun NearbyList(
    nearby: NearbyController,
    kind: NearbyKind,
    locationAllowed: Boolean,
    places: PlaceActions,
    actions: NearbyActions,
) {
    val result = nearby.result
    var open by remember(result) { mutableStateOf<Int?>(null) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = TsDimens.screenPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { RadiusChoice(nearby.radiusM, nearby::chooseRadius) }
        if (nearby.fromOldPosition && nearby.status == NearbyStatus.DONE) {
            item {
                Problem(stringResource(R.string.fix_nearby_old_position)) {
                    TsSecondaryButton(stringResource(R.string.find_retry), nearby::retry, Modifier.fillMaxWidth())
                }
            }
        }
        item {
            when (nearby.status) {
                NearbyStatus.IDLE -> Unit
                NearbyStatus.READING -> Reading(nearby.radiusM)
                NearbyStatus.NO_MAP -> Problem(stringResource(R.string.find_nearby_no_map)) {
                    TsPrimaryButton(stringResource(R.string.find_open_settings), actions.onOpenSettings, Modifier.fillMaxWidth())
                }
                NearbyStatus.NO_POSITION -> Problem(
                    stringResource(if (locationAllowed) R.string.find_nearby_no_position else R.string.find_nearby_not_allowed),
                ) {
                    if (!locationAllowed) TsPrimaryButton(stringResource(R.string.share_location_allow), actions.onAllowLocation, Modifier.fillMaxWidth())
                    TsSecondaryButton(stringResource(R.string.find_retry), nearby::retry, Modifier.fillMaxWidth())
                }
                NearbyStatus.DONE -> result?.let { Summary(it, nearby.radiusM, kind) }
            }
        }
        itemsIndexed(result?.places.orEmpty()) { i, found ->
            NearbyHit(found, kind, expanded = open == i, places) { open = if (open == i) null else i }
        }
    }
}

@Composable
private fun RadiusChoice(selected: Int, onChoose: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.find_radius), style = MaterialTheme.typography.bodyLarge)
        FlowRow(
            modifier = Modifier.selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (meters in NearbyController.RADII_M) {
                val chosen = meters == selected
                val shape = RoundedCornerShape(16.dp)
                Surface(
                    shape = shape,
                    color = if (chosen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = if (chosen) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f).clip(shape).selectable(chosen, role = Role.RadioButton) { onChoose(meters) },
                ) {
                    Row(
                        Modifier.heightIn(min = TsDimens.buttonHeight).padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // Der Haken zeigt die Wahl auch ohne Farbe.
                        if (chosen) Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(20.dp))
                        Text(stringResource(R.string.find_km, meters / 1000), style = MaterialTheme.typography.labelLarge, softWrap = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun Reading(radiusM: Int) = Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
) {
    CircularProgressIndicator(Modifier.size(28.dp))
    // 15 km dauern auf einem ARM-Server bis 2,4 s, auf dem Handy eher mehr (TF-NEARBY).
    val text = if (radiusM == NearbyController.RADII_M.last()) R.string.find_nearby_reading_long else R.string.find_reading
    Text(stringResource(text), style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun Problem(text: String, buttons: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    buttons()
}

/** Satz über der Liste. „Nichts eingetragen“ nur, wenn die Karte den ganzen Umkreis abdeckt. */
@Composable
private fun Summary(result: NearbyResult, radiusM: Int, kind: NearbyKind) {
    val count = result.places.size
    val style = MaterialTheme.typography.bodyLarge
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        if (count > 0) Text(stringResource(R.string.find_hits, count), style = style)
        when (result.coverage) {
            NearbyCoverage.COMPLETE -> if (count == 0) {
                Text(stringResource(R.string.find_nearby_nothing, radiusM / 1000), style = style)
                if (radiusM != NearbyController.RADII_M.last()) Text(stringResource(R.string.find_nearby_wider), style = style)
            }
            NearbyCoverage.PARTIAL -> Text(
                stringResource(if (count == 0) R.string.find_nearby_partial_empty else R.string.find_nearby_partial),
                style = style,
            )
            NearbyCoverage.NONE -> Text(stringResource(R.string.find_nearby_no_data), style = style)
        }
        if (count > 0 && kind in OPENING_HOURS) {
            Text(stringResource(R.string.find_opening_hours), style = style, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // Unbekannter Zugang ist der Normalfall und sähe sonst aus wie frei zugänglich.
        if (result.places.any { it.access == NearbyAccess.UNKNOWN }) Text(stringResource(R.string.fix_nearby_access_unknown), style = style)
    }
}

@Composable
private fun NearbyHit(found: NearbyPlace, kind: NearbyKind, expanded: Boolean, places: PlaceActions, onToggle: () -> Unit) {
    val type = stringResource(typeLabel(found.type) ?: kind.label())
    val title = found.name ?: type
    HitCard(
        title = title,
        lines = listOfNotNull(type.takeIf { found.name != null }, distanceText(found.distanceM, found.bearingDeg)),
        place = Place(title, type, found.point),
        expanded = expanded,
        actions = places,
        warning = if (found.access == NearbyAccess.RESTRICTED) stringResource(R.string.find_restricted) else null,
        onToggle = onToggle,
    )
}

private const val LARGE_FONT = 1.5f
private val OPENING_HOURS = setOf(NearbyKind.FOOD, NearbyKind.MEDICAL)
