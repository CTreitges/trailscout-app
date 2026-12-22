package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.ui.components.TsMessage
import de.ctreitges.locuscraft.ui.components.TsMessageBar
import de.ctreitges.locuscraft.ui.theme.TsDimens

/**
 * Suche und „In der Nähe“ mit der Meldung [saved] darunter: Nach „Als Punkt speichern“ steht man wieder in der
 * Trefferliste, und die Meldung auf der Karte wäre verdeckt. [covered]: Ein anderer Bildschirm liegt darüber; [onDismiss] =
 * „Schließen“ ([closeLibraryMessage]), damit sie auch auf der Karte weg ist; [onAction] = Knopf der Meldung („Einblenden“).
 */
@Composable
internal fun FindFrame(
    saved: RecentMessage?,
    modifier: Modifier = Modifier,
    covered: Boolean = false,
    onDismiss: () -> Unit,
    onAction: () -> Unit = {},
    content: @Composable () -> Unit,
) = ScreenOverlay {
    val resources = LocalResources.current
    val message = remember(saved) { saved?.let { TsMessage(MessageKinds.of(resources, it.text), it.text, it.undo?.let { done -> resources.getString(done.action.label) }) } }
    val place = rememberMessagePlace()
    MessageTouch(saved, place, uncovered = !covered) {} // Gelöschtes mit seiner Frist steht hier nie
    Column(modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) { content() }
        TsMessageBar(
            message,
            onDismiss = onDismiss,
            modifier = Modifier.padding(horizontal = TsDimens.screenPadding, vertical = 4.dp).messagePlace(place),
            onAction = onAction,
        )
    }
}
