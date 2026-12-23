package de.ctreitges.locuscraft.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.map.ImportProgress
import de.ctreitges.locuscraft.map.MapBounds
import de.ctreitges.locuscraft.map.MapFormat
import de.ctreitges.locuscraft.map.MapInfo
import de.ctreitges.locuscraft.map.MapSource
import de.ctreitges.locuscraft.ui.SettingsActions
import de.ctreitges.locuscraft.ui.SettingsState
import de.ctreitges.locuscraft.ui.components.TsPrimaryButton
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.theme.TsDimens
import de.ctreitges.locuscraft.ui.theme.TsOutlinedButton
import de.ctreitges.locuscraft.ui.theme.tsOutlinedButtonColors

/**
 * Abschnitt „Karten“: jede Karte als große Zeile mit Auswahlknopf (Name, Größe, Gebiet) und „Löschen“, die aktive ist
 * markiert und umrandet. Alle OpenAndroMaps-Teile sind eine Zeile „OpenAndroMaps“ mit Stil, darunter jeder Teil mit
 * „Löschen“. Darunter „Karte hinzufügen“ — während der Übernahme stattdessen Fortschritt und
 * „Abbrechen“ — und „Karten holen“ (Downloadseite im Browser). [onAskDelete] stellt erst die Rückfrage.
 */
internal fun LazyListScope.mapsSection(state: SettingsState, actions: SettingsActions, onAskDelete: (MapInfo) -> Unit) {
    item(key = "maps-title") {
        Column(modifier = Modifier.padding(horizontal = TsDimens.screenPadding, vertical = 8.dp)) {
            Text(stringResource(R.string.settings_maps), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            val hint = if (state.maps.isEmpty() && state.oamParts.isEmpty()) R.string.settings_maps_empty else R.string.settings_maps_hint
            Text(stringResource(hint), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 4.dp))
        }
    }
    items(state.maps, key = { it.file.name }) { map ->
        MapCard(
            title = map.title,
            details = listOf(listOfNotNull(MapFormat.size(map.sizeBytes), map.bounds?.let { MapFormat.area(it) }).joinToString(" · ")),
            active = (state.active as? MapSource.Pmtiles)?.file == map.file,
            onClick = { actions.onSelectMap(map) },
        ) {
            DeleteButton(stringResource(R.string.set_map_delete_label, map.title), enabled = !state.importing, onClick = { onAskDelete(map) })
        }
    }
    if (state.oamParts.isNotEmpty()) {
        item(key = "oam") { OamCard(state, onClick = actions.onSelectOam) }
        items(state.oamParts, key = { "oam:" + it.file.name }) { part ->
            OamPartRow(part, enabled = !state.importing, onDelete = { onAskDelete(part) })
        }
    }
    item(key = "maps-add") {
        Column(
            modifier = Modifier.padding(horizontal = TsDimens.screenPadding),
            verticalArrangement = Arrangement.spacedBy(TsDimens.itemSpacing),
        ) {
            if (state.importing) {
                ImportProgressRow(state.importProgress ?: ImportProgress(), actions.onCancelImport)
            } else {
                TsPrimaryButton(stringResource(R.string.map_add), actions.onAddMap)
            }
            TsSecondaryButton(stringResource(R.string.maps_get), actions.onGetMaps)
            Text(stringResource(R.string.maps_get_hint), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** Schlüssel der Zeilen in [mapsSection] bis „Karte hinzufügen“, in ihrer Reihenfolge. */
private fun mapsSectionKeys(state: SettingsState): List<String> = buildList {
    add("maps-title")
    state.maps.forEach { add(it.file.name) }
    if (state.oamParts.isNotEmpty()) add("oam")
    state.oamParts.forEach { add("oam:" + it.file.name) }
    add("maps-add")
}

/**
 * Hält eine Karten-Übernahme im Bild: mit [toProgress] beim Öffnen den Fortschritt, nach dem Ende die neue Karte.
 * Gerollt wird nur, wenn die Zeile nicht schon ganz zu sehen ist, und am Ende nicht, wenn man weiter unten liest.
 */
@Composable
internal fun ShowImport(state: SettingsState, list: LazyListState, toProgress: Boolean) {
    val keys = mapsSectionKeys(state)
    var opened by rememberSaveable { mutableStateOf(false) } // nach dem Drehen bleibt die Liste, wo sie war
    var before by rememberSaveable { mutableStateOf<ArrayList<String>?>(null) } // Zeilen während der Übernahme
    LaunchedEffect(state.importing) {
        if (state.importing) {
            before = ArrayList(keys)
            if (toProgress && !opened) list.reveal(keys, "maps-add")
        } else {
            val new = before?.let { old -> keys.lastOrNull { it !in old } }
            before = null
            if (new != null && list.firstVisibleItemIndex < keys.size) list.reveal(keys, new)
        }
        opened = true
    }
}

private suspend fun LazyListState.reveal(keys: List<String>, key: String) {
    withFrameNanos { } // erst dann kennt die Liste ihre neuen Zeilen
    val shown = layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
    val whole = shown != null && shown.offset >= layoutInfo.viewportStartOffset && shown.offset + shown.size <= layoutInfo.viewportEndOffset
    if (!whole) scrollToItem(keys.indexOf(key))
}

// Context7: Compose Material 3 „Progress indicators“ — LinearProgressIndicator(progress = { … }) bzw. unbestimmt.
@Composable
internal fun ImportProgressRow(progress: ImportProgress, onCancel: () -> Unit) {
    val percent = progress.percent
    val total = progress.totalBytes
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (percent == null) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        } else {
            LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
        }
        val text = when {
            progress.cancelling -> stringResource(R.string.set_import_cancelling)
            percent != null && total != null ->
                stringResource(R.string.set_import_percent, MapFormat.size(progress.readBytes), MapFormat.size(total), percent)
            progress.readBytes > 0 -> stringResource(R.string.set_import_unknown, MapFormat.size(progress.readBytes))
            else -> stringResource(R.string.map_importing)
        }
        // Nur das Abbrechen wird vorgelesen; die Prozente kämen sonst hunderte Male.
        val live = if (progress.cancelling) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = live)
        TsSecondaryButton(stringResource(R.string.base_cancel), onCancel, enabled = !progress.cancelling)
    }
}

// Context7: Compose „Radio button“ — ganze Zeile per Modifier.selectable(role = RadioButton), RadioButton(onClick = null),
// Liste mit Modifier.selectableGroup() für Vorleser.
@Composable
private fun MapCard(title: String, details: List<String>, active: Boolean, onClick: () -> Unit, action: (@Composable () -> Unit)? = null) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (active) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer,
        border = if (active) BorderStroke(3.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier.fillMaxWidth().padding(horizontal = TsDimens.screenPadding),
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth().selectable(selected = active, onClick = onClick, role = Role.RadioButton)
                    .padding(TsDimens.cardPadding).heightIn(min = TsDimens.buttonHeight),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = active, onClick = null)
                Column(modifier = Modifier.padding(start = 16.dp).weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = if (active) FontWeight.Bold else null)
                    if (active) {
                        Text(stringResource(R.string.settings_map_active), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                    }
                    details.forEach { Text(it, style = MaterialTheme.typography.bodyLarge) }
                }
            }
            action?.let {
                Row(modifier = Modifier.padding(start = TsDimens.cardPadding, end = TsDimens.cardPadding, bottom = TsDimens.cardPadding)) { it() }
            }
        }
    }
}

