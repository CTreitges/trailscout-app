package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.points.PointForm
import de.ctreitges.locuscraft.recording.SaveForm
import de.ctreitges.locuscraft.ui.components.ScreenBackHandler
import de.ctreitges.locuscraft.ui.components.TsPrimaryButton
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.theme.TsDimens

/**
 * Würde Speichern am Punkt etwas ändern? Leerzeichen am Rand und ein geleerter Name zählen nicht (beides verwirft das
 * Speichern). Der Ordner zählt nur nach eigener Eingabe: Der Vorschlag kann nachladen, während das Formular offen ist.
 */
internal fun pointChanged(initial: PointForm, now: PointForm, folderEdited: Boolean): Boolean =
    nameChanged(initial.name, now.name) || now.symbol != initial.symbol ||
        now.note.trim() != initial.note.trim() || (folderEdited && now.folder.trim() != initial.folder.trim())

/** Wie [pointChanged], für Track und Route. */
internal fun trackChanged(initial: SaveForm, now: SaveForm, folderEdited: Boolean): Boolean =
    nameChanged(initial.name, now.name) || now.activity != initial.activity ||
        now.description.trim() != initial.description.trim() || (folderEdited && now.folder.trim() != initial.folder.trim())

private fun nameChanged(initial: String, now: String) = now.trim().ifEmpty { initial.trim() } != initial.trim()

/**
 * Schließen eines Formulars ohne stillen Verlust: Unverändert ruft es sofort [onDiscard] auf, geändert fragt es erst
 * („Speichern“, „Weiter bearbeiten“, „Verwerfen“). Die Zurück-Geste meldet dieser Baustein selbst an; Zurück-Pfeil und
 * „Abbrechen“ rufen das Ergebnis auf, so gilt überall dieselbe Regel. [backEnabled] = false, solange ein anderer
 * Bildschirm über dem Formular liegt; die Hilfe zählt von selbst.
 */
@Composable
internal fun rememberFormClose(
    changed: Boolean,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    saveEnabled: Boolean = true,
    backEnabled: Boolean = true,
    text: String = stringResource(R.string.form_unsaved_text),
    title: String = stringResource(R.string.form_unsaved_title),
    saveLabel: String = stringResource(R.string.base_save),
): () -> Unit {
    var asking by rememberSaveable { mutableStateOf(false) }
    val close = { if (changed) asking = true else onDiscard() }
    ScreenBackHandler(enabled = backEnabled) { close() }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(title, modifier = Modifier.semantics { heading() }) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(text, style = MaterialTheme.typography.bodyLarge)
                    TsPrimaryButton(saveLabel, { asking = false; onSave() }, Modifier.fillMaxWidth(), enabled = saveEnabled)
                    TsSecondaryButton(stringResource(R.string.form_keep_editing), { asking = false }, Modifier.fillMaxWidth())
                    TextButton(
                        onClick = { asking = false; onDiscard() },
                        modifier = Modifier.fillMaxWidth().heightIn(min = TsDimens.buttonHeight),
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text(stringResource(R.string.form_discard)) }
                }
            },
            confirmButton = {},
        )
    }
    return close
}
