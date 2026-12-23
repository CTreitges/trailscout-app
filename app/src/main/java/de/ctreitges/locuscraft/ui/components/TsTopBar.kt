package de.ctreitges.locuscraft.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.ui.theme.TsDimens

/**
 * Kopf jedes Vollbilds: links der Zurück-Pfeil (56 dp, Vorleser „Zurück“), daneben die Überschrift, rechts höchstens
 * eine [action] (z. B. [TsMoreMenu]), davor mit [help] das „?“ zur passenden Hilfeseite. Steht über dem scrollenden Inhalt, nie darin. Der Titel bricht um.
 * [onBack] tut dasselbe wie die Zurück-Taste (BackHandler des Bildschirms).
 */
@Composable
fun TsTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    help: HelpPlace? = null,
    action: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = TsDimens.heroButtonHeight).padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(TsDimens.buttonHeight)) {
            Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.base_back))
        }
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        help?.let { TsHelpIcon(it) }
        action?.invoke()
    }
}
