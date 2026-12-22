package de.ctreitges.locuscraft.ui.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.map.MapInfo
import de.ctreitges.locuscraft.map.MapSource
import de.ctreitges.locuscraft.ui.SettingsState
import de.ctreitges.locuscraft.ui.styleName
import de.ctreitges.locuscraft.ui.theme.TsDimens

/** Die Unterseiten der Einstellungen in der Reihenfolge der Übersicht. */
enum class SettingsPage(@param:StringRes val title: Int, @param:DrawableRes val icon: Int) {
    MAPS(R.string.set_page_maps, R.drawable.ic_ts_maps),
    NAVIGATION(R.string.set_page_navigation, R.drawable.ic_navigation),
    RECORDING(R.string.set_page_recording, R.drawable.ic_ts_record),
    DISPLAY(R.string.set_page_display, R.drawable.ic_ts_coords),
    BACKUP(R.string.backup_title, R.drawable.ic_save),
    ABOUT(R.string.set_page_about, R.drawable.ic_info),
}

/** Hilfeseite zum „?“ der Unterseite; in der Übersicht (null) die mit den häufigsten Fragen. */
internal fun SettingsPage?.help(): HelpPlace = when (this) {
    SettingsPage.MAPS -> HelpPlace.MAPS_AND_DATA
    SettingsPage.NAVIGATION -> HelpPlace.NAVIGATION
    SettingsPage.RECORDING -> HelpPlace.RECORDING_PANEL
    SettingsPage.DISPLAY -> HelpPlace.COORDINATES
    SettingsPage.BACKUP -> HelpPlace.BACKUP
    SettingsPage.ABOUT, null -> HelpPlace.PROBLEM
}

/** Übersicht: je Unterseite eine große Zeile mit Zeichen, Name und dem, was gerade eingestellt ist. */
internal fun LazyListScope.settingsOverview(state: SettingsState, onOpen: (SettingsPage) -> Unit) {
    items(SettingsPage.entries, key = { it.name }) { page ->
        Surface(
            onClick = { onOpen(page) },
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth().padding(horizontal = TsDimens.screenPadding).semantics { role = Role.Button },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = TsDimens.cardPadding, vertical = 12.dp).heightIn(min = TsDimens.buttonHeight),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(page.icon), contentDescription = null, modifier = Modifier.size(32.dp))
                Column(modifier = Modifier.padding(start = 16.dp).weight(1f)) {
                    Text(stringResource(page.title), style = MaterialTheme.typography.titleLarge)
                    Text(summary(page, state), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Composable
private fun summary(page: SettingsPage, state: SettingsState): String = when (page) {
    SettingsPage.MAPS -> when (val active = state.active) {
        null -> stringResource(R.string.set_summary_no_map)
        is MapSource.OpenAndroMaps -> stringResource(R.string.set_summary_map, MapSource.OAM_TITLE)
        is MapSource.Pmtiles -> stringResource(R.string.set_summary_map, MapInfo(active.file, 0, null).title)
    }
    SettingsPage.NAVIGATION -> stringResource(if (state.app.voice) R.string.set_summary_voice_on else R.string.set_summary_voice_off) +
        " · " + screenSummary(state.app.keepScreenOn)
    SettingsPage.RECORDING -> screenSummary(state.app.keepScreenOnRecording)
    SettingsPage.DISPLAY -> stringResource(R.string.set_summary_coordinates, stringResource(styleName(state.app.coordinates)))
    SettingsPage.BACKUP -> stringResource(R.string.set_summary_backup)
    SettingsPage.ABOUT -> stringResource(R.string.set_summary_about)
}

@Composable
private fun screenSummary(on: Boolean) = stringResource(if (on) R.string.set_summary_screen_on else R.string.set_summary_screen_off)