/** Die OpenAndroMaps-Karte (alle Teile zusammen) als wählbare Zeile, mit Stil. */
@Composable
private fun OamCard(state: SettingsState, onClick: () -> Unit) {
    val parts = state.oamParts
    val size = MapFormat.size(parts.sumOf { it.sizeBytes })
    val extent = listOfNotNull(
        if (parts.size == 1) stringResource(R.string.maps_oam_details_one, size) else stringResource(R.string.maps_oam_details, parts.size, size),
        MapBounds.union(parts.mapNotNull { it.bounds })?.let { MapFormat.area(it) },
    ).joinToString(" · ")
    val style = stringResource(if (state.hasElevate) R.string.maps_theme_elevate else R.string.maps_theme_builtin)
    MapCard(MapSource.OAM_TITLE, listOf(extent, style), active = state.active is MapSource.OpenAndroMaps, onClick = onClick)
}

/** Ein OpenAndroMaps-Teil, eingerückt unter [OamCard]: Name, Größe und „Löschen“. */
@Composable
private fun OamPartRow(part: MapInfo, enabled: Boolean, onDelete: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = TsDimens.screenPadding + 32.dp, end = TsDimens.screenPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(part.title, style = MaterialTheme.typography.titleMedium)
            Text(MapFormat.size(part.sizeBytes), style = MaterialTheme.typography.bodyLarge)
        }
        DeleteButton(stringResource(R.string.maps_part_delete_label, part.title), enabled, onDelete)
    }
}

/** „Löschen“; der Vorleser nennt mit [label], was gelöscht wird. */
@Composable
private fun DeleteButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    TsOutlinedButton(
        onClick = onClick,
        enabled = enabled,
        colors = tsOutlinedButtonColors(MaterialTheme.colorScheme.error),
        modifier = Modifier.heightIn(min = TsDimens.buttonHeight).semantics { contentDescription = label },
    ) { Text(stringResource(R.string.maps_part_delete), style = MaterialTheme.typography.labelLarge) }
}
