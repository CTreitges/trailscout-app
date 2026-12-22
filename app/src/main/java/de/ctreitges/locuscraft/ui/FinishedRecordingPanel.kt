package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.recording.LiveFormat
import de.ctreitges.locuscraft.ui.components.TsConfirmDialog
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.theme.TsDimens

data class FinishedRecordingActions(
    val onRename: () -> Unit,
    val onContinue: () -> Unit,
    val onDiscard: () -> Unit,
    val onRetry: () -> Unit,
    val onClose: () -> Unit,
    val onAllowLocation: () -> Unit,
    val onStorage: () -> Unit,
)

/**
 * Feld unter der Karte nach „Stopp“: Die Aufzeichnung ist schon gespeichert, hier lässt sie sich benennen, fortsetzen
 * oder verwerfen. Ging das Speichern schief, sagt das Feld das und bietet „Noch einmal versuchen“ an.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FinishedRecordingPanel(finished: FinishedRecording, actions: FinishedRecordingActions) {
    var confirmDiscard by rememberSaveable(finished.track.id) { mutableStateOf(false) }
    val unsaved = !finished.saved
    val problemText = when (finished.problem) {
        FinishProblem.NOT_SAVED -> R.string.rec_save_failed
        FinishProblem.NO_PERMISSION -> R.string.form_recording_no_permission
        FinishProblem.ACTION_FAILED -> R.string.form_recording_action_failed
        null -> null
    }
    val colors = MaterialTheme.colorScheme
    // Bei großer Schrift oder quer höchstens knapp die halbe Höhe: Karte und Navigation darunter bleiben sichtbar.
    val maxHeight = (LocalConfiguration.current.screenHeightDp * MAX_SCREEN_SHARE).dp
    Surface(color = colors.surfaceContainerHigh, modifier = Modifier.fillMaxWidth().heightIn(max = maxHeight)) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = TsDimens.screenPadding, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                Text(
                    stringResource(if (unsaved) R.string.rec_save_failed_title else R.string.form_recording_saved),
                    style = MaterialTheme.typography.titleLarge,
                    color = if (unsaved) colors.error else Color.Unspecified,
                )
                Text(finished.track.name, style = MaterialTheme.typography.bodyLarge)
                Text(
                    "${LiveFormat.distance(finished.distanceM)} · ${LiveFormat.duration(finished.durationMillis)}",
                    style = MaterialTheme.typography.bodyLarge,
                )
                problemText?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyLarge, color = colors.error) }
                finished.hiddenFolder?.let {
                    Text(stringResource(R.string.form_recording_hidden, it), style = MaterialTheme.typography.bodyLarge)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Abhilfe zuerst: Der Knopf passt zur Meldung darüber.
                when (finished.problem) {
                    FinishProblem.NO_PERMISSION -> TsSecondaryButton(stringResource(R.string.rec_action_allow), actions.onAllowLocation)
                    FinishProblem.NOT_SAVED, FinishProblem.ACTION_FAILED ->
                        TsSecondaryButton(stringResource(R.string.rec_action_storage), actions.onStorage)
                    null -> Unit
                }
                if (unsaved) {
                    TsSecondaryButton(stringResource(R.string.form_recording_retry), actions.onRetry)
                } else {
                    TsSecondaryButton(stringResource(R.string.form_recording_rename), actions.onRename)
                }
                TsSecondaryButton(stringResource(R.string.save_continue), actions.onContinue)
                TextButton(
                    onClick = { confirmDiscard = true },
                    modifier = Modifier.heightIn(min = TsDimens.buttonHeight),
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                ) { Text(stringResource(R.string.save_discard)) }
                // Nicht gespeichert: Das Feld bleibt, bis das geklärt ist.
                if (!unsaved) {
                    TextButton(onClick = actions.onClose, modifier = Modifier.heightIn(min = TsDimens.buttonHeight)) {
                        Text(stringResource(R.string.base_message_close))
                    }
                }
            }
        }
    }
    if (confirmDiscard) {
        TsConfirmDialog(
            title = stringResource(R.string.form_recording_discard_title),
            text = stringResource(R.string.save_discard_question),
            confirmLabel = stringResource(R.string.save_discard),
            onConfirm = { confirmDiscard = false; actions.onDiscard() },
            onDismiss = { confirmDiscard = false },
            destructive = true,
        )
    }
}

private const val MAX_SCREEN_SHARE = 0.45f
