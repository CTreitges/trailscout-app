package de.ctreitges.locuscraft.ui.theme

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Fest dunkles Theme aus colors.xml; TsPalette (Kotlin) darf nicht von colors.xml wegdriften. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class TrailScoutThemeTest {
    @get:Rule
    val rule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun rendersTextInsideTheme() {
        rule.setContent { TrailScoutTheme { Text("Hallo TrailScout") } }
        rule.onNodeWithText("Hallo TrailScout").assertIsDisplayed()
    }

    @Test
    fun colorSchemeUsesTokensAndNoBaselinePurple() {
        var background: Color? = null
        var primary: Color? = null
        var surfaceContainer: Color? = null
        var secondaryContainer: Color? = null
        var inversePrimary: Color? = null
        rule.setContent {
            TrailScoutTheme {
                background = MaterialTheme.colorScheme.background
                primary = MaterialTheme.colorScheme.primary
                surfaceContainer = MaterialTheme.colorScheme.surfaceContainer
                secondaryContainer = MaterialTheme.colorScheme.secondaryContainer
                inversePrimary = MaterialTheme.colorScheme.inversePrimary
            }
        }
        rule.waitForIdle()
        assertEquals(TsPalette.background, background)
        assertEquals(TsPalette.primary, primary)
        assertEquals(TsPalette.surfaceContainer, surfaceContainer)
        assertEquals(TsPalette.secondaryContainer, secondaryContainer)
        assertEquals(TsPalette.primaryContainer, inversePrimary)
        // M3-Grundfarbe Lila (dark primary #D0BCFF) darf nicht durchscheinen.
        assertNotEquals(Color(0xFFD0BCFF), primary)
    }

    @Test
    fun tsColorsComeFromResources() {
        var recording: Color? = null
        var disabledContent: Color? = null
        rule.setContent {
            TrailScoutTheme {
                recording = MaterialTheme.ts.recording
                disabledContent = MaterialTheme.ts.disabledContent
            }
        }
        rule.waitForIdle()
        assertEquals(TsPalette.recording, recording)
        assertEquals(TsPalette.disabledContent, disabledContent)
    }

    @Test
    fun tsColorsFallBackToPaletteOutsideTheme() {
        var recording: Color? = null
        rule.setContent { recording = MaterialTheme.ts.recording }
        rule.waitForIdle()
        assertEquals(TsPalette.recording, recording)
    }

    @Test
    fun paletteMatchesColorResources() {
        val expected = mapOf(
            R.color.ts_background to TsPalette.background,
            R.color.ts_surface to TsPalette.surface,
            R.color.ts_surfaceContainerLowest to TsPalette.surfaceContainerLowest,
            R.color.ts_surfaceContainerLow to TsPalette.surfaceContainerLow,
            R.color.ts_surfaceContainer to TsPalette.surfaceContainer,
            R.color.ts_surfaceContainerHigh to TsPalette.surfaceContainerHigh,
            R.color.ts_surfaceContainerHighest to TsPalette.surfaceContainerHighest,
            R.color.ts_surfaceBright to TsPalette.surfaceBright,
            R.color.ts_onSurface to TsPalette.onSurface,
            R.color.ts_onSurfaceVariant to TsPalette.onSurfaceVariant,
            R.color.ts_outline to TsPalette.outline,
            R.color.ts_outlineVariant to TsPalette.outlineVariant,
            R.color.ts_primary to TsPalette.primary,
            R.color.ts_onPrimary to TsPalette.onPrimary,
            R.color.ts_primaryContainer to TsPalette.primaryContainer,
            R.color.ts_onPrimaryContainer to TsPalette.onPrimaryContainer,
            R.color.ts_secondary to TsPalette.secondary,
            R.color.ts_onSecondary to TsPalette.onSecondary,
            R.color.ts_secondaryContainer to TsPalette.secondaryContainer,
            R.color.ts_onSecondaryContainer to TsPalette.onSecondaryContainer,
            R.color.ts_tertiary to TsPalette.tertiary,
            R.color.ts_onTertiary to TsPalette.onTertiary,
            R.color.ts_tertiaryContainer to TsPalette.tertiaryContainer,
            R.color.ts_onTertiaryContainer to TsPalette.onTertiaryContainer,
            R.color.ts_error to TsPalette.error,
            R.color.ts_onError to TsPalette.onError,
            R.color.ts_errorContainer to TsPalette.errorContainer,
            R.color.ts_onErrorContainer to TsPalette.onErrorContainer,
            R.color.ts_recording to TsPalette.recording,
            R.color.ts_onRecording to TsPalette.onRecording,
            R.color.ts_recordingContainer to TsPalette.recordingContainer,
            R.color.ts_recordingText to TsPalette.recordingText,
            R.color.ts_success to TsPalette.success,
            R.color.ts_onSuccess to TsPalette.onSuccess,
            R.color.ts_successContainer to TsPalette.successContainer,
            R.color.ts_onSuccessContainer to TsPalette.onSuccessContainer,
            R.color.ts_warning to TsPalette.warning,
            R.color.ts_onWarning to TsPalette.onWarning,
            R.color.ts_warningContainer to TsPalette.warningContainer,
            R.color.ts_onWarningContainer to TsPalette.onWarningContainer,
            R.color.ts_disabledContainer to TsPalette.disabledContainer,
            R.color.ts_disabledContent to TsPalette.disabledContent,
        )
        expected.forEach { (res, color) ->
            assertEquals(context.resources.getResourceEntryName(res), color.toArgb(), context.getColor(res))
        }
        // Jede ts_-Farbe aus colors.xml ist oben erfasst (neue Farbe ohne Kotlin-Gegenstück fällt auf).
        val inXml = Colors.read(PaletteContrastTest.resFile("src/main/res/values/colors.xml")).keys.filter { it.startsWith("ts_") }
        assertEquals(inXml.sorted(), expected.keys.map { context.resources.getResourceEntryName(it) }.sorted())
    }
}
