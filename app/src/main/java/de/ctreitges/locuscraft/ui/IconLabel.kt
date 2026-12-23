package de.ctreitges.locuscraft.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Symbol vor dem Text eines Knopfs (Material Symbols Rounded, docs/design/ux-spec.md §4). Das Symbol ist dekorativ —
 * der Text sagt alles, der Vorleser liest nur ihn. Große Schrift bricht in eine zweite Zeile um. Farbe kommt vom Knopf (LocalContentColor).
 */
@Composable
fun RowScope.IconLabel(
    @DrawableRes icon: Int,
    text: String,
    style: TextStyle = LocalTextStyle.current,
    iconSize: Dp = 24.dp,
    maxLines: Int = 2,
) {
    Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(iconSize))
    Spacer(Modifier.width(8.dp))
    Text(text, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}
