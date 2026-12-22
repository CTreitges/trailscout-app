package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.backup.BackupProgress
import de.ctreitges.locuscraft.ui.theme.TsDimens
import de.ctreitges.locuscraft.ui.theme.tsButtonColors

/** Was der Abschnitt „Sicherung“ anzeigt. */
data class BackupUiState(
    val running: Boolean = false,
    val progress: BackupProgress? = null,
    val message: String? = null,
)

/**
 * Sicherung anlegen auf der Seite „Sicherung“ (der Seitenkopf nennt den Titel): kurzer Hinweis, ein großer Knopf „Sicherung anlegen“ (öffnet die
 * Ordnerwahl), während der Sicherung Fortschritt statt Knopf, danach die Rückmeldung (wird vorgelesen).
 * [enabled] = false, solange eine Sicherung eingespielt wird.
 */
// Context7: Compose Material 3 „Progress indicators“ — LinearProgressIndicator(progress = { … }) bzw. unbestimmt.
fun LazyListScope.backupSection(state: BackupUiState, enabled: Boolean, onBackup: () -> Unit) {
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
            state.message?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
    }
}
