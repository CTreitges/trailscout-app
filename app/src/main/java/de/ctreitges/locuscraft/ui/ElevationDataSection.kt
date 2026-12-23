package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.elevation.DemAreas
import de.ctreitges.locuscraft.elevation.DemTile
import de.ctreitges.locuscraft.elevation.files.ElevationAreas
import de.ctreitges.locuscraft.map.MapFormat
import de.ctreitges.locuscraft.routing.files.DownloadProgress
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.theme.TsDimens

/** Was der Abschnitt „Höhendaten“ anzeigt; [center] = Kartenmitte, null = unbekannt. */
data class ElevationDataState(
    val loaded: List<String> = emptyList(),
    val center: GeoPoint? = null,
    val progress: DownloadProgress? = null,
    val message: String? = null,
) {
    private val nearby = center?.let { DemAreas.around(it.lat, it.lon) }.orEmpty()

    /** Zeilen: die Gebiete rund um die Kartenmitte, dann was sonst geladen ist oder gerade lädt. */
    val rows: List<String> = (nearby + loaded + listOfNotNull(progress?.name)).distinct()

    fun isHere(name: String) = name == nearby.firstOrNull()
}

/** Rückmeldungen des Abschnitts; [onDelete] kommt erst nach der Rückfrage. */
data class ElevationDataActions(
    val onDownload: (String) -> Unit = {},
    val onCancel: () -> Unit = {},
    val onDelete: (String) -> Unit = {},
)

/**
 * Abschnitt „Höhendaten“ der Seite „Karten und Daten“: Schalter „Berge schattieren“ und je Gebiet eine Zeile mit genau
 * einem Knopf (Laden, Abbrechen oder Löschen). Angeboten wird nur die Gegend der Kartenmitte, nicht ganz Deutschland.
 */
internal fun LazyListScope.elevationDataSection(
    state: ElevationDataState,
    shade: Boolean,
    /** Nur OpenAndroMaps kennt Bergschatten: Sonst ist der Schalter gesperrt und der Grund steht darüber. */
    canShade: Boolean,
    onShade: (Boolean) -> Unit,
    actions: ElevationDataActions,
    onAskDelete: (String) -> Unit,
) {
    item(key = "elevation-header") {
        Column(modifier = Modifier.padding(start = TsDimens.screenPadding, end = TsDimens.screenPadding, top = TsDimens.sectionSpacing, bottom = 8.dp)) {
            Text(stringResource(R.string.view_dem_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            val hint = if (state.center == null) R.string.view_dem_hint_no_map else R.string.view_dem_hint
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
    item(key = "elevation-shade") {
        if (!canShade) {
            Text(
                stringResource(R.string.view_needs_oam),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = TsDimens.screenPadding),
            )
        }
        SwitchRow(R.string.view_shade, R.string.view_shade_hint, shade, enabled = canShade, onChange = onShade)
    }
    items(state.rows, key = { "elevation-$it" }) { name ->
        AreaRow(name, state, actions, onAskDelete = { onAskDelete(name) })
    }
}

@Composable
private fun AreaRow(name: String, state: ElevationDataState, actions: ElevationDataActions, onAskDelete: () -> Unit) {
    val area = elevationAreaText(name)
    val loaded = name in state.loaded
    val progress = state.progress?.takeIf { it.name == name }
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().padding(horizontal = TsDimens.screenPadding),
    ) {
        Column(modifier = Modifier.padding(TsDimens.cardPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(area, style = MaterialTheme.typography.titleLarge)
            if (state.isHere(name)) Text(stringResource(R.string.view_dem_here), style = MaterialTheme.typography.bodyLarge)
            val status = if (loaded) stringResource(R.string.view_dem_loaded, MapFormat.size(DemTile.HGT_BYTES)) else stringResource(R.string.view_dem_missing)
            Text(status, style = MaterialTheme.typography.bodyLarge)
            when {
                progress != null -> DownloadProgressRow(progress, onCancel = actions.onCancel)
                // Mehrere gleiche Knöpfe untereinander: Der Vorleser nennt das Gebiet dazu.
                loaded -> {
                    val label = stringResource(R.string.view_dem_delete_label, area)
                    TsSecondaryButton(stringResource(R.string.routing_delete), onAskDelete, Modifier.semantics { contentDescription = label })
                }
                else -> {
                    val label = stringResource(R.string.view_dem_load_label, area)
                    TsSecondaryButton(
                        stringResource(R.string.routing_download),
                        onClick = { actions.onDownload(name) },
                        modifier = Modifier.semantics { contentDescription = label },
                        enabled = state.progress == null,
                    )
                }
            }
        }
    }
}

@Composable
internal fun elevationAreaText(name: String): String = ElevationAreas.text(LocalContext.current.resources, name)
