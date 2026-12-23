package de.ctreitges.locuscraft.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.ui.theme.TsDimens
import de.ctreitges.locuscraft.ui.theme.TsOutlinedButton
import de.ctreitges.locuscraft.ui.theme.tsButtonColors
import de.ctreitges.locuscraft.ui.wholeWords

/** Hauptknopf eines Bildschirms (gefüllt, 64 dp, 22 sp); höchstens einer je Bildschirm. Der Text bricht um, statt gekürzt zu werden. */
@Composable
fun TsPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = TsDimens.heroButtonHeight),
        enabled = enabled,
        colors = tsButtonColors(),
    ) { ButtonLabel(text, icon, MaterialTheme.typography.titleLarge) }
}

/** Zweitrangiger Knopf (umrandet, 56 dp, 18 sp): „Abbrechen“ und Nebenaufgaben. */
@Composable
fun TsSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
) {
    TsOutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = TsDimens.buttonHeight),
        enabled = enabled,
    ) { ButtonLabel(text, icon, MaterialTheme.typography.labelLarge) }
}

/**
 * Anders als `IconLabel` ohne Kürzung: bei 200 % Schrift muss der ganze Text lesbar bleiben. Passt „Offline-Routen“ nicht in eine
 * Zeile, bricht Android nur mit Silbentrennung hinter dem Strich um, sonst mitten im Wort („Offline-Rou|ten“).
 */
@Composable
private fun RowScope.ButtonLabel(text: String, @DrawableRes icon: Int?, style: TextStyle) {
    if (icon != null) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(8.dp))
    }
    Text(text, style = style.wholeWords(), textAlign = TextAlign.Center, modifier = Modifier.weight(1f, fill = false))
}
