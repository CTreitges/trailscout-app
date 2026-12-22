package de.ctreitges.locuscraft.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.library.TrackActivity
import de.ctreitges.locuscraft.recording.RecordingRules
import de.ctreitges.locuscraft.recording.SaveForm
import de.ctreitges.locuscraft.ui.components.TsFormScaffold
import de.ctreitges.locuscraft.ui.theme.TsDimens

/**
 * Angaben zu einem Track: Name, Beschreibung, Aktivität, Ordner. Gemeinsames Formular für „Track bearbeiten“ (auch
 * „Name ändern“ nach einer Aufzeichnung) und „Route speichern“. [onCancel] schließt ohne Speichern; wurde etwas
 * geändert, fragt das Formular vorher nach und nennt mit [discardText], was beim Verwerfen verloren geht.
 */
@Composable
fun SaveTrackScreen(
    title: String,
    initial: SaveForm,
    summary: String,
    folders: List<String>,
    onSave: (SaveForm) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    discardText: String = stringResource(R.string.form_unsaved_text),
    help: HelpPlace = HelpPlace.LIBRARY,
) {
    var name by rememberSaveable { mutableStateOf(initial.name) }
    var description by rememberSaveable { mutableStateOf(initial.description) }
    var activity by rememberSaveable { mutableStateOf(initial.activity) }
    // Ordnerliste und letzte Aufzeichnung kommen evtl. erst nach dem ersten Zeichnen (auch nach dem Drehen): Vorschlag
    // nachziehen, aber nie über eine eigene Eingabe schreiben.
    var folder by rememberSaveable { mutableStateOf(initial.folder) }
    var folderEdited by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(initial.folder) { folder = RecordingRules.folderAfterSuggestion(folder, folderEdited, initial.folder) }
    val fieldText = TextStyle(fontSize = 20.sp)
    val form = SaveForm(name, description, activity, folder)
    val close = rememberFormClose(
        changed = trackChanged(initial, form, folderEdited),
        onSave = { onSave(form) },
        onDiscard = onCancel,
        text = discardText,
    )

    TsFormScaffold(title = title, onCancel = close, onSave = { onSave(form) }, modifier = modifier, help = help) {
        Text(summary, style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(stringResource(R.string.save_name)) },
            singleLine = true,
            textStyle = fieldText,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = description,
            onValueChange = { description = it },
            label = { Text(stringResource(R.string.save_description)) },
            minLines = 2,
            textStyle = fieldText,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(stringResource(R.string.save_activity), style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BigChip(stringResource(R.string.activity_walk), activity == TrackActivity.WALK, R.drawable.ic_hiking) { activity = TrackActivity.WALK }
            BigChip(stringResource(R.string.activity_bike), activity == TrackActivity.BIKE, R.drawable.ic_directions_bike) { activity = TrackActivity.BIKE }
        }
        OutlinedTextField(
            value = folder,
            onValueChange = {
                folder = it
                folderEdited = true
            },
            label = { Text(stringResource(R.string.save_folder)) },
            singleLine = true,
            textStyle = fieldText,
            modifier = Modifier.fillMaxWidth(),
        )
        FolderSuggestions(folders, folder) {
            folder = it
            folderEdited = true
        }
    }
}

/**
 * Ordner-Vorschläge unter dem Ordnerfeld (alle Formulare und der Import): umbrechend in mehreren Zeilen statt seitlich
 * scrollend — vorher lief die Reihe rechts aus dem Bild und weitere Ordner blieben verborgen (App-Prüfung F6).
 */
// Context7: Compose „Flow layouts“ — FlowRow mit horizontalArrangement/verticalArrangement = spacedBy.
@Composable
internal fun FolderSuggestions(folders: List<String>, selected: String, onPick: (String) -> Unit) {
    if (folders.isEmpty()) return
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        folders.forEach { f -> BigChip(f, selected == f) { onPick(f) } }
    }
}

/** Große Auswahl-Chip, bei jeder Schriftgröße mindestens 48 dp hoch; [icon] (Material Symbol) steht dekorativ vor dem Text. */
@Composable
internal fun BigChip(label: String, selected: Boolean, @DrawableRes icon: Int? = null, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        modifier = Modifier.heightIn(min = TsDimens.minTouch),
        label = { Text(label, fontSize = 18.sp, modifier = Modifier.padding(vertical = 10.dp)) },
        leadingIcon = icon?.let { { Icon(painterResource(it), contentDescription = null, modifier = Modifier.size(20.dp)) } },
    )
}
