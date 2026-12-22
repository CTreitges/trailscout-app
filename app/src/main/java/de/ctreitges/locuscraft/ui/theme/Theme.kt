package de.ctreitges.locuscraft.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R

/**
 * Farben, die M3 nicht kennt: Aufnahme-Rot, Erfolg, Warnung (je mit on-/Container-Variante) und deckende Farben für
 * ausgegraute Knöpfe. Zugriff in der Oberfläche über `MaterialTheme.ts.recording` usw.
 */
@Immutable
data class TsColors(
    val recording: Color,
    val onRecording: Color,
    val recordingContainer: Color,
    val recordingText: Color,
    val success: Color,
    val onSuccess: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val warning: Color,
    val onWarning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val disabledContainer: Color,
    val disabledContent: Color,
)

/** Außerhalb von TrailScoutTheme (Vorschau, Tests) gilt die TsPalette-Fassung. */
val LocalTsColors = staticCompositionLocalOf { TsPalette.tsColors }

/** `MaterialTheme.ts.recording` — Gegenstück zu `MaterialTheme.colorScheme.primary`. */
val MaterialTheme.ts: TsColors
    @Composable
    @ReadOnlyComposable
    get() = LocalTsColors.current

// Context7: Compose Material 3 darkColorScheme (Überladung mit Surface-Container-Rollen).
// Jede Rolle aus res/values/colors.xml; Rollen ohne eigenen Token sind abgeleitet (Kommentar), damit keine
// M3-Grundfarbe (Lila) durchscheint.
@Composable
@ReadOnlyComposable
private fun tsColorScheme(): ColorScheme = darkColorScheme(
    primary = colorResource(R.color.ts_primary),
    onPrimary = colorResource(R.color.ts_onPrimary),
    primaryContainer = colorResource(R.color.ts_primaryContainer),
    onPrimaryContainer = colorResource(R.color.ts_onPrimaryContainer),
    inversePrimary = colorResource(R.color.ts_primaryContainer), // Snackbar-Aktion auf heller Fläche
    secondary = colorResource(R.color.ts_secondary),
    onSecondary = colorResource(R.color.ts_onSecondary),
    secondaryContainer = colorResource(R.color.ts_secondaryContainer),
    onSecondaryContainer = colorResource(R.color.ts_onSecondaryContainer),
    tertiary = colorResource(R.color.ts_tertiary),
    onTertiary = colorResource(R.color.ts_onTertiary),
    tertiaryContainer = colorResource(R.color.ts_tertiaryContainer),
    onTertiaryContainer = colorResource(R.color.ts_onTertiaryContainer),
    background = colorResource(R.color.ts_background),
    onBackground = colorResource(R.color.ts_onSurface), // kein eigener Token: = onSurface
    surface = colorResource(R.color.ts_surface),
    onSurface = colorResource(R.color.ts_onSurface),
    surfaceVariant = colorResource(R.color.ts_surfaceContainerHighest), // Alt-Rolle, M3-Tonwert = Highest
    onSurfaceVariant = colorResource(R.color.ts_onSurfaceVariant),
    surfaceTint = colorResource(R.color.ts_primary), // M3-Standard: = primary
    inverseSurface = colorResource(R.color.ts_onSurface), // Snackbar: helle Fläche, dunkler Text
    inverseOnSurface = colorResource(R.color.ts_surfaceContainer),
    error = colorResource(R.color.ts_error),
    onError = colorResource(R.color.ts_onError),
    errorContainer = colorResource(R.color.ts_errorContainer),
    onErrorContainer = colorResource(R.color.ts_onErrorContainer),
    outline = colorResource(R.color.ts_outline),
    outlineVariant = colorResource(R.color.ts_outlineVariant),
    surfaceBright = colorResource(R.color.ts_surfaceBright),
    surfaceContainer = colorResource(R.color.ts_surfaceContainer),
    surfaceContainerHigh = colorResource(R.color.ts_surfaceContainerHigh),
    surfaceContainerHighest = colorResource(R.color.ts_surfaceContainerHighest),
    surfaceContainerLow = colorResource(R.color.ts_surfaceContainerLow),
    surfaceContainerLowest = colorResource(R.color.ts_surfaceContainerLowest),
    surfaceDim = colorResource(R.color.ts_background), // M3-Dark: surfaceDim = surface
)

@Composable
@ReadOnlyComposable
private fun tsColors(): TsColors = TsColors(
    recording = colorResource(R.color.ts_recording),
    onRecording = colorResource(R.color.ts_onRecording),
    recordingContainer = colorResource(R.color.ts_recordingContainer),
    recordingText = colorResource(R.color.ts_recordingText),
    success = colorResource(R.color.ts_success),
    onSuccess = colorResource(R.color.ts_onSuccess),
    successContainer = colorResource(R.color.ts_successContainer),
    onSuccessContainer = colorResource(R.color.ts_onSuccessContainer),
    warning = colorResource(R.color.ts_warning),
    onWarning = colorResource(R.color.ts_onWarning),
    warningContainer = colorResource(R.color.ts_warningContainer),
    onWarningContainer = colorResource(R.color.ts_onWarningContainer),
    disabledContainer = colorResource(R.color.ts_disabledContainer),
    disabledContent = colorResource(R.color.ts_disabledContent),
)

/** Karten 20 dp (UX-Spec §1.3); Knöpfe bleiben voll rund (M3-Standard). */
private val TsShapes = Shapes(large = RoundedCornerShape(TsDimens.cardRadius), medium = RoundedCornerShape(12.dp))

/**
 * Fest dunkel, kein dynamicDarkColorScheme (Dynamic Color = nein); isSystemInDarkTheme() wird bewusst nicht gefragt.
 * Typografie = [TsTypography] (keine Stufe unter 16 sp, UX-Spec §3). Die Karte selbst bleibt hell (eigener Stil).
 * https://developer.android.com/develop/ui/compose/designsystems/material3
 */
@Composable
fun TrailScoutTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalTsColors provides tsColors()) {
        MaterialTheme(
            colorScheme = tsColorScheme(),
            typography = TsTypography,
            shapes = TsShapes,
            content = content,
        )
    }
}

/** Gefüllter Knopf, der ausgegraut lesbar bleibt (≥ 4,5:1 statt M3-Standard ≈ 2,9:1). */
@Composable
fun tsButtonColors(): ButtonColors = ButtonDefaults.buttonColors(
    disabledContainerColor = MaterialTheme.ts.disabledContainer,
    disabledContentColor = MaterialTheme.ts.disabledContent,
)

/** Umrandeter Knopf, ausgegraut lesbar (Text in disabledContent auf dem Untergrund); Rand dazu: [tsOutlinedButtonBorder]. */
@Composable
fun tsOutlinedButtonColors(contentColor: Color = MaterialTheme.colorScheme.primary): ButtonColors =
    ButtonDefaults.outlinedButtonColors(contentColor = contentColor, disabledContentColor = MaterialTheme.ts.disabledContent)

/** Rand des umrandeten Knopfs: ausgegraut in disabledContent statt M3-Standard (onSurface 12 %, kaum sichtbar). */
@Composable
fun tsOutlinedButtonBorder(enabled: Boolean): BorderStroke =
    BorderStroke(1.dp, if (enabled) MaterialTheme.colorScheme.outline else MaterialTheme.ts.disabledContent)
