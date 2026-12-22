package de.ctreitges.locuscraft.ui.components

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Abstand zur Tastatur für Bildschirme, die den Abstand des äußeren `Scaffold` (`Modifier.padding(padding)`) tragen: Die
 * Navigationsleiste steckt darin schon und wird hier abgezogen, sonst entstünde über der Tastatur eine Lücke. Doppelt
 * angewendet (`ScreenOverlay` und [TsFormScaffold]) zählt er einmal. Nicht mit `imePadding()` mischen und den
 * Scaffold-Abstand nicht mit `consumeWindowInsets` melden, sonst fehlt die Höhe der Navigationsleiste.
 */
// Compose-Doku „About window insets“: WindowInsets.ime, exclude; windowInsetsPadding meldet das Verbrauchte nach innen.
@Composable
fun Modifier.tsImePadding(): Modifier = windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars))
