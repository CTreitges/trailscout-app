package de.ctreitges.locuscraft.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Kotlin-Fassung der TrailScout-Farb-Tokens (docs/design/ux-spec.md §2) für Stellen ohne Composition
 * (Tests, Vorschau ohne Theme). Die einzige Wahrheit ist res/values/colors.xml; das Theme liest per colorResource().
 * TrailScoutThemeTest prüft, dass beide Listen übereinstimmen.
 */
object TsPalette {
    /**
     * Deckkraft der Zeilen eines ausgeblendeten Ordners in der Bibliothek. 0,7 hält Text ≥ 4,5:1 und Schalter-Ränder
     * ≥ 3:1 (0,6 ergab 2,8:1 beim Schalter-Rand); PaletteContrastTest rechnet mit diesem Wert.
     */
    const val HIDDEN_ALPHA = 0.7f

    /**
     * Deckkraft der Fläche unter der Höhenprofil-Kurve (primary über dem Dialog). Bei 0,25 hebt sich die Linie mit
     * 4,7:1 von der Fläche ab (≥ 3:1 für Grafik); PaletteContrastTest rechnet mit diesem Wert.
     */
    const val PROFILE_FILL_ALPHA = 0.25f

    // M3-Rollen
    val background = Color(0xFF0F1311)
    val surface = Color(0xFF0F1311)
    val surfaceContainerLowest = Color(0xFF0A0D0B)
    val surfaceContainerLow = Color(0xFF161B18)
    val surfaceContainer = Color(0xFF1B211D)
    val surfaceContainerHigh = Color(0xFF252C27)
    val surfaceContainerHighest = Color(0xFF2F3731)
    val surfaceBright = Color(0xFF353E38)
    val onSurface = Color(0xFFE3E9E3)
    val onSurfaceVariant = Color(0xFFBAC5BC)
    val outline = Color(0xFF8A968D)
    val outlineVariant = Color(0xFF3B463E)
    val primary = Color(0xFF6FD9C7)
    val onPrimary = Color(0xFF00382F)
    val primaryContainer = Color(0xFF0F5B50)
    val onPrimaryContainer = Color(0xFFB4F2E6)
    val secondary = Color(0xFFD3C6A4)
    val onSecondary = Color(0xFF37301A)
    val secondaryContainer = Color(0xFF4D462F)
    val onSecondaryContainer = Color(0xFFEFE3C2)
    val tertiary = Color(0xFF9DCBF5)
    val onTertiary = Color(0xFF00324F)
    val tertiaryContainer = Color(0xFF1E4A6B)
    val onTertiaryContainer = Color(0xFFCFE5FF)
    val error = Color(0xFFFFB4AB)
    val onError = Color(0xFF690005)
    val errorContainer = Color(0xFF93000A)
    val onErrorContainer = Color(0xFFFFDAD6)

    // Zusatz-Tokens (LocalTsColors)
    val recording = Color(0xFFFF4D4D)
    val onRecording = Color(0xFF1A0508)
    val recordingContainer = Color(0xFF4A0F12)
    val recordingText = Color(0xFFFF8A80)
    val success = Color(0xFF7FDCA0)
    val onSuccess = Color(0xFF00391D)
    val successContainer = Color(0xFF123D25)
    val onSuccessContainer = Color(0xFFB5F3CA)
    val warning = Color(0xFFFFC85C)
    val onWarning = Color(0xFF3D2C00)
    val warningContainer = Color(0xFF4A3600)
    val onWarningContainer = Color(0xFFFFE3A8)
    val disabledContainer = Color(0xFF252C27)
    val disabledContent = Color(0xFF8A968D)

    /** Zusatz-Tokens als TsColors — Vorgabe von LocalTsColors außerhalb von TrailScoutTheme. */
    val tsColors = TsColors(
        recording = recording,
        onRecording = onRecording,
        recordingContainer = recordingContainer,
        recordingText = recordingText,
        success = success,
        onSuccess = onSuccess,
        successContainer = successContainer,
        onSuccessContainer = onSuccessContainer,
        warning = warning,
        onWarning = onWarning,
        warningContainer = warningContainer,
        onWarningContainer = onWarningContainer,
        disabledContainer = disabledContainer,
        disabledContent = disabledContent,
    )
}
