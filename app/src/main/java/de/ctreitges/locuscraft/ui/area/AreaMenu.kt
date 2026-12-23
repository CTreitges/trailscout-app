package de.ctreitges.locuscraft.ui.area

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.area.AreaRegion
import de.ctreitges.locuscraft.area.MapPart
import de.ctreitges.locuscraft.share.GeoBox
import de.ctreitges.locuscraft.ui.MenuSheet
import de.ctreitges.locuscraft.ui.components.TsPrimaryButton
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.theme.TsDimens
import kotlinx.coroutines.launch

/**
 * „Daten für diese Gegend“ aus dem Menü. Die Gegend sucht [finder] einmal beim Öffnen; danach steht sie fest, auch wenn die
 * Karte weiterläuft oder das Handy gedreht wird. [source] darf Dateien lesen, es läuft nicht auf dem Haupt-Faden.
 */
@Composable
internal fun AreaMenuSheet(finder: AreaFinder, source: suspend () -> AreaSource, actions: AreaActions, onClose: () -> Unit) {
    var region by rememberSaveable(stateSaver = RegionSaver) { mutableStateOf<AreaRegion?>(null) }
    var unknown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (region == null) {
            region = finder.find()
            unknown = region == null
        }
    }
    val scope = rememberCoroutineScope()
    val reader by produceState<AreaSource?>(null) { value = source() }
    val loading = rememberAreaLoading(reader?.queue)
    val online = reader.isOnline()
    LaunchedEffect(online) { if (loading.answer == LoadAnswer.NoInternet) loading.dismiss() } // das Netz hat gewechselt, die Antwort ist alt
    MenuSheet(onClose, maxWidth = AREA_SHEET_WIDTH) {
        val current = region
        when {
            current == null && unknown -> AreaChoice(onClose) { region = it }
            current?.isTooLarge == true -> AreaFrame(
                onClose,
                bottom = {
                    TsPrimaryButton(
                        stringResource(R.string.areasheet_closer), onClick = { scope.launch { region = finder.closer(current) } }, modifier = Modifier.fillMaxWidth(),
                    )
                },
            ) { AreaSentence(stringResource(R.string.areasheet_too_large)) }
            else -> AreaSheetContent(
                current?.let { reader?.viewOf(it) }, actions, loading.actions, onClose, online, refused = loading.answer == LoadAnswer.NoInternet,
            )
        }
        LoadQuestion(loading, actions.onShowMaps)
    }
}

/** Ohne Karte und ohne Standort: Der Nutzer sagt, wo er wandern will. */
@Composable
private fun AreaChoice(onClose: () -> Unit, onPick: (AreaRegion) -> Unit) = AreaFrame(onClose) {
    AreaSentence(stringResource(R.string.areasheet_where))
    Column(Modifier.padding(horizontal = TsDimens.screenPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MapPart.entries.forEach { part ->
            TsSecondaryButton(stringResource(part.label), onClick = { onPick(AreaRegion.around(part.bounds.centerLat, part.bounds.centerLon)) }, modifier = Modifier.fillMaxWidth())
        }
    }
}

private val MapPart.label
    get() = when (this) {
        MapPart.NORTH -> R.string.areasheet_germany_north
        MapPart.MID -> R.string.areasheet_germany_mid
        MapPart.SOUTH -> R.string.areasheet_germany_south
    }

/** Vier Zahlen; „noch keine Gegend“ wird nicht gemerkt und nach dem Drehen neu gesucht. */
private val RegionSaver = Saver<AreaRegion?, DoubleArray>(
    save = { region -> region?.box?.run { doubleArrayOf(south, west, north, east) } },
    restore = { (south, west, north, east) -> AreaRegion.visible(GeoBox(south, west, north, east)) },
)
