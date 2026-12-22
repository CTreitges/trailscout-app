package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.map.ImportProgress
import de.ctreitges.locuscraft.ui.components.TsConfirmDialog
import de.ctreitges.locuscraft.ui.components.TsHelpButton
import de.ctreitges.locuscraft.ui.components.TsPrimaryButton
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.settings.ImportProgressRow
import de.ctreitges.locuscraft.ui.theme.TsDimens

/**
 * Kartenfläche ohne Karte (V2, S2, K18): zwei Knöpfe statt einer Wegbeschreibung. [progress] ≠ null: Eine Karte wird
 * gerade übernommen, dann steht hier nur der Fortschritt.
 */
@Composable
fun FirstRunMap(
    progress: ImportProgress?,
    onGetMap: () -> Unit,
    onPickMap: () -> Unit,
    onCancelImport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = MaterialTheme.shapes.large,
        modifier = modifier.fillMaxWidth().padding(TsDimens.screenPadding),
    ) {
        Column(modifier = Modifier.padding(TsDimens.cardPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                stringResource(if (progress == null) R.string.first_map_title else R.string.first_map_importing_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() },
            )
            if (progress != null) {
                ImportProgressRow(progress, onCancelImport)
            } else {
                Text(stringResource(R.string.first_map_text), style = MaterialTheme.typography.bodyLarge)
                TsPrimaryButton(stringResource(R.string.first_map_get), onGetMap, Modifier.fillMaxWidth(), icon = R.drawable.ic_download)
                TsSecondaryButton(stringResource(R.string.first_map_pick), onPickMap, Modifier.fillMaxWidth(), icon = R.drawable.ic_folder)
                TsHelpButton(HelpPlace.EMPTY_MAP, Modifier.fillMaxWidth())
            }
        }
    }
}

/** Der offene Hinweis aus [FirstRunSteps]; ohne offenen Hinweis nichts. */
@Composable
fun FirstRunDialog(steps: FirstRunSteps) {
    val (title, text, confirm) = when (steps.step ?: return) {
        FirstRunStep.LOCATION -> Triple(R.string.first_location_title, R.string.first_location_text, R.string.location_continue)
        FirstRunStep.NOTIFICATIONS -> Triple(R.string.first_notify_title, R.string.first_notify_text, R.string.location_continue)
        FirstRunStep.POWER_SAVING -> Triple(R.string.first_power_title, R.string.first_power_text, R.string.first_power_open)
    }
    TsConfirmDialog(
        title = stringResource(title),
        text = stringResource(text),
        confirmLabel = stringResource(confirm),
        onConfirm = steps::confirm,
        onDismiss = steps::skip,
        dismissLabel = stringResource(if (steps.step == FirstRunStep.POWER_SAVING) R.string.first_power_ignore else R.string.first_not_now),
        help = HelpPlace.FIRST_RUN,
    )
}
