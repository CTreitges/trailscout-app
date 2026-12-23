package de.ctreitges.locuscraft.ui.components

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.ui.theme.TsDimens
import de.ctreitges.locuscraft.ui.theme.ts
import kotlinx.coroutines.delay

/** Art einer Meldung: bestimmt Farbe, Symbol, das vorgelesene Wort davor und ob sie von selbst verschwindet. */
enum class TsMessageKind(@param:DrawableRes val icon: Int, @param:StringRes val label: Int) {
    SUCCESS(R.drawable.ic_check_circle, R.string.base_message_success),
    INFO(R.drawable.ic_info, R.string.base_message_info),
    ERROR(R.drawable.ic_error, R.string.base_message_error),
}

/**
 * Eine Meldung an den Nutzer; [actionLabel] benennt den Knopf („Noch einmal versuchen“, „Rückgängig“). Bewusst keine
 * `data class`: Jede Meldung ist ein eigenes Ereignis, auch mit gleichem Text (zweiter Schnellpunkt, zweiter
 * Fehlversuch). Deshalb beim Ereignis anlegen und merken, nicht bei jedem Zeichnen neu.
 */
class TsMessage(val kind: TsMessageKind, val text: String, val actionLabel: String? = null)

/** So lange steht eine Erfolgsmeldung ohne Knopf mindestens; mit Vorleser entsprechend länger. */
const val SUCCESS_MESSAGE_MS = 10_000L

/**
 * Meldung direkt an ihrem Auslöser. Nur ein Erfolg ohne Knopf verschwindet von selbst; Hinweis, Fehler und alles mit
 * Knopf bleiben bis „Schließen“, bis zur Aktion oder bis der Bildschirm die Meldung ersetzt. Wird vorgelesen (Fehler
 * sofort, sonst nach dem laufenden Satz). [onDismiss] setzt die Meldung im Bildschirm auf null; [onAction] räumt sie
 * nicht selbst weg. Eine neue Meldung mit gleichem Text beginnt von vorn: volle Frist, wieder vorgelesen. [onTimeout]
 * unterscheidet das Verschwinden von selbst vom Tipp auf „Schließen“. Mit [textScroll] rollt bei wenig Platz nur der
 * Text, die Knöpfe bleiben stehen; die kleinste sinnvolle Höhe (`minIntrinsicHeight`) sind dann eine Zeile Text und alle Knöpfe.
 */
@Composable
fun TsMessageBar(
    message: TsMessage?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onAction: () -> Unit = {},
    onTimeout: () -> Unit = onDismiss,
    textScroll: Modifier? = null,
) {
    if (message == null) return
    key(message) { MessageContent(message, onDismiss, modifier, onAction, onTimeout, textScroll) }
}

@Composable
private fun MessageContent(
    message: TsMessage,
    onDismiss: () -> Unit,
    modifier: Modifier,
    onAction: () -> Unit,
    onTimeout: () -> Unit,
    textScroll: Modifier?,
) {
    val timeout by rememberUpdatedState(onTimeout)
    val accessibility = LocalAccessibilityManager.current
    LaunchedEffect(message) {
        if (message.kind == TsMessageKind.SUCCESS && message.actionLabel == null) {
            delay(accessibility?.calculateRecommendedTimeoutMillis(SUCCESS_MESSAGE_MS, containsIcons = true, containsText = true, containsControls = true)
                ?: SUCCESS_MESSAGE_MS)
            timeout()
        }
    }
    val colors = MaterialTheme.colorScheme
    val (container, content) = when (message.kind) {
        TsMessageKind.SUCCESS -> MaterialTheme.ts.successContainer to MaterialTheme.ts.onSuccessContainer
        TsMessageKind.INFO -> colors.surfaceContainerHigh to colors.onSurface
        TsMessageKind.ERROR -> colors.errorContainer to colors.onErrorContainer
    }
    Surface(color = container, contentColor = content, shape = MaterialTheme.shapes.medium, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 4.dp)) {
            if (textScroll == null) {
                MessageText(message)
            } else {
                Box(Modifier.weight(1f, fill = false).then(oneLineOf(MaterialTheme.typography.bodyLarge)).then(textScroll)) { MessageText(message) }
            }
            MessageButtons(Modifier.align(Alignment.End)) {
                MessageButton(stringResource(R.string.base_message_close), onDismiss)
                if (message.actionLabel != null) MessageButton(message.actionLabel, onAction)
            }
        }
    }
}

/**
 * Knöpfe nebeneinander, wenn alle Beschriftungen in eine Zeile passen, sonst untereinander. Kein FlowRow: Dessen kleinste Höhe
 * rechnet mit dem längsten Wort statt mit der Zeile und wäre zu klein, dann fehlte dem unteren Knopf der Platz.
 */
@Composable
private fun MessageButtons(modifier: Modifier, buttons: @Composable () -> Unit) {
    Layout(buttons, modifier) { measurables, constraints ->
        val space = 8.dp.roundToPx()
        val wants = measurables.map { minOf(it.maxIntrinsicWidth(Constraints.Infinity), constraints.maxWidth) }
        val inRow = wants.sum() + space * (wants.size - 1)
        val sideBySide = inRow <= constraints.maxWidth
        val parts = measurables.mapIndexed { i, button -> button.measure(Constraints(maxWidth = wants[i])) }
        val height = if (sideBySide) parts.maxOf { it.height } else parts.sumOf { it.height }
        layout(if (sideBySide) inRow else wants.max(), height) {
            var x = 0
            var y = 0
            parts.forEachIndexed { i, part ->
                part.placeRelative(x, y)
                if (sideBySide) x += wants[i] + space else y += part.height
            }
        }
    }
}

/**
 * Meldet als kleinste Höhe eine Zeile in diesem Stil statt des ganzen Texts: Der Rest rollt. Die Zeile wird gesetzt statt aus
 * `lineHeight` gerechnet: Bei großer Schrift behält Compose das Verhältnis zur Schriftgröße, die Zeile ist höher als `lineHeight.toPx()`.
 */
@Composable
internal fun oneLineOf(style: TextStyle): Modifier = leastHeight(rememberTextMeasurer(cacheSize = 1).measure("A", style).size.height)

/** Meldet als kleinste Höhe höchstens [height] Pixel: Der Rest rollt. */
internal fun leastHeight(height: Int): Modifier = LeastHeightElement(height)

// Context7: Compose UI — LayoutModifierNode darf die Intrinsics unabhängig vom Messen angeben.
private data class LeastHeightElement(val height: Int) : ModifierNodeElement<LeastHeightNode>() {
    override fun create() = LeastHeightNode(height)
    override fun update(node: LeastHeightNode) {
        node.height = height
    }
}

private class LeastHeightNode(var height: Int) : Modifier.Node(), LayoutModifierNode {
    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int): Int =
        minOf(measurable.minIntrinsicHeight(width), height)
}

@Composable
private fun MessageText(message: TsMessage) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.semantics(mergeDescendants = true) {
            liveRegion = if (message.kind == TsMessageKind.ERROR) LiveRegionMode.Assertive else LiveRegionMode.Polite
        },
    ) {
        Icon(painterResource(message.kind.icon), contentDescription = stringResource(message.kind.label), modifier = Modifier.size(24.dp))
        Text(message.text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun MessageButton(text: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.heightIn(min = TsDimens.minTouch),
        colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current),
    ) { Text(text) }
}
