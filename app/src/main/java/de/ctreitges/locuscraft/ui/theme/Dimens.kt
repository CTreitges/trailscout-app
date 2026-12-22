package de.ctreitges.locuscraft.ui.theme

import androidx.compose.ui.unit.dp

/** Layout-Tokens nach WhisperLoom-UX-Spec §1.3 (Raster 4 dp); Werte in docs/design/ux-spec.md §4. */
object TsDimens {
    /** Seitenrand links/rechts auf allen Bildschirmen. */
    val screenPadding = 20.dp

    /** Abstand zwischen Karten und zwischen Elementen einer Liste. */
    val itemSpacing = 16.dp

    /** Innenabstand einer Karte. */
    val cardPadding = 20.dp

    /** Abstand zwischen Abschnitten (z. B. „Karten“ und „Routing-Daten“). */
    val sectionSpacing = 24.dp

    /** Ecken einer Karte (ElevatedCard/Surface). */
    val cardRadius = 20.dp

    /** Höhe eines Primär-Knopfs; große Knöpfe auf der Karte („Hero“) sind höher. */
    val buttonHeight = 56.dp
    val heroButtonHeight = 64.dp

    /** Kleinste Trefferfläche jedes Bedienelements. */
    val minTouch = 48.dp
}
