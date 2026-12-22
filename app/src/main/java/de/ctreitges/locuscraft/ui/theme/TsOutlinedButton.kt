package de.ctreitges.locuscraft.ui.theme

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Umriss-Knopf mit gut sichtbarem Rand: Material 3 zeichnet ihn sonst in `outlineVariant` (#3B463E auf #0F1311 ≈ 1,6:1),
 * draußen in der Sonne ist die Knopffläche dann nicht zu erkennen. Hier Rand und Farben aus [tsOutlinedButtonBorder] und
 * [tsOutlinedButtonColors] (Rand `outline`, über 3:1, WCAG 1.4.11). Alle Umriss-Knöpfe der App laufen hierüber
 * (OutlinedButtonBorderTest).
 */
// Context7: Material 3 Compose OutlinedButton — Parameter border: BorderStroke?, Standard ButtonDefaults.outlinedButtonBorder(enabled).
@Composable
fun TsOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = tsOutlinedButtonColors(),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        colors = colors,
        border = tsOutlinedButtonBorder(enabled),
        contentPadding = contentPadding,
        content = content,
    )
}
