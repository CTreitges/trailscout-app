package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.recording.LiveFormat
import de.ctreitges.locuscraft.ui.components.TsConfirmDialog
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.components.oneLineOf
import de.ctreitges.locuscraft.ui.theme.TsDimens

data class FinishedRecordingActions(
    val onRename: () -> Unit,
    val onContinue: () -> Unit,
    val onDiscard: () -> Unit,
    val onRetry: () -> Unit,
    val onClose: () -> Unit,
    val onAllowLocation: () -> Unit,
    val onStorage: () -> Unit,
)

/**
 * Feld unter der Karte nach „Stopp“: Die Aufzeichnung ist schon gespeichert, hier lässt sie sich benennen, fortsetzen
 * oder verwerfen. Ging das Speichern schief, sagt das Feld das und bietet „Noch einmal versuchen“ an. Bei wenig Platz rollt erst
 * der Text, dann auch Knöpfe; jeder bleibt erreichbar ([TextAboveButtons]).
 */
@Composable
fun FinishedRecordingPanel(finished: FinishedRecording, actions: FinishedRecordingActions) {
    var confirmDiscard by rememberSaveable(finished.track.id) { mutableStateOf(false) }
    val unsaved = !finished.saved
    val problemText = when (finished.problem) {
        FinishProblem.NOT_SAVED -> R.string.rec_save_failed
        FinishProblem.NO_PERMISSION -> R.string.form_recording_no_permission
        FinishProblem.ACTION_FAILED -> R.string.form_recording_action_failed
        null -> null
    }
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        TextAboveButtons(
            text = {
                Column(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                    Text(
                        stringResource(if (unsaved) R.string.rec_save_failed_title else R.string.form_recording_saved),
                        style = MaterialTheme.typography.titleLarge,
                        color = if (unsaved) colors.error else Color.Unspecified,
                    )
                    Text(finished.track.name, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "${LiveFormat.distance(finished.distanceM)} · ${LiveFormat.duration(finished.durationMillis)}",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    problemText?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyLarge, color = colors.error) }
                    finished.hiddenFolder?.let {
                        Text(stringResource(R.string.form_recording_hidden, it), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            },
            buttons = {
                // Abhilfe zuerst: Der Knopf passt zur Meldung darüber.
                when (finished.problem) {
                    FinishProblem.NO_PERMISSION -> TsSecondaryButton(stringResource(R.string.rec_action_allow), actions.onAllowLocation)
                    FinishProblem.NOT_SAVED, FinishProblem.ACTION_FAILED ->
                        TsSecondaryButton(stringResource(R.string.rec_action_storage), actions.onStorage)
                    null -> Unit
                }
                if (unsaved) {
                    TsSecondaryButton(stringResource(R.string.form_recording_retry), actions.onRetry)
                } else {
                    TsSecondaryButton(stringResource(R.string.form_recording_rename), actions.onRename)
                }
                TsSecondaryButton(stringResource(R.string.save_continue), actions.onContinue)
            },
            lastButtons = {
                TextButton(
                    onClick = { confirmDiscard = true },
                    modifier = Modifier.heightIn(min = TsDimens.buttonHeight),
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                ) { Text(stringResource(R.string.save_discard)) }
                // Nicht gespeichert: Das Feld bleibt, bis das geklärt ist.
                if (!unsaved) {
                    TextButton(onClick = actions.onClose, modifier = Modifier.heightIn(min = TsDimens.buttonHeight)) {
                        Text(stringResource(R.string.base_message_close))
                    }
                }
            },
        )
    }
    if (confirmDiscard) {
        TsConfirmDialog(
            title = stringResource(R.string.form_recording_discard_title),
            text = stringResource(R.string.save_discard_question),
            confirmLabel = stringResource(R.string.save_discard),
            onConfirm = { confirmDiscard = false; actions.onDiscard() },
            onDismiss = { confirmDiscard = false },
            destructive = true,
        )
    }
}

/**
 * Höhen, die das Feld nach „Stopp“ dem Kartenbildschirm nennt (in Pixeln, mit Rand). Sie gelten, sobald es nach seiner kleinsten
 * Höhe (`minIntrinsicHeight`: eine Zeile Text und alle Knöpfe) gefragt wurde.
 */
internal class FinishedHeights {
    /** „Verwerfen“ und „Schließen“ stehen, jeder andere Knopf passt ganz in den rollenden Teil. Darunter rollt alles. */
    var least = 0

    /** Der höchste Knopf: Niedriger darf das Feld nie sein. */
    var button = 0
}

/** Der Kartenbildschirm stellt seine eigene Ablage bereit; sonst liest sie niemand. */
internal val LocalFinishedHeights = compositionLocalOf { FinishedHeights() }

/** Was im Feld gerade rollt. */
private enum class Rolling { TEXT, UPPER, ALL }

/**
 * Text über den Knöpfen. Bei wenig Platz rollt nur der Text, mindestens eine Zeile bleibt zu sehen. Reicht es auch dafür nicht,
 * rollen [buttons] mit dem Text und nur [lastButtons] bleiben stehen. Passt dann der höchste der [buttons] nicht mehr ganz in den
 * rollenden Teil, rollt alles. Die kleinste sinnvolle Höhe (`minIntrinsicHeight`) sind eine Zeile Text und alle Knöpfe.
 */
// Compose foundation: `verticalScroll` hebt nur die größte Höhe auf. Die kleinste kommt beim Inhalt an, so kennt er den sichtbaren Platz.
@Composable
private fun TextAboveButtons(text: @Composable () -> Unit, buttons: @Composable () -> Unit, lastButtons: @Composable () -> Unit) {
    val textScroll = rememberScrollState()
    val upperScroll = rememberScrollState()
    val allScroll = rememberScrollState()
    // Nur der Bereich, der gerade rollt, meldet sich dem Vorleser als rollbar: Der holt einen Knopf nur über den nächsten Bereich heran.
    var rolling by remember { mutableStateOf(Rolling.TEXT) }
    val heights = LocalFinishedHeights.current
    val lastRow = remember { LastRow() }
    val oneLine = oneLineOf(MaterialTheme.typography.titleLarge)
    val scrolling = @Composable {
        Layout(
            contents = listOf(
                {
                    Box(Modifier.scrollbar(textScroll).then(oneLine).verticalScroll(textScroll).padding(horizontal = TsDimens.screenPadding)) { text() }
                },
                buttons,
            ),
            modifier = Modifier.scrollbar(upperScroll).verticalScroll(upperScroll, enabled = rolling == Rolling.UPPER),
        ) { (texts, buttonParts), constraints ->
            val textPart = texts.single()
            val width = constraints.maxWidth
            val side = TsDimens.screenPadding.roundToPx()
            val gap = BUTTON_GAP.roundToPx()
            val rows = buttonRows(buttonParts, width - 2 * side, gap)
            lastRow.end = rows.end
            lastRow.height = rows.lastHeight
            lastRow.tallest = rows.tallest
            val room = constraints.minHeight - gap - rows.height
            val textHeight = if (room >= textPart.minIntrinsicHeight(width)) room else textPart.maxIntrinsicHeight(width)
            val textPlaced = textPart.measure(Constraints(minWidth = width, maxWidth = width, maxHeight = textHeight))
            val placed = buttonParts.mapIndexed { i, button -> button.measure(Constraints(maxWidth = rows.places[i].width)) }
            layout(width, textPlaced.height + gap + rows.height) {
                textPlaced.place(0, 0)
                placed.forEachIndexed { i, button -> button.placeRelative(side + rows.places[i].x, textPlaced.height + gap + rows.places[i].y) }
            }
        }
    }
    val wholeOrRoom = Modifier.layout { panel, constraints ->
        val height = minOf(panel.maxIntrinsicHeight(constraints.maxWidth), constraints.maxHeight)
        val placed = panel.measure(Constraints.fixed(constraints.maxWidth, height))
        layout(placed.width, placed.height) { placed.place(0, 0) }
    }
    Layout(
        contents = listOf(scrolling, lastButtons),
        modifier = wholeOrRoom.scrollbar(allScroll).verticalScroll(allScroll, enabled = rolling == Rolling.ALL).padding(vertical = PANEL_EDGE),
    ) { (upperParts, lastParts), constraints ->
        val upper = upperParts.single()
        val width = constraints.maxWidth
        val side = TsDimens.screenPadding.roundToPx()
        val gap = BUTTON_GAP.roundToPx()
        val room = constraints.minHeight // wer nur nach der Höhe fragt, gibt keine vor: 0
        val upperLeast = upper.minIntrinsicHeight(width) // rechnet auch [lastRow] aus
        // Bleiben alle Knöpfe stehen, geht es in der letzten Reihe weiter; sonst steht unter dem Rollenden eine eigene Reihe.
        val joined = buttonRows(lastParts, width - 2 * side, gap, lastRow.end, lastRow.height)
        val apart = buttonRows(lastParts, width - 2 * side, gap)
        val allStay = upperLeast - lastRow.height + joined.height
        val lastStay = lastRow.tallest + gap + apart.height
        heights.least = minOf(allStay, lastStay) + 2 * PANEL_EDGE.roundToPx()
        heights.button = maxOf(lastRow.tallest, apart.tallest)
        val rolls = if (allStay <= room) Rolling.TEXT else if (lastStay <= room) Rolling.UPPER else Rolling.ALL
        if (room > 0) rolling = rolls
        val rows = if (rolls == Rolling.UPPER) apart else joined
        val below = if (rolls == Rolling.UPPER) gap + apart.height else joined.height - lastRow.height
        val upperWants = upper.maxIntrinsicHeight(width)
        val upperPlaced = upper.measure(Constraints.fixed(width, if (rolls == Rolling.ALL) upperWants else minOf(upperWants, room - below)))
        val placed = lastParts.mapIndexed { i, button -> button.measure(Constraints(maxWidth = rows.places[i].width)) }
        val height = upperPlaced.height + below
        layout(width, height) {
            upperPlaced.place(0, 0)
            placed.forEachIndexed { i, button -> button.placeRelative(side + rows.places[i].x, height - rows.height + rows.places[i].y) }
        }
    }
}

/** Wo die letzte Reihe der rollenden Knöpfe endet, wie hoch sie ist und wie hoch der höchste Knopf; beim Messen nach außen gereicht (in Pixeln). */
private class LastRow(var end: Int = 0, var height: Int = 0, var tallest: Int = 0)

private class ButtonPlace(val x: Int, val y: Int, val width: Int)

private class ButtonRows(val places: List<ButtonPlace>, val end: Int, val lastHeight: Int, val height: Int, val tallest: Int)

/**
 * Reiht Knöpfe auf wie Wörter; [end] und [lastHeight] setzen eine angefangene Reihe fort. Kein FlowRow: Dessen kleinste Höhe rechnet
 * mit dem längsten Wort statt mit der Beschriftung in einer Zeile (wie in `TsMessageBar`).
 */
private fun buttonRows(buttons: List<IntrinsicMeasurable>, width: Int, gap: Int, end: Int = 0, lastHeight: Int = 0): ButtonRows {
    var x = end
    var y = 0
    var rowHeight = lastHeight
    var tallest = 0
    val places = buttons.map { button ->
        val wants = minOf(button.maxIntrinsicWidth(Constraints.Infinity), width)
        if (x > 0 && x + gap + wants > width) {
            x = 0
            y += rowHeight + gap
            rowHeight = 0
        }
        if (x > 0) x += gap
        val height = button.minIntrinsicHeight(wants)
        rowHeight = maxOf(rowHeight, height)
        tallest = maxOf(tallest, height)
        ButtonPlace(x, y, wants).also { x += wants }
    }
    return ButtonRows(places, x, rowHeight, y + rowHeight, tallest)
}

private val BUTTON_GAP = 8.dp
private val PANEL_EDGE = 12.dp
