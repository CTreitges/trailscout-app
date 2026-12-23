package de.ctreitges.locuscraft.ui.area

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.area.LoadPlan
import de.ctreitges.locuscraft.routing.files.DownloadProgress
import de.ctreitges.locuscraft.ui.LARGE_FONT_SCALE
import de.ctreitges.locuscraft.ui.SheetHeader
import de.ctreitges.locuscraft.ui.components.TsPrimaryButton
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.hyphenated
import de.ctreitges.locuscraft.ui.scrollbar
import de.ctreitges.locuscraft.ui.theme.TsDimens
import de.ctreitges.locuscraft.ui.theme.ts

/** Was die Knöpfe des Blatts auslösen. */
class AreaActions(
    /** „Karte holen“ */
    val onGetMap: () -> Unit,
    /** „Diese Karte zeigen“ mit [AreaRow.choice] */
    val onShowMap: (choice: String) -> Unit,
    /** „Karte im Browser holen“ */
    val onBrowser: () -> Unit,
    /** „Laden“, „Neu laden“, „Noch einmal“ und „Trotzdem laden“ einer Zeile; welcher es war, sagt [AreaRow.button]. */
    val onLoad: (AreaRow) -> Unit,
    /** „Alles laden“ mit genau dem, was der Knopf nennt. */
    val onLoadAll: (LoadPlan) -> Unit,
    val onCancel: () -> Unit,
)

/** Die drei Zeilen und was darunter steht; [view] = null, solange die Dateien noch gelesen werden. */
@Composable
internal fun AreaSheetContent(view: AreaView?, actions: AreaActions, onClose: () -> Unit) {
    val resources = LocalResources.current
    val texts = remember(resources) { AreaTexts(resources) }
    AreaFrame(
        onClose,
        bottom = when (val footer = view?.footer) {
            is AreaFooter.LoadAll -> {
                { TsPrimaryButton(texts.loadAll(footer), onClick = { actions.onLoadAll(footer.plan) }, modifier = Modifier.fillMaxWidth()) }
            }
            is AreaFooter.Cancel -> {
                { TsSecondaryButton(stringResource(R.string.base_cancel), onClick = actions.onCancel, modifier = Modifier.fillMaxWidth()) }
            }
            is AreaFooter.Done, AreaFooter.None, null -> null
        },
    ) {
        if (view == null) {
            AreaSentence(stringResource(R.string.areasheet_reading))
        } else {
            view.rows.forEach { row -> AreaRowItem(row, texts.row(row)) { actions.run(row) } }
            when (val footer = view.footer) {
                is AreaFooter.Done -> AreaSentence(texts.closing(footer.closing, view.rows.first().button))
                is AreaFooter.Cancel -> if (footer.elsewhere) AreaSentence(stringResource(R.string.areasheet_elsewhere))
                is AreaFooter.LoadAll, AreaFooter.None -> Unit
            }
        }
    }
}

private fun AreaActions.run(row: AreaRow) = when (row.button) {
    RowButton.GET_MAP -> onGetMap()
    RowButton.SHOW_MAP -> row.choice?.let(onShowMap) ?: Unit
    RowButton.BROWSER -> onBrowser()
    RowButton.LOAD, RowButton.RELOAD, RowButton.AGAIN, RowButton.ANYWAY -> onLoad(row)
    null -> Unit
}

/** Kopf, rollender Inhalt und ein Knopf, der darunter stehen bleibt. */
@Composable
internal fun AreaFrame(onClose: () -> Unit, bottom: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        SheetHeader(stringResource(R.string.areasheet_title), onClose)
        Column(Modifier.weight(1f, fill = false).scrollbar(scroll).verticalScroll(scroll)) { content() }
        if (bottom != null) Column(Modifier.padding(start = TsDimens.screenPadding, end = TsDimens.screenPadding, top = 12.dp)) { bottom() }
    }
}

@Composable
internal fun AreaSentence(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyLarge.hyphenated(),
    modifier = Modifier.fillMaxWidth().padding(horizontal = TsDimens.screenPadding, vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
)

/** TalkBack hört je Zeile einen Satz, danach den Knopf. Bei großer Schrift steht der Knopf unter dem Text, so breit wie die Zeile. */
@Composable
private fun AreaRowItem(row: AreaRow, texts: RowTexts, onClick: () -> Unit) {
    val large = LocalDensity.current.fontScale >= LARGE_FONT_SCALE
    val button: (@Composable (Modifier) -> Unit)? = texts.button?.let { label ->
        { modifier -> TsSecondaryButton(label, onClick, modifier.semantics { contentDescription = texts.spokenButton ?: label }) }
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
                Text(texts.name, style = MaterialTheme.typography.titleMedium.hyphenated())
                Text(texts.use, style = MaterialTheme.typography.bodyMedium.hyphenated(), color = quiet)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(painterResource(texts.icon), contentDescription = null, tint = texts.tone.color(), modifier = Modifier.size(24.dp))
                    Text(texts.status, style = MaterialTheme.typography.bodyLarge.hyphenated(), modifier = unheard)
                }
            }
            if (!large) button?.invoke(Modifier)
        }
        (row.stand as? RowStand.Loading)?.let { LoadingBar(it.progress, unheard) }
        texts.details.forEach { Text(it, style = MaterialTheme.typography.bodyMedium.hyphenated()) }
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
