package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import de.ctreitges.locuscraft.ui.theme.TsOutlinedButton
import de.ctreitges.locuscraft.ui.theme.tsOutlinedButtonColors
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.map.MapFormat
import de.ctreitges.locuscraft.routing.TileArea
import de.ctreitges.locuscraft.routing.TileName
import de.ctreitges.locuscraft.routing.files.DownloadProgress
import de.ctreitges.locuscraft.routing.files.RoutingAreas
import de.ctreitges.locuscraft.routing.files.TileEntry
import de.ctreitges.locuscraft.ui.theme.TsDimens
import de.ctreitges.locuscraft.ui.theme.tsButtonColors

/** Was der Abschnitt „Routing-Daten“ anzeigt. */
data class RoutingDataState(
    val entries: List<TileEntry>,
    val progress: DownloadProgress?,
    val message: String?,
)

/** Rückmeldungen des Abschnitts; [onDelete] kommt erst nach der Rückfrage. */
data class RoutingDataActions(
    val onDownload: (String) -> Unit,
    val onCancel: () -> Unit,
    val onDelete: (String) -> Unit,
)

/**
 * Abschnitt „Routing-Daten“ der Einstellungen: je Gebiet eine große Zeile (Gebiet in Worten, Kachelname, Größe oder
 * „nicht geladen“) mit genau einem Knopf — Laden, während des Ladens Fortschritt und Abbrechen, geladen Löschen.
 * Die letzte Rückmeldung steht über der Liste und wird vorgelesen.
 */
fun LazyListScope.routingDataSection(state: RoutingDataState, actions: RoutingDataActions, onAskDelete: (TileEntry) -> Unit) {
    item(key = "routing-header") {
        Column(modifier = Modifier.padding(start = TsDimens.screenPadding, end = TsDimens.screenPadding, top = TsDimens.sectionSpacing, bottom = 8.dp)) {
            Text(stringResource(R.string.routing_data), style = MaterialTheme.typography.titleLarge)
            val hint = if (state.entries.isEmpty()) R.string.routing_data_empty else R.string.routing_data_hint
            Text(stringResource(hint), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 4.dp))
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
    items(state.entries, key = { "routing-${it.name}" }) { entry ->
        TileRow(
            entry = entry,
            progress = state.progress?.takeIf { it.name == entry.name },
            busy = state.progress != null,
            actions = actions,
            onAskDelete = { onAskDelete(entry) },
        )
    }
}

@Composable
private fun TileRow(
    entry: TileEntry,
    progress: DownloadProgress?,
    busy: Boolean,
    actions: RoutingDataActions,
    onAskDelete: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().padding(horizontal = TsDimens.screenPadding),
    ) {
        Column(modifier = Modifier.padding(TsDimens.cardPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(areaText(entry.area), style = MaterialTheme.typography.titleLarge)
            val status = entry.sizeBytes?.let { stringResource(R.string.routing_tile_loaded, entry.name, MapFormat.size(it)) }
                ?: stringResource(R.string.routing_tile_missing, entry.name)
            Text(status, style = MaterialTheme.typography.bodyLarge)
            if (progress != null) {
                DownloadProgressRow(progress, onCancel = actions.onCancel)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (entry.loaded) {
                        TsOutlinedButton(
                            onClick = onAskDelete,
                            colors = tsOutlinedButtonColors(MaterialTheme.colorScheme.error),
                            modifier = Modifier.heightIn(min = TsDimens.buttonHeight),
                        ) { Text(stringResource(R.string.routing_delete), fontSize = 18.sp) }
                    } else {
                        Button(
                            onClick = { actions.onDownload(entry.name) },
                            enabled = !busy,
                            colors = tsButtonColors(),
                            modifier = Modifier.heightIn(min = TsDimens.buttonHeight),
                        ) { Text(stringResource(R.string.routing_download), fontSize = 18.sp) }
                    }
                }
            }
        }
    }
}

/** Gebiet in Worten: bekannte Orte oder „50–55° Nord, 5–10° Ost“ ([RoutingAreas]). */
@Composable
internal fun areaText(area: TileArea): String =
    RoutingAreas.text(LocalContext.current.resources, TileName.forPoint(area.south + 1.0, area.west + 1.0))

/** „12 MB von 450 MB geladen (3 %)“ bzw. „Verbindung wird aufgebaut …“. */
@Composable
internal fun progressText(progress: DownloadProgress): String {
    val expected = progress.expectedBytes ?: return stringResource(R.string.routing_progress_start)
    val percent = (progress.receivedBytes.toDouble() / expected).coerceIn(0.0, 1.0) * 100
    return stringResource(R.string.routing_progress, MapFormat.size(progress.receivedBytes), MapFormat.size(expected), percent.toInt())
}

// Context7: Compose Material 3 „Progress indicators“ — LinearProgressIndicator(progress = { … }) für bestimmten Fortschritt,
// ohne progress-Parameter unbestimmt.
@Composable
internal fun DownloadProgressRow(progress: DownloadProgress, onCancel: () -> Unit) {
    val expected = progress.expectedBytes
    if (expected == null) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    } else {
        val fraction = (progress.receivedBytes.toDouble() / expected).coerceIn(0.0, 1.0)
        LinearProgressIndicator(progress = { fraction.toFloat() }, modifier = Modifier.fillMaxWidth())
    }
    Text(progressText(progress), style = MaterialTheme.typography.bodyLarge)
    TsOutlinedButton(onClick = onCancel, modifier = Modifier.heightIn(min = TsDimens.buttonHeight)) {
        Text(stringResource(R.string.routing_cancel), fontSize = 18.sp)
    }
}
