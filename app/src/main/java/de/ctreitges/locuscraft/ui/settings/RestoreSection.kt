package de.ctreitges.locuscraft.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.backup.RestorePreview
import de.ctreitges.locuscraft.backup.RestoreStep
import de.ctreitges.locuscraft.backup.unreadableText
import de.ctreitges.locuscraft.backup.unsavedText
import de.ctreitges.locuscraft.ui.components.TsPrimaryButton
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.theme.TsDimens
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Was der Abschnitt „Sicherung einspielen“ anzeigt; [step] null = nichts läuft. */
data class RestoreUiState(val step: RestoreStep? = null, val message: String? = null)

/** Rückmeldungen des Abschnitts; geschrieben wird erst nach [onConfirm]. */
data class RestoreUiActions(val onPick: () -> Unit = {}, val onConfirm: () -> Unit = {}, val onCancel: () -> Unit = {})

/**
 * Abschnitt „Sicherung einspielen“: Datei wählen, Prüfung mit „Abbrechen“, Vorschau (neu und schon vorhanden) mit
 * „Einspielen“, dann die Rückmeldung. Beim Schreiben gibt es kein Abbrechen: alles oder nichts. [enabled] = false,
 * solange eine Sicherung angelegt wird.
 */
internal fun LazyListScope.restoreSection(state: RestoreUiState, actions: RestoreUiActions, enabled: Boolean) {
    item(key = "restore") {
        Column(
            modifier = Modifier.fillMaxWidth().padding(start = TsDimens.screenPadding, end = TsDimens.screenPadding, top = TsDimens.sectionSpacing),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.set_restore_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.set_restore_hint), style = MaterialTheme.typography.bodyLarge)
            when (val step = state.step) {
                null -> TsSecondaryButton(stringResource(R.string.set_restore_pick), actions.onPick, enabled = enabled)
                RestoreStep.Checking -> {
                    Working(R.string.set_restore_checking)
                    TsSecondaryButton(stringResource(R.string.base_cancel), actions.onCancel)
                }
                is RestoreStep.Preview -> Preview(step, actions)
                RestoreStep.Restoring -> Working(R.string.set_restore_running)
            }
            state.message?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
    }
}

@Composable
private fun Working(text: Int) {
    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    Text(stringResource(text), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
private fun Preview(step: RestoreStep.Preview, actions: RestoreUiActions) {
    val content = step.content
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(TsDimens.cardPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.set_restore_preview_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite },
            )
            previewLines(content, restoreDate(step.created)).forEach { Text(it, style = MaterialTheme.typography.bodyLarge) }
            if (content.nothingNew) {
                TsSecondaryButton(stringResource(R.string.set_restore_close), actions.onCancel, Modifier.fillMaxWidth())
            } else {
                TsPrimaryButton(stringResource(R.string.set_restore_confirm), actions.onConfirm, Modifier.fillMaxWidth())
                TsSecondaryButton(stringResource(R.string.base_cancel), actions.onCancel, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun previewLines(content: RestorePreview, date: String?): List<String> = listOfNotNull(
    date?.let { stringResource(R.string.set_restore_created, it) },
    stringResource(R.string.set_restore_tracks, content.newTracks, content.tracks - content.newTracks),
    stringResource(R.string.set_restore_points, content.newPoints, content.points - content.newPoints),
    if (content.newFolders > 0) stringResource(R.string.set_restore_folders, content.newFolders) else null,
    if (content.unsaved > 0) stringResource(unsavedText(content.unsaved), content.unsaved) else null,
    if (content.unreadable > 0) stringResource(unreadableText(content.unreadable), content.unreadable) else null,
    stringResource(if (content.nothingNew) R.string.set_restore_nothing_new else R.string.set_restore_renamed),
)

private val DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy, HH:mm", Locale.GERMANY)

/** „22.12.2026, 04:00“ in der Zeit des Handys; null, wenn die Angabe aus der Sicherung keine ISO-Zeit ist. */
internal fun restoreDate(created: String?, zone: ZoneId = ZoneId.systemDefault()): String? = try {
    created?.let { DATE.format(Instant.parse(it).atZone(zone)) }
} catch (e: DateTimeException) {
    null
}
