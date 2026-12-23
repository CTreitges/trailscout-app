package de.ctreitges.locuscraft.ui.library

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.ui.LibraryController
import de.ctreitges.locuscraft.ui.theme.TsDimens
import kotlinx.coroutines.delay

/** So lange nimmt nach einer Entscheidung nur derselbe Eintrag Tipps an: Ein Doppeltipp trifft nie den nächsten. */
internal const val TAP_PAUSE_MS = 1_000L

/** Hinweise über Karte und Formularen, wenn etwas nicht gespeichert werden konnte. */
@Composable
fun LibraryDialogs(library: LibraryController, onStorage: () -> Unit) {
    var decided by remember { mutableStateOf<Any?>(null) }
    LaunchedEffect(decided) {
        if (decided != null) {
            delay(TAP_PAUSE_MS)
            decided = null
        }
    }
    /** Knopf, der über [entry] entscheidet, und nur über ihn. */
    val decision: @Composable (Any, String, () -> Unit) -> Unit = { entry, text, action ->
        DialogButton(text, enabled = decided == null || decided === entry) {
            decided = entry
            action()
        }
    }
    if (library.saveFailed) {
        SaveFailedDialog(
            text = stringResource(R.string.lib_save_failed),
            onClose = library::dismissSaveFailed,
            buttons = {
                decision(library, stringResource(R.string.library_close), library::dismissSaveFailed)
                decision(library, stringResource(R.string.rec_action_storage)) {
                    library.dismissSaveFailed()
                    onStorage()
                }
            },
        )
    }
    ShowOnMapDialog(library.showOnMap)
    // „Rückgängig“ ist gescheitert; auch hier entscheiden nur die Knöpfe, sonst wäre das Gelöschte aus Versehen weg.
    library.undoFailed?.let { item ->
        MessageDialog(
            title = stringResource(R.string.lib_undo_failed_title),
            text = stringResource(R.string.lib_undo_failed, item.name),
            onClose = {},
        ) {
            decision(item, stringResource(R.string.lib_undo_discard)) { library.discardUndo(item) }
            DialogButton(stringResource(R.string.rec_action_storage), onClick = onStorage)
            decision(item, stringResource(R.string.form_recording_retry)) { library.retryUndo(item) }
        }
    }
    val quick = library.quickPoints
    quick.failed?.let { spot ->
        SaveFailedDialog(
            text = stringResource(R.string.lib_quick_failed),
            onClose = {}, // nur über die Knöpfe: Daneben tippen darf den Punkt nicht verwerfen
            buttons = {
                decision(spot, stringResource(R.string.form_discard), quick::giveUp)
                DialogButton(stringResource(R.string.rec_action_storage), onClick = onStorage)
                decision(spot, stringResource(R.string.form_recording_retry), quick::retry)
            },
        )
    }
}

/** Der Weg wird nachgerechnet; Zurück bricht ab wie der Knopf. */
@Composable
fun PreparingDialog(onCancel: () -> Unit) = MessageDialog(
    title = stringResource(R.string.lib_preparing_title),
    text = stringResource(R.string.lib_preparing_text),
    onClose = onCancel,
) { DialogButton(stringResource(R.string.base_cancel), onClick = onCancel) }

@Composable
private fun SaveFailedDialog(text: String, onClose: () -> Unit, buttons: @Composable () -> Unit) =
    MessageDialog(stringResource(R.string.rec_save_failed_title), text, onClose, buttons)

/** Die Knöpfe stehen alle in `confirmButton`: AlertDialog bricht sie bei großer Schrift untereinander um. */
@Composable
private fun MessageDialog(title: String, text: String, onClose: () -> Unit, buttons: @Composable () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title, modifier = Modifier.semantics { heading() }) },
        text = { Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { buttons() },
    )
}

@Composable
private fun DialogButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.heightIn(min = TsDimens.minTouch)) { Text(text) }
}
