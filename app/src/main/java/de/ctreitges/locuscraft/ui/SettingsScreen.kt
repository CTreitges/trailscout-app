package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.guide.VoiceStatus
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.map.ImportProgress
import de.ctreitges.locuscraft.map.MapFormat
import de.ctreitges.locuscraft.map.MapInfo
import de.ctreitges.locuscraft.map.MapSource
import de.ctreitges.locuscraft.routing.files.TileEntry
import de.ctreitges.locuscraft.settings.AppSettings
import de.ctreitges.locuscraft.ui.components.ScreenBackHandler
import de.ctreitges.locuscraft.ui.components.TsTopBar
import de.ctreitges.locuscraft.ui.settings.RestoreUiActions
import de.ctreitges.locuscraft.ui.settings.RestoreUiState
import de.ctreitges.locuscraft.ui.settings.ShowImport
import de.ctreitges.locuscraft.ui.settings.SettingsPage
import de.ctreitges.locuscraft.ui.settings.aboutSection
import de.ctreitges.locuscraft.ui.settings.help
import de.ctreitges.locuscraft.ui.settings.mapsSection
import de.ctreitges.locuscraft.ui.settings.restoreSection
import de.ctreitges.locuscraft.ui.settings.settingsOverview
import de.ctreitges.locuscraft.ui.theme.TsDimens

/** Was der Einstellungen-Bildschirm anzeigt. */
data class SettingsState(
    /** PMTiles-Karten. */
    val maps: List<MapInfo>,
    val active: MapSource?,
    val importing: Boolean,
    val statusText: String?,
    val routing: RoutingDataState,
    /** „TrailScout 0.1.0“ auf der Seite „Über TrailScout“ (App-Prüfung F5). */
    val version: String = "",
    val backup: BackupUiState = BackupUiState(),
    /** Koordinatenformat, Ansagen, Bildschirm an (M3b Teil 3). */
    val app: AppSettings = AppSettings(),
    /** Zustand der Test-Ansage; null = noch nicht getestet. */
    val voiceTest: VoiceStatus? = null,
    /** OpenAndroMaps-Teile; zusammen eine Karte „OpenAndroMaps“ (leer = keine Zeile). */
    val oamParts: List<MapInfo> = emptyList(),
    /** Elevate-Stil übernommen. */
    val hasElevate: Boolean = false,
    /** Wie weit die Übernahme einer Karte ist, solange [importing]. */
    val importProgress: ImportProgress? = null,
    val restore: RestoreUiState = RestoreUiState(),
    /** Inhalt von `NOTICE.txt` (Quellen und Lizenzen). */
    val notice: String = "",
    val elevation: ElevationDataState = ElevationDataState(),
)

/** Rückmeldungen des Einstellungen-Bildschirms an die Activity. */
data class SettingsActions(
    val onBack: () -> Unit,
    val onSelectMap: (MapInfo) -> Unit,
    val onAddMap: () -> Unit,
    val routing: RoutingDataActions,
    /** Öffnet die Ordnerwahl für die Sicherung. */
    val onBackup: () -> Unit = {},
    /** „Sicherung verschicken“: Teilen-Blatt mit der eben angelegten Datei. */
    val onSendBackup: () -> Unit = {},
    /** Eine Einstellung wurde geändert (sofort speichern). */
    val onSettings: (AppSettings) -> Unit = {},
    val onTestVoice: () -> Unit = {},
    val onSelectOam: () -> Unit = {},
    /** Teilkarte löschen (Rückfrage hat der Bildschirm schon gestellt). */
    val onDeletePart: (MapInfo) -> Unit = {},
    /** „Karten holen“: Downloadseite von OpenAndroMaps im Browser öffnen. */
    val onGetMaps: () -> Unit = {},
    /** PMTiles-Karte löschen (Rückfrage hat der Bildschirm schon gestellt). */
    val onDeleteMap: (MapInfo) -> Unit = {},
    val onCancelImport: () -> Unit = {},
    val restore: RestoreUiActions = RestoreUiActions(),
    /** Letzten Absturzbericht ansehen und teilen; null = es gibt keinen, dann fehlt der Knopf. */
    val onCrashReport: (() -> Unit)? = null,
    val elevation: ElevationDataActions = ElevationDataActions(),
)

