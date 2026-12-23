package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.backup.BackupProgress
import de.ctreitges.locuscraft.backup.BackupRunner
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.theme.TsDimens
import de.ctreitges.locuscraft.ui.theme.tsButtonColors

/** Was der Abschnitt „Sicherung“ anzeigt. */
data class BackupUiState(
    val running: Boolean = false,
    val progress: BackupProgress? = null,
    val message: String? = null,
    /** Eben angelegt und noch da: „Sicherung verschicken“ steht unter der Meldung. */
    val canSend: Boolean = false,
)

fun BackupRunner.uiState() = BackupUiState(running, progress, message, canSend = saved != null)

/**
 * Sicherung anlegen auf der Seite „Sicherung“ (der Seitenkopf nennt den Titel): kurzer Hinweis, ein großer Knopf „Sicherung anlegen“ (öffnet die
 * Ordnerwahl), während der Sicherung Fortschritt statt Knopf, danach die Rückmeldung (wird vorgelesen) und „Sicherung verschicken“.
 * [enabled] = false, solange eine Sicherung eingespielt wird.
 */
// Context7: Compose Material 3 „Progress indicators“ — LinearProgressIndicator(progress = { … }) bzw. unbestimmt.
fun LazyListScope.backupSection(state: BackupUiState, enabled: Boolean, onBackup: () -> Unit, onSend: () -> Unit) {
    item(key = "backup") {
        Column(
            modifier = Modifier.fillMaxWidth()
                .padding(horizontal = TsDimens.screenPadding),
        ) {
            Text(stringResource(R.string.backup_hint), style = MaterialTheme.typography.bodyLarge)
            if (state.running) {
                val progress = state.progress
                if (progress == null || progress.total == 0) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
                    Text(stringResource(R.string.backup_running), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 8.dp))
                } else {
                    LinearProgressIndicator(
                        progress = { progress.done.toFloat() / progress.total },
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    )
                    Text(
                        stringResource(R.string.backup_progress, progress.done, progress.total),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            } else {
                Button(
                    onClick = onBackup,
                    enabled = enabled,
                    colors = tsButtonColors(),
                    modifier = Modifier.padding(top = 12.dp).heightIn(min = TsDimens.buttonHeight),
                ) { Text(stringResource(R.string.backup_start), fontSize = 18.sp) }
            }
            BackupResult(state, onSend)
        }
    }
}

/**
 * Rückmeldung (wird vorgelesen), nach dem Anlegen darunter, was in der Datei steckt, und „Sicherung verschicken“. Eine neue
 * Rückmeldung rollt ins Bild: Quer oder bei großer Schrift läge sie samt Knopf unter dem Rand.
 */
@Composable
private fun BackupResult(state: BackupUiState, onSend: () -> Unit) {
    val messagePlace = remember { BringIntoViewRequester() }
    val sendPlace = remember { BringIntoViewRequester() }
    var shown by rememberSaveable { mutableStateOf(state.message) }
    LaunchedEffect(state.message) {
        if (state.message != null && state.message != shown) {
            withFrameNanos { } // erst messen, dann rollen (wie in LibraryScreen)
            (if (state.canSend) sendPlace else messagePlace).bringIntoView()
        }
        shown = state.message
    }
    state.message?.let {
        Text(
            it,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 8.dp).bringIntoViewRequester(messagePlace).semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
    if (state.canSend) {
        Column(modifier = Modifier.padding(top = 16.dp).bringIntoViewRequester(sendPlace)) {
            Text(stringResource(R.string.backupsend_content), style = MaterialTheme.typography.bodyLarge)
            TsSecondaryButton(stringResource(R.string.backupsend_send), onSend, Modifier.padding(top = 8.dp))
        }
    }
}
