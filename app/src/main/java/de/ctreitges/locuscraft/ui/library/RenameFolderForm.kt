package de.ctreitges.locuscraft.ui.library

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.library.FolderRename
import de.ctreitges.locuscraft.ui.components.ScreenBackHandler
import de.ctreitges.locuscraft.ui.components.TsFormScaffold
import kotlinx.coroutines.launch

/**
 * Ordner umbenennen. [onRename] meldet das Ergebnis (null = nicht gespeichert); nur bei Erfolg geht das Formular zu,
 * sonst bleibt die Eingabe stehen und darunter der Grund.
 */
@Composable
internal fun RenameFolderForm(
    name: String,
    onName: (String) -> Unit,
    onRename: suspend (String) -> FolderRename?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var problem by remember { mutableStateOf<Int?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    ScreenBackHandler(onBack = onClose)
    TsFormScaffold(
        title = stringResource(R.string.lib_rename_title),
        onCancel = onClose,
        onSave = {
            saving = true
            scope.launch {
                val result = onRename(name)
                saving = false
                if (result == FolderRename.DONE) onClose() else problem = problemOf(result)
            }
        },
        modifier = modifier,
        saveEnabled = !saving,
        help = HelpPlace.LIBRARY,
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = {
                onName(it)
                problem = null
            },
            label = { Text(stringResource(R.string.lib_rename_label)) },
            singleLine = true,
            isError = problem != null,
            supportingText = problem?.let { reason ->
                { Text(stringResource(reason), Modifier.semantics { liveRegion = LiveRegionMode.Assertive }) }
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@StringRes
private fun problemOf(result: FolderRename?): Int = when (result) {
    FolderRename.TAKEN -> R.string.lib_rename_taken
    FolderRename.EMPTY -> R.string.lib_rename_empty
    FolderRename.GONE -> R.string.lib_rename_gone
    FolderRename.DONE, null -> R.string.lib_change_failed
}