/**
 * Einstellungen: eine kurze Übersicht mit sechs Zeilen, jede öffnet eine Unterseite ([SettingsPage]). Zurück (Pfeil und
 * Zurück-Taste) führt von der Unterseite zur Übersicht, von dort zur Karte. Gelöscht wird überall erst nach Rückfrage.
 * [startPage] öffnet gleich eine Unterseite; von ihr führt Zurück dorthin, wo man herkam, statt zur nie gesehenen
 * Übersicht. Läuft gerade eine Karten-Übernahme, steht ihr Fortschritt dabei gleich im Bild, danach die neue Karte.
 */
@Composable
fun SettingsScreen(state: SettingsState, actions: SettingsActions, modifier: Modifier = Modifier, startPage: SettingsPage? = null) {
    var page by rememberSaveable { mutableStateOf(startPage) }
    val entry by rememberSaveable { mutableStateOf(startPage) } // gemerkt: nach dem Drehen ist startPage leer
    val atStart = page == entry
    var deleteTile by remember { mutableStateOf<TileEntry?>(null) }
    var deleteElevation by remember { mutableStateOf<String?>(null) }
    var deleteMap by remember { mutableStateOf<MapInfo?>(null) }
    ScreenBackHandler(enabled = !atStart) { page = null }
    Column(modifier = modifier.fillMaxSize()) {
        TsTopBar(
            stringResource(page?.title ?: R.string.settings_title),
            onBack = { if (atStart) actions.onBack() else page = null },
            help = page.help(),
        )
        state.statusText?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(horizontal = TsDimens.screenPadding, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        // Schlüssel: jede Seite beginnt oben, statt die Rollposition der vorigen zu übernehmen.
        key(page) {
            val list = rememberLazyListState()
            if (page == SettingsPage.MAPS) ShowImport(state, list, toProgress = atStart)
            LazyColumn(
                state = list,
                modifier = Modifier.weight(1f).fillMaxWidth().then(if (page == SettingsPage.MAPS) Modifier.selectableGroup() else Modifier),
                verticalArrangement = Arrangement.spacedBy(TsDimens.itemSpacing),
            ) {
                when (page) {
                    null -> settingsOverview(state, onOpen = { page = it })
                    SettingsPage.MAPS -> {
                        mapsSection(state, actions, onAskDelete = { deleteMap = it })
                        routingDataSection(state.routing, actions.routing, onAskDelete = { deleteTile = it })
                        elevationDataSection(
                            state.elevation,
                            shade = state.app.shadeHills,
                            canShade = state.active is MapSource.OpenAndroMaps,
                            onShade = { actions.onSettings(state.app.copy(shadeHills = it)) },
                            actions = actions.elevation,
                            onAskDelete = { deleteElevation = it },
                        )
                    }
                    SettingsPage.NAVIGATION -> navigationSection(state.app, state.voiceTest, actions.onSettings, actions.onTestVoice)
                    SettingsPage.RECORDING -> recordingSection(state.app, actions.onSettings)
                    SettingsPage.DISPLAY -> coordinatesSection(state.app, actions.onSettings)
                    SettingsPage.BACKUP -> {
                        backupSection(state.backup, enabled = state.restore.step == null, actions.onBackup, actions.onSendBackup)
                        restoreSection(state.restore, actions.restore, enabled = !state.backup.running)
                    }
                    SettingsPage.ABOUT -> aboutSection(state.version, state.notice, actions.onCrashReport)
                }
                item(key = "bottom-space") { Spacer(Modifier.height(TsDimens.sectionSpacing)) }
            }
        }
    }
    deleteMap?.let { map ->
        val isPart = map in state.oamParts
        ConfirmDeleteDialog(
            question = stringResource(
                if (isPart) R.string.maps_part_delete_question else R.string.set_map_delete_question, map.title, MapFormat.size(map.sizeBytes),
            ),
            onConfirm = { deleteMap = null; if (isPart) actions.onDeletePart(map) else actions.onDeleteMap(map) },
            onDismiss = { deleteMap = null },
        )
    }
    deleteElevation?.let { name ->
        ConfirmDeleteDialog(
            question = stringResource(R.string.view_dem_delete_question, elevationAreaText(name)),
            onConfirm = { deleteElevation = null; actions.elevation.onDelete(name) },
            onDismiss = { deleteElevation = null },
        )
    }
    deleteTile?.let { tile ->
        ConfirmDeleteDialog(
            question = stringResource(R.string.routing_delete_question, areaText(tile.area), MapFormat.size(tile.sizeBytes ?: 0)),
            onConfirm = { deleteTile = null; actions.routing.onDelete(tile.name) },
            onDismiss = { deleteTile = null },
        )
    }
}
