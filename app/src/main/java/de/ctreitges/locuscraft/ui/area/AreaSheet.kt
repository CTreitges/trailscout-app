package de.ctreitges.locuscraft.ui.area

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.area.LoadPlan
import de.ctreitges.locuscraft.routing.files.DownloadProgress
import de.ctreitges.locuscraft.ui.KeepScreenOn
import de.ctreitges.locuscraft.ui.LARGE_FONT_SCALE
import de.ctreitges.locuscraft.ui.SheetHeader
import de.ctreitges.locuscraft.ui.components.TsPrimaryButton
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.scrollbar
import de.ctreitges.locuscraft.ui.theme.TsDimens
import de.ctreitges.locuscraft.ui.theme.ts
import de.ctreitges.locuscraft.ui.wholeWords

/** Wohin die Knöpfe aus dem Blatt hinausführen. */
class AreaActions(
    /** „Karte holen“ */
    val onGetMap: () -> Unit,
    /** „Diese Karte zeigen“ mit [AreaRow.choice] */
    val onShowMap: (choice: String) -> Unit,
    /** „Karte im Browser holen“ */
    val onBrowser: () -> Unit,
    /** „Karten ansehen“, wenn der Platz nicht reicht */
    val onShowMaps: () -> Unit,
)

/** Die Knöpfe, die laden oder das Laden beenden; in der App führen sie alle zu [AreaLoading]. */
class AreaLoadActions(
    /** „Laden“, „Neu laden“, „Noch einmal“ und „Trotzdem laden“ einer Zeile; welcher es war, sagt [AreaRow.button]. */
    val onLoad: (AreaRow) -> Unit,
    /** „Alles laden“ mit genau dem, was der Knopf nennt. */
    val onLoadAll: (LoadPlan) -> Unit,
    val onCancel: () -> Unit,
)

/**
 * Die drei Zeilen und was darunter steht; [view] = null, solange die Dateien noch gelesen werden. Ohne Netz ([online]) sind alle
 * Knöpfe aus, die laden. [refused] = ein Tipp ging trotz Netz nicht: Dann bleiben sie an, sonst ginge es hier nie weiter.
 */
@Composable
internal fun AreaSheetContent(
    view: AreaView?, actions: AreaActions, loadActions: AreaLoadActions, onClose: () -> Unit, online: Boolean = true, refused: Boolean = false,
) {
    if (view?.isLoading == true) KeepScreenOn()
    val resources = LocalResources.current
    val texts = remember(resources) { AreaTexts(resources) }
    AreaFrame(
        onClose,
        bottom = when (val footer = view?.footer) {
            is AreaFooter.LoadAll -> {
                { TsPrimaryButton(texts.loadAll(footer), onClick = { loadActions.onLoadAll(footer.plan) }, modifier = Modifier.fillMaxWidth(), enabled = online) }
            }
            is AreaFooter.Cancel -> {
                { TsSecondaryButton(stringResource(R.string.base_cancel), onClick = loadActions.onCancel, modifier = Modifier.fillMaxWidth()) }
            }
            is AreaFooter.Done, AreaFooter.None, null -> null
        },
    ) {
        if (view == null) {
            AreaSentence(stringResource(R.string.areasheet_reading))
        } else {
            if (view.offersLoading && (!online || refused)) AreaSentence(stringResource(R.string.areasheet_no_internet))
            view.rows.forEach { row -> AreaRowItem(row, texts.row(row), enabled = online || row.button?.loads != true) { actions.run(row, loadActions) } }
            when (val footer = view.footer) {
                is AreaFooter.Done -> AreaSentence(texts.closing(footer.closing, view.rows.first().button))
                is AreaFooter.Cancel -> if (footer.elsewhere) AreaSentence(stringResource(R.string.areasheet_elsewhere))
                is AreaFooter.LoadAll, AreaFooter.None -> Unit
            }
            if (view.isLoading) AreaSentence(stringResource(R.string.areasheet_keep_open))
        }
    }
}

private fun AreaActions.run(row: AreaRow, loadActions: AreaLoadActions) = when (row.button) {
    RowButton.GET_MAP -> onGetMap()
    RowButton.SHOW_MAP -> row.choice?.let(onShowMap) ?: Unit
    RowButton.BROWSER -> onBrowser()
    RowButton.LOAD, RowButton.RELOAD, RowButton.AGAIN, RowButton.ANYWAY -> loadActions.onLoad(row)
    null -> Unit
}

