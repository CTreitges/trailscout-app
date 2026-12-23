package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.io.GeoDocument
import de.ctreitges.locuscraft.io.GeoError
import de.ctreitges.locuscraft.io.GeoFormat
import de.ctreitges.locuscraft.io.ImportCounts
import de.ctreitges.locuscraft.map.MapFileKind
import de.ctreitges.locuscraft.map.MapFormat
import de.ctreitges.locuscraft.map.MapImportPreview
import de.ctreitges.locuscraft.search.PhotonParser
import de.ctreitges.locuscraft.ui.components.TsFormScaffold
import de.ctreitges.locuscraft.ui.components.TsPrimaryButton
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.components.TsTopBar
import de.ctreitges.locuscraft.ui.theme.TsDimens

/** Ablauf „Datei übernehmen“: lesen → Vorschau mit Anzahl und Ordner → übernehmen → Ergebnis (oder Fehler). */
sealed interface ImportState {
    data object Reading : ImportState
    data class Preview(val document: GeoDocument, val format: GeoFormat, val fileName: String, val folder: String) : ImportState

    /**
     * Kartendatei von außen: erst nach Tippen geht sie an den Karten-Import (TS-SEC-01). [fileName] und [sizeBytes]
     * meldet der Dateianbieter (Name unverändert, leer = keiner; Größe null = unbekannt).
     */
    data class MapPreview(val fileName: String, val sizeBytes: Long?, val preview: MapImportPreview) : ImportState
    data object Importing : ImportState
    data class Done(val counts: ImportCounts, val folder: String) : ImportState
    data class Failed(val error: GeoError) : ImportState
    data object SaveFailed : ImportState

    /** Bildschirm wurde während des Übernehmens neu aufgebaut; ob es fertig wurde, zeigt die Bibliothek. */
    data object Interrupted : ImportState
}

data class ImportActions(
    val onImport: (folder: String) -> Unit,
    val onImportMap: () -> Unit,
    val onCancel: () -> Unit,
    val onShowMap: () -> Unit,
)

/**
 * Zuerst nur zeigen, was in der Datei steht (Tracks, Trackpunkte, Punkte), dann mit einem großen Knopf in einen Ordner
 * übernehmen. Nichts wird übernommen, bevor man tippt. Vorschau und Karten-Rückfrage sind Formulare mit festen Knöpfen
 * wie die übrigen, Fortschritt und Ergebnis nur ein Kopf mit Text darunter.
 */
@Composable
fun ImportScreen(
    state: ImportState,
    folders: List<String>,
    actions: ImportActions,
    modifier: Modifier = Modifier,
    isHiddenFolder: (String) -> Boolean = { false },
) {
    when (state) {
        is ImportState.Preview -> Preview(state, folders, actions, isHiddenFolder, modifier)
        is ImportState.MapPreview -> MapPreview(state, actions, modifier)
        ImportState.Reading -> StatusScreen(actions, modifier) { Busy(stringResource(R.string.import_reading)) }
        ImportState.Importing -> StatusScreen(actions, modifier) { Busy(stringResource(R.string.import_importing)) }
        is ImportState.Done -> {
            val folder = state.folder.ifEmpty { stringResource(R.string.library_no_folder) }
            Result(stringResource(R.string.import_done, state.counts.tracks, state.counts.points, folder), actions, modifier, showMap = true)
        }
        is ImportState.Failed -> Result(stringResource(errorText(state.error)), actions, modifier)
        ImportState.SaveFailed -> Result(stringResource(R.string.import_save_failed), actions, modifier)
        ImportState.Interrupted -> Result(stringResource(R.string.import_interrupted), actions, modifier, showMap = true)
    }
}

/** Fortschritt und Ergebnis: Kopf mit Zurück (= „Schließen“), darunter scrollender Inhalt. */
@Composable
private fun StatusScreen(actions: ImportActions, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxSize()) {
        TsTopBar(stringResource(R.string.import_title), onBack = actions.onCancel, help = HelpPlace.IMPORT)
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = TsDimens.screenPadding, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(TsDimens.itemSpacing),
            content = content,
        )
    }
}

@Composable
private fun Result(text: String, actions: ImportActions, modifier: Modifier, showMap: Boolean = false) = StatusScreen(actions, modifier) {
    Text(text, style = MaterialTheme.typography.titleLarge)
    if (showMap) TsPrimaryButton(stringResource(R.string.import_show_map), actions.onShowMap, Modifier.fillMaxWidth())
    TsSecondaryButton(stringResource(R.string.import_close), actions.onCancel, Modifier.fillMaxWidth())
}

