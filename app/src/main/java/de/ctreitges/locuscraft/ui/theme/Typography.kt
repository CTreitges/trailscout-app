package de.ctreitges.locuscraft.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp

private fun TextStyle.sized(size: Int, line: Int) = copy(fontSize = size.sp, lineHeight = line.sp)

/**
 * Schriftstufen der App (docs/design/ux-spec.md §3): M3-Type-Scale mit Systemschrift, aber keine Stufe unter 16 sp —
 * auch Texte, die Material selbst setzt (Dialogknöpfe, Feldbeschriftung), bleiben so lesbar. Stufen ab `headline`
 * sind groß genug und unverändert. Bildschirme nennen die Stufe, keine eigene `fontSize`.
 */
// Compose-Doku „Material Design 3 in Compose“, Typography: eigene Stufen im MaterialTheme; copy() behält Schriftschnitt und Laufweite.
val TsTypography: Typography = Typography().run {
    copy(
        titleLarge = titleLarge.sized(22, 28),
        titleMedium = titleMedium.sized(18, 26),
        titleSmall = titleSmall.sized(16, 22),
        bodyLarge = bodyLarge.sized(18, 26),
        bodyMedium = bodyMedium.sized(16, 24),
        bodySmall = bodySmall.sized(16, 22),
        labelLarge = labelLarge.sized(18, 24),
        labelMedium = labelMedium.sized(16, 22),
        labelSmall = labelSmall.sized(16, 22),
    )
}
