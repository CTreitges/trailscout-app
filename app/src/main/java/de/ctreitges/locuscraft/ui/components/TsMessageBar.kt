package de.ctreitges.locuscraft.ui.components

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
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
 * Text, die Knöpfe bleiben stehen.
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
            if (textScroll == null) MessageText(message) else Box(Modifier.weight(1f, fill = false).then(textScroll)) { MessageText(message) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.align(Alignment.End)) {
                MessageButton(stringResource(R.string.base_message_close), onDismiss)
                if (message.actionLabel != null) MessageButton(message.actionLabel, onAction)
            }
        }
    }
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
