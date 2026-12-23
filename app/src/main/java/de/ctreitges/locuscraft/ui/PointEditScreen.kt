package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.io.ExportTarget
import de.ctreitges.locuscraft.io.GeoFormat
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.points.PointForm
import de.ctreitges.locuscraft.points.PointRules
import de.ctreitges.locuscraft.points.PointSymbol
import de.ctreitges.locuscraft.recording.RecordingRules
import de.ctreitges.locuscraft.ui.components.TsFormScaffold
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.theme.TsDimens

/**
 * Punkt anlegen (nach langem Tippen) oder bearbeiten: Name, Foto, Symbol (große Kacheln), Notiz, Ordner.
 * [onDelete] und [onShare] = null bei einem neuen Punkt (es gibt noch nichts zu löschen oder zu teilen).
 * [onCancel] schließt ohne Speichern; wurde etwas geändert, fragt das Formular vorher nach ([rememberFormClose]).
 * [onShowOnMap] zeigt den gespeicherten Punkt auf der Karte (null bei einem neuen Punkt); mit Formular erst nach dem Speichern.
 * Bei ungespeicherten Änderungen fragt das Formular vorher; ohne Speichern bleibt es offen, bis die Karte wirklich kommt.
 * [onMove] stellt die Stelle des Punkts auf der Karte neu ein (null bei einem neuen Punkt); `changed` = hier steht noch Ungespeichertes.
 * [onCompass] öffnet den Kompass mit diesem Punkt als Ziel (bekommt den Namen aus dem Feld).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PointEditScreen(
    initial: PointForm,
    isNew: Boolean,
    coordinates: String,
    folders: List<String>,
    onSave: (PointForm) -> Unit,
    onCancel: () -> Unit,
    onDelete: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onShare: ((PointForm, GeoFormat) -> Unit)? = null,
    onCompass: ((String) -> Unit)? = null,
    onShowOnMap: ((save: PointForm?) -> Unit)? = null,
    onMove: ((changed: Boolean) -> Unit)? = null,
    /** Ist der Ordner mit diesem Namen auf der Karte ausgeblendet? */
    isHiddenFolder: (String) -> Boolean = { false },
    /** Foto-Bereich (F25, [PointPhotoSection]) unter dem Namen; null = ohne. */
    photo: (@Composable () -> Unit)? = null,
    /** false, solange ein Foto übernommen wird (sonst ginge es verloren). */
    saveEnabled: Boolean = true,
    /** Foto im Formular ist neu oder entfernt und noch nicht gespeichert (auch: wird gerade übernommen). */
    photoChanged: Boolean = false,
    /** false, solange ein anderer Bildschirm darüber liegt (Kompass): dann gehört Zurück ihm. */
    backEnabled: Boolean = true,
) {
    var name by rememberSaveable { mutableStateOf(initial.name) }
    var symbol by rememberSaveable { mutableStateOf(initial.symbol) }
    var note by rememberSaveable { mutableStateOf(initial.note) }
    // Die Ordnerliste kommt evtl. erst nach dem ersten Zeichnen (auch nach dem Drehen): Vorschlag nachziehen, aber nie
    // über eine eigene Eingabe schreiben.
    var folder by rememberSaveable { mutableStateOf(initial.folder) }
    var folderEdited by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(initial.folder) { folder = RecordingRules.folderAfterSuggestion(folder, folderEdited, initial.folder) }
    var chooseFormat by rememberSaveable { mutableStateOf(false) }
    val fieldText = TextStyle(fontSize = 20.sp)
    // Vor dem Kompass Fokus lösen: sonst bliebe die Tastatur über dem Kompass offen und tippte ins verdeckte Formular (Review PR #29).
    val focus = LocalFocusManager.current
    val form = PointForm(name, symbol, note, folder)
    val changed = photoChanged || pointChanged(initial, form, folderEdited)
    val close = rememberFormClose(
        changed = changed,
        onSave = { onSave(form) },
        onDiscard = onCancel,
        saveEnabled = saveEnabled,
        backEnabled = backEnabled,
    )
    val toMap = onShowOnMap?.let { show ->
        rememberFormClose(changed, onSave = { show(form) }, onDiscard = { show(null) }, saveEnabled = saveEnabled, backEnabled = false)
    }

    TsFormScaffold(
        title = stringResource(if (isNew) R.string.point_new_title else R.string.point_edit_title),
        onCancel = close,
        onSave = { onSave(form) },
        modifier = modifier,
        saveEnabled = saveEnabled,
        help = HelpPlace.POINT,
    ) {
        Text(coordinates, style = MaterialTheme.typography.bodyLarge)
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(stringResource(R.string.point_name)) },
            singleLine = true,
            textStyle = fieldText,
            modifier = Modifier.fillMaxWidth(),
        )
        photo?.invoke()
        Text(stringResource(R.string.point_symbol), style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PointSymbol.entries.forEach { s -> SymbolTile(s, selected = s == symbol) { symbol = s } }
        }
        OutlinedTextField(
            value = note,
            onValueChange = { note = it },
            label = { Text(stringResource(R.string.point_note)) },
            minLines = 2,
            textStyle = fieldText,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = folder,
            onValueChange = {
                folder = it
                folderEdited = true
            },
            label = { Text(stringResource(R.string.point_folder)) },
            singleLine = true,
            textStyle = fieldText,
            modifier = Modifier.fillMaxWidth(),
        )
        if (isHiddenFolder(folder)) {
            Text(
                stringResource(R.string.vis_point_folder_hidden),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        FolderSuggestions(folders, folder) {
            folder = it
            folderEdited = true
        }
        if (toMap != null) {
            TsSecondaryButton(stringResource(R.string.library_show_on_map), { focus.clearFocus(); toMap() }, Modifier.fillMaxWidth())
        }
        if (onMove != null) {
            TsSecondaryButton(stringResource(R.string.pointplace_move), { focus.clearFocus(); onMove(changed) }, Modifier.fillMaxWidth())
        }
        if (onCompass != null) {
            TsSecondaryButton(stringResource(R.string.compass_point), { focus.clearFocus(); onCompass(name) }, Modifier.fillMaxWidth())
        }
        if (onShare != null) {
            TsSecondaryButton(stringResource(R.string.share), { chooseFormat = true }, Modifier.fillMaxWidth())
        }
        if (onDelete != null) {
            TextButton(
                onClick = onDelete, // ohne Rückfrage: die Meldung danach hat „Rückgängig“
                modifier = Modifier.fillMaxWidth().heightIn(min = TsDimens.minTouch),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text(stringResource(R.string.point_delete)) }
        }
    }
    // Den Punkt gibt es nicht mehr ([pointShare]): Die Formatwahl geht still zu und kommt nicht von selbst wieder.
    LaunchedEffect(onShare == null) { if (onShare == null) chooseFormat = false }
    if (chooseFormat && onShare != null) {
        // Geteilt wird, was gerade im Formular steht (auch ungespeichert).
        ShareFormatDialog(
            onPick = { chooseFormat = false; onShare(form, it) },
            onDismiss = { chooseFormat = false },
        )
    }
}

