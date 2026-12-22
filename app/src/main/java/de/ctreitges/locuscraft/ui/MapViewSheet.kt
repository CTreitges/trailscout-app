package de.ctreitges.locuscraft.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.map.MapViewMode
import de.ctreitges.locuscraft.settings.AppSettings
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.theme.TsDimens

/** Was die Blätter „Wandern oder Rad“ und „Berge schattieren“ anzeigen. */
data class MapViewState(
    val settings: AppSettings,
    /** Die gezeigte Karte ist OpenAndroMaps; andere Karten kennen weder Ansichten noch Bergschatten. */
    val oamActive: Boolean,
    val hasElevate: Boolean,
    /** Zahl der geladenen Höhengebiete. */
    val demAreas: Int,
)

data class MapViewActions(
    val onSettings: (AppSettings) -> Unit,
    val onHelp: (HelpPlace) -> Unit,
    /** Zur Seite „Karten und Daten“, dort lädt man die Höhendaten. */
    val onLoadElevation: () -> Unit,
    val onClose: () -> Unit,
)

/** Blatt „Wandern oder Rad“. Es bleibt nach der Wahl offen: Die Karte dahinter zeigt sie sofort. */
@Composable
fun MapModeSheet(state: MapViewState, actions: MapViewActions) = MenuSheet(actions.onClose) { MapModeContent(state, actions) }

/** Blatt „Berge schattieren“. */
@Composable
fun HillShadeSheet(state: MapViewState, actions: MapViewActions) = MenuSheet(actions.onClose) { HillShadeContent(state, actions) }

@Composable
internal fun MapModeContent(state: MapViewState, actions: MapViewActions) = SheetBody(R.string.view_mode, actions.onClose) {
    val missing = when {
        !state.oamActive -> R.string.view_needs_oam
        !state.hasElevate -> R.string.view_needs_elevate
        else -> null
    }
    missing?.let { Note(it) }
    Column(Modifier.selectableGroup()) {
        ModeRow(MapViewMode.HIKING, R.string.view_mode_hiking, R.string.view_mode_hiking_hint, state, missing == null, actions)
        ModeRow(MapViewMode.CYCLING, R.string.view_mode_cycling, R.string.view_mode_cycling_hint, state, missing == null, actions)
    }
    SwitchRow(R.string.view_strong, R.string.view_strong_hint, state.settings.strongRoutes, enabled = missing == null) {
        actions.onSettings(state.settings.copy(strongRoutes = it))
    }
    HelpButton(if (missing == null) HelpPlace.MAP_VIEW else HelpPlace.MAPS_AND_DATA, actions)
}

@Composable
internal fun HillShadeContent(state: MapViewState, actions: MapViewActions) = SheetBody(R.string.view_shade, actions.onClose) {
    if (!state.oamActive) Note(R.string.view_needs_oam)
    SwitchRow(R.string.view_shade, R.string.view_shade_hint, state.settings.shadeHills, enabled = state.oamActive) {
        actions.onSettings(state.settings.copy(shadeHills = it))
    }
    if (state.demAreas == 0) Note(R.string.view_shade_no_data) else {
        Text(
            pluralStringResource(R.plurals.view_shade_areas, state.demAreas, state.demAreas),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(horizontal = TsDimens.screenPadding),
        )
    }
    TsSecondaryButton(
        stringResource(R.string.view_shade_load),
        onClick = { actions.onClose(); actions.onLoadElevation() },
        modifier = Modifier.fillMaxWidth().padding(horizontal = TsDimens.screenPadding),
    )
    HelpButton(HelpPlace.HILL_SHADING, actions)
}

@Composable
private fun SheetBody(@StringRes title: Int, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        SheetHeader(stringResource(title), onClose)
        Column(
            Modifier.weight(1f, fill = false).scrollbar(scroll).verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(TsDimens.itemSpacing),
            content = content,
        )
    }
}

@Composable
private fun Note(@StringRes text: Int) = Text(
    stringResource(text),
    style = MaterialTheme.typography.bodyLarge,
    color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(horizontal = TsDimens.screenPadding),
)

@Composable
private fun HelpButton(place: HelpPlace, actions: MapViewActions) = TsSecondaryButton(
    stringResource(R.string.view_help),
    onClick = { actions.onClose(); actions.onHelp(place) },
    modifier = Modifier.fillMaxWidth().padding(horizontal = TsDimens.screenPadding),
)

@Composable
private fun ModeRow(mode: MapViewMode, @StringRes label: Int, @StringRes hint: Int, state: MapViewState, enabled: Boolean, actions: MapViewActions) {
    val selected = state.settings.mapMode == mode
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth().heightIn(min = TsDimens.heroButtonHeight).alpha(if (enabled) 1f else BLOCKED_ALPHA)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton) { actions.onSettings(state.settings.copy(mapMode = mode)) }
            .padding(horizontal = TsDimens.screenPadding, vertical = 8.dp),
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Column(Modifier.weight(1f)) {
            Text(stringResource(label), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(hint), style = MaterialTheme.typography.bodyLarge)
        }
    }
}