/** Kopf, rollender Inhalt und ein Knopf, der stehen bleibt: darunter, im Querformat rechts daneben. */
@Composable
internal fun AreaFrame(onClose: () -> Unit, bottom: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    val large = LocalDensity.current.fontScale >= LARGE_FONT_SCALE
    BoxWithConstraints {
        val sideBySide = maxWidth > maxHeight && maxWidth >= SIDE_BY_SIDE_FROM
        Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
            SheetHeader(stringResource(R.string.areasheet_title), onClose)
            // Zwei Gruppen: TalkBack liest erst alle Zeilen, dann den Knopf daneben.
            Row(Modifier.weight(1f, fill = false)) {
                Column(Modifier.weight(1f).semantics { isTraversalGroup = true }.scrollbar(scroll).verticalScroll(scroll)) { content() }
                if (bottom != null && sideBySide) {
                    Column(
                        Modifier.width(if (large) 240.dp else 200.dp).semantics { isTraversalGroup = true }
                            .verticalScroll(rememberScrollState()).padding(top = 10.dp, end = TsDimens.screenPadding),
                    ) { bottom() }
                }
            }
            if (bottom != null && !sideBySide) Column(Modifier.padding(start = TsDimens.screenPadding, end = TsDimens.screenPadding, top = 12.dp)) { bottom() }
        }
    }
}

@Composable
internal fun AreaSentence(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyLarge.wholeWords(),
    modifier = Modifier.fillMaxWidth().padding(horizontal = TsDimens.screenPadding, vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
)

/** TalkBack hört je Zeile einen Satz, danach den Knopf. Bei großer Schrift steht der Knopf unter dem Text, so breit wie die Zeile. */
@Composable
private fun AreaRowItem(row: AreaRow, texts: RowTexts, enabled: Boolean, onClick: () -> Unit) {
    val large = LocalDensity.current.fontScale >= LARGE_FONT_SCALE
    val button: (@Composable (Modifier) -> Unit)? = texts.button?.let { label ->
        { modifier -> TsSecondaryButton(label, onClick, modifier.semantics { contentDescription = texts.spokenButton ?: label }, enabled = enabled) }
    }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    // Zahl und Balken laufen beim Laden ständig weiter: Vorgelesen wird nur der Satz der Zeile, sonst redet TalkBack ohne Pause.
    val unheard = if (row.stand is RowStand.Loading) Modifier.clearAndSetSemantics {} else Modifier
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
            .semantics(mergeDescendants = true) { // der Knopf bleibt trotzdem ein eigenes Element
                contentDescription = texts.spoken
                liveRegion = LiveRegionMode.Polite
            }
            .heightIn(min = ROW_HEIGHT).padding(horizontal = TsDimens.screenPadding, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(texts.name, style = MaterialTheme.typography.titleMedium.wholeWords())
                Text(texts.use, style = MaterialTheme.typography.bodyMedium.wholeWords(), color = quiet)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(painterResource(texts.icon), contentDescription = null, tint = texts.tone.color(), modifier = Modifier.size(24.dp))
                    Text(texts.status, style = MaterialTheme.typography.bodyLarge.wholeWords(), modifier = unheard)
                }
            }
            if (!large) button?.invoke(Modifier)
        }
        (row.stand as? RowStand.Loading)?.let { LoadingBar(it.progress, unheard) }
        texts.details.forEach { Text(it, style = MaterialTheme.typography.bodyMedium.wholeWords()) }
        if (large) button?.invoke(Modifier.fillMaxWidth())
    }
}

@Composable
private fun LoadingBar(progress: DownloadProgress?, modifier: Modifier) {
    val expected = progress?.expectedBytes?.takeIf { it > 0 }
    val wide = modifier.fillMaxWidth()
    if (expected == null) LinearProgressIndicator(modifier = wide)
    else LinearProgressIndicator(progress = { (progress.receivedBytes.toFloat() / expected).coerceIn(0f, 1f) }, modifier = wide)
}

@Composable
private fun StandTone.color(): Color = when (this) {
    StandTone.GOOD -> MaterialTheme.ts.success
    StandTone.NEUTRAL -> MaterialTheme.colorScheme.onSurface
    StandTone.WARNING -> MaterialTheme.ts.warning
    StandTone.ERROR -> MaterialTheme.colorScheme.error
    StandTone.QUIET -> MaterialTheme.colorScheme.onSurfaceVariant
}

private val ROW_HEIGHT = 76.dp

/** Breiter wird das Blatt nicht, auch nicht im Querformat. */
internal val AREA_SHEET_WIDTH = 560.dp

/** Schmaler (geteilter Bildschirm) bliebe neben dem Knopf zu wenig für die Zeilen. */
private val SIDE_BY_SIDE_FROM = 520.dp