/**
 * „Teilen“ im Formular: der gespeicherte Punkt mit dem, was gerade im Formular steht. null für einen neuen Punkt und wenn
 * [edit] nicht mehr unter den gespeicherten Punkten steht ([points] null = sie laden noch).
 */
internal fun pointShare(edit: PointEdit, points: List<PointEntity>?, share: (ExportTarget, GeoFormat) -> Unit): ((PointForm, GeoFormat) -> Unit)? {
    if (edit.isNew || points?.none { it.id == edit.point.id } == true) return null
    return { form, format -> share(ExportTarget.Point(PointRules.apply(edit.point, form, null)), format) }
}

/** Große Kachel mit Symbol (28 dp) und Wort darunter; die gewählte ist kräftig umrandet. Sie wächst mit der Schrift. */
@Composable
private fun SymbolTile(symbol: PointSymbol, selected: Boolean, onClick: () -> Unit) {
    val label = stringResource(symbol.label)
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            if (selected) 3.dp else 1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
        ),
        modifier = Modifier.widthIn(min = 84.dp).heightIn(min = 76.dp).semantics {
            role = Role.RadioButton
            this.selected = selected
            contentDescription = label
        },
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(painterResource(symbol.icon), contentDescription = null, modifier = Modifier.size(28.dp))
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Rückfrage vor endgültigem Löschen; „Löschen“ in Fehlerfarbe, „Abbrechen“ daneben. */
@Composable
fun ConfirmDeleteDialog(question: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(question, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text(stringResource(R.string.library_delete), fontSize = 18.sp) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.point_cancel), fontSize = 18.sp) } },
    )
}
