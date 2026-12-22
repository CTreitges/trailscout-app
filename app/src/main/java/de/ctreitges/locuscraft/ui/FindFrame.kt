package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.ui.components.TsMessage
import de.ctreitges.locuscraft.ui.components.TsMessageBar
import de.ctreitges.locuscraft.ui.theme.TsDimens

/**
 * Suche und „In der Nähe“ mit der Meldung [saved] darunter: Nach „Als Punkt speichern“ steht man wieder in der
 * Trefferliste, und die Meldung auf der Karte wäre verdeckt.
 */
@Composable
internal fun FindFrame(saved: RecentMessage?, modifier: Modifier = Modifier, content: @Composable () -> Unit) = ScreenOverlay {
    val resources = LocalResources.current
    var closed by remember(saved) { mutableStateOf(false) }
    val message = remember(saved) { saved?.let { TsMessage(MessageKinds.of(resources, it.text), it.text) } }
    Column(modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) { content() }
        TsMessageBar(
            message.takeUnless { closed },
            onDismiss = { closed = true },
            modifier = Modifier.padding(horizontal = TsDimens.screenPadding, vertical = 4.dp),
        )
    }
}
