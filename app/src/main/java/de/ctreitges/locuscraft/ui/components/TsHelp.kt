package de.ctreitges.locuscraft.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.help.HelpController
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.ui.theme.TsDimens

/** Die Hilfe der App für jedes „?“; ohne Hilfe (einzelner Bildschirm im Test) erscheint kein „?“. */
val LocalHelp = staticCompositionLocalOf<HelpController?> { null }

/** Was jedes „?“ tut. Das Textfeld darunter verliert den Fokus, sonst bliebe die Tastatur über der Hilfe stehen. */
@Composable
private fun openHelp(place: HelpPlace): (() -> Unit)? {
    val help = LocalHelp.current ?: return null
    val focus = LocalFocusManager.current
    return {
        focus.clearFocus()
        help.open(place)
    }
}

/** „?“ im Kopf eines Bildschirms: öffnet die Hilfeseite zu [place], Zurück führt wieder hierher. */
@Composable
fun TsHelpIcon(place: HelpPlace, modifier: Modifier = Modifier) {
    val open = openHelp(place) ?: return
    IconButton(onClick = open, modifier = modifier.size(TsDimens.buttonHeight)) {
        Icon(
            painterResource(R.drawable.ic_ts_help),
            contentDescription = stringResource(R.string.view_help),
            tint = Color.Unspecified,
            modifier = Modifier.size(28.dp),
        )
    }
}

/** Dasselbe mit Text, für Leisten, Blätter und Dialoge. [onLeave] schließt vorher, was die Hilfe sonst verdecken würde. */
@Composable
fun TsHelpButton(
    place: HelpPlace,
    modifier: Modifier = Modifier,
    text: String = stringResource(R.string.view_help),
    onLeave: () -> Unit = {},
) {
    val open = openHelp(place) ?: return
    TsSecondaryButton(text, onClick = { onLeave(); open() }, modifier = modifier)
}

/**
 * Zurück-Taste eines Bildschirms, über dem die Hilfe liegen kann. Nach dem Drehen erscheinen manche Bildschirme erst,
 * wenn die Hilfe schon wieder offen ist (sie laden noch), und bekämen Zurück sonst vor ihr.
 */
@Composable
fun ScreenBackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    val help = LocalHelp.current
    BackHandler(enabled = enabled && help?.isOpen != true, onBack = onBack)
}