@Composable
private fun Preview(
    state: ImportState.Preview,
    folders: List<String>,
    actions: ImportActions,
    isHiddenFolder: (String) -> Boolean,
    modifier: Modifier,
) {
    var folder by rememberSaveable(state.folder) { mutableStateOf(state.folder) }
    val doc = state.document
    val close = rememberFormClose(
        changed = folder.trim() != state.folder.trim(),
        onSave = { actions.onImport(folder) },
        onDiscard = actions.onCancel,
        title = stringResource(R.string.form_import_unsaved_title),
        text = stringResource(R.string.form_import_unsaved_text),
        saveLabel = stringResource(R.string.import_button),
    )
    TsFormScaffold(
        title = stringResource(R.string.import_title),
        onCancel = close,
        onSave = { actions.onImport(folder) },
        modifier = modifier,
        saveLabel = stringResource(R.string.import_button),
        help = HelpPlace.IMPORT,
    ) {
        Text("${state.fileName} (${state.format.name})", style = MaterialTheme.typography.bodyLarge)
        Text(
            stringResource(R.string.import_counts, doc.tracks.size, doc.tracks.sumOf { it.pointCount }, doc.waypoints.size),
            style = MaterialTheme.typography.titleLarge,
        )
        if (doc.skipped > 0) {
            Text(stringResource(R.string.import_skipped, doc.skipped), style = MaterialTheme.typography.bodyLarge)
        }
        OutlinedTextField(
            value = folder,
            onValueChange = { folder = it },
            label = { Text(stringResource(R.string.import_folder)) },
            singleLine = true,
            textStyle = TextStyle(fontSize = 20.sp),
            modifier = Modifier.fillMaxWidth(),
        )
        if (isHiddenFolder(folder)) {
            Text(stringResource(R.string.library_folder_hidden), style = MaterialTheme.typography.bodyLarge)
        }
        FolderSuggestions(folders, folder) { folder = it }
    }
}

/** Rückfrage vor dem Karten-Import: Dateiname, Größe, Art und ausdrücklich, was ersetzt wird. Nichts geschieht vor dem Tippen. */
@Composable
private fun MapPreview(state: ImportState.MapPreview, actions: ImportActions, modifier: Modifier) = TsFormScaffold(
    title = stringResource(R.string.import_map_title),
    onCancel = actions.onCancel,
    onSave = actions.onImportMap,
    modifier = modifier,
    saveLabel = stringResource(R.string.import_button),
    help = HelpPlace.MAPS_AND_DATA,
) {
    // Der Name kommt vom fremden Dateianbieter: ohne Steuer- und Richtungszeichen und gekürzt zeigen.
    val name = PhotonParser.clean(state.fileName) ?: stringResource(R.string.import_map_no_name)
    val size = state.sizeBytes?.takeIf { it > 0 }?.let(MapFormat::size) ?: stringResource(R.string.import_map_size_unknown)
    Text("$name · $size", style = MaterialTheme.typography.bodyLarge)
    Text(stringResource(kindText(state.preview.kind)), style = MaterialTheme.typography.titleLarge)
    state.preview.replacedMap?.let {
        Text(stringResource(R.string.import_map_replaces, it), style = MaterialTheme.typography.titleLarge)
    }
    if (state.preview.mayReplaceMore) {
        Text(stringResource(R.string.import_map_may_replace), style = MaterialTheme.typography.bodyLarge)
    }
    Text(stringResource(R.string.import_map_hint), style = MaterialTheme.typography.bodyLarge)
}

private fun kindText(kind: MapFileKind) = when (kind) {
    MapFileKind.PMTILES -> R.string.import_map_kind_pmtiles
    MapFileKind.OAM_MAP -> R.string.import_map_kind_oam
    MapFileKind.ZIP -> R.string.import_map_kind_zip
}

@Composable
private fun Busy(text: String) {
    CircularProgressIndicator()
    Text(text, style = MaterialTheme.typography.titleLarge)
}

private fun errorText(error: GeoError) = when (error) {
    GeoError.UNKNOWN_FORMAT -> R.string.import_error_format
    GeoError.UNREADABLE -> R.string.import_error_unreadable
    GeoError.UNSAFE -> R.string.import_error_unsafe
    GeoError.TOO_LARGE -> R.string.import_error_too_large
    GeoError.EMPTY -> R.string.import_error_empty
    GeoError.READ_FAILED -> R.string.import_error_read
    GeoError.MAP_FILE -> R.string.import_error_map
}
