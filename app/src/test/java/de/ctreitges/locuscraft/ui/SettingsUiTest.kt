package de.ctreitges.locuscraft.ui

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.coordinates.CoordinateStyle
import de.ctreitges.locuscraft.guide.NavState
import de.ctreitges.locuscraft.guide.VoiceStatus
import de.ctreitges.locuscraft.navigation.GuidanceView
import de.ctreitges.locuscraft.settings.AppSettings
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.settings.SettingsPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Einstellungen (M3b Teil 3): Koordinatenformat wählen wirkt in der Anzeige, Sprachausgabe an/aus mit Test-Ansage,
 * „Bildschirm an während Navigation“ — und die Navigationsleiste folgt beiden Schaltern.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val point = GeoPoint(50.38611, 7.01111)

    private fun scrolledTo(text: String): SemanticsNodeInteraction {
        rule.onNode(hasScrollAction()).performScrollToNode(hasText(text))
        return rule.onNodeWithText(text)
    }

    /** Einstellungen-Bildschirm wie in der App: Änderungen gehen in den Zustand zurück (wie MainActivity.changeSettings). */
    private fun showSettings(
        initial: AppSettings = AppSettings(),
        page: SettingsPage = SettingsPage.NAVIGATION,
        voiceTest: VoiceStatus? = null,
        onTest: () -> Unit = {},
    ): () -> AppSettings {
        var settings by mutableStateOf(initial)
        rule.setContent {
            SettingsScreen(
                state = SettingsState(emptyList(), null, false, null, RoutingDataState(emptyList(), null, null), app = settings, voiceTest = voiceTest),
                actions = SettingsActions({}, {}, {}, RoutingDataActions({}, {}, {}), onSettings = { settings = it }, onTestVoice = onTest),
                startPage = page,
            )
        }
        return { settings }
    }

    @Test
    fun choosingAFormatSelectsItAndShowsAnExample() {
        val current = showSettings(page = SettingsPage.DISPLAY)
        rule.onNodeWithText("Dezimal").assertIsSelected()
        scrolledTo("N 50° 23' 10,0\" O 7° 0' 40,0\"").assertIsDisplayed()
        rule.onNodeWithText("Grad, Minuten, Sekunden").performClick()
        assertEquals(CoordinateStyle.DEGREES_MINUTES_SECONDS, current().coordinates)
        rule.onNodeWithText("Grad, Minuten, Sekunden").assertIsSelected()
    }

    @Test
    fun voiceAndScreenSwitchesToggleAndSayTheirState() {
        val current = showSettings()
        val voice = context.getString(R.string.settings_voice_switch)
        val screen = context.getString(R.string.settings_keep_screen_on)
        scrolledTo(voice).assertIsOn().performClick()
        assertFalse(current().voice)
        rule.onNodeWithText(voice).assertIsOff()
        scrolledTo(screen).assertIsOn().performClick()
        assertFalse(current().keepScreenOn)
        assertEquals(CoordinateStyle.DECIMAL, current().coordinates)
    }

    /** Akku: ab Werk aus; der Schalter für die Navigation bleibt davon unberührt. */
    @Test
    fun screenOnWhileRecordingIsOffUntilSwitchedOn() {
        val current = showSettings(page = SettingsPage.RECORDING)
        scrolledTo("Bildschirm an während der Aufzeichnung").assertIsOff().performClick()
        assertTrue(current().keepScreenOnRecording)
        assertTrue(current().keepScreenOn)
    }

    @Test
    fun testAnnouncementWorksEvenWithVoiceOffAndExplainsAMissingVoice() {
        var tested = 0
        showSettings(AppSettings(voice = false), voiceTest = VoiceStatus.MISSING) { tested++ }
        scrolledTo(context.getString(R.string.settings_voice_test)).performClick()
        assertEquals(1, tested)
        scrolledTo(context.getString(R.string.nav_voice_missing)).assertIsDisplayed()
    }

    /** Koordinaten-Leiste: große Zeile im gewählten Format, kleine dezimal. */
    @Test
    fun coordinatePanelFollowsTheChosenFormat() {
        rule.setContent {
            CompositionLocalProvider(LocalAppSettings provides AppSettings(CoordinateStyle.DEGREES_MINUTES_SECONDS)) {
                MapWithWork(targetWork(point, label = null, noStart = false, navigating = false, TargetActions()))
            }
        }
        rule.onNodeWithText("N 50° 23' 10,0\" O 7° 0' 40,0\"").assertIsDisplayed()
        rule.onNodeWithText("N 50,38611°   O 7,01111°").assertIsDisplayed()
    }

    private val guidance = GuidanceView(
        isTrack = false, title = null, line = emptyList(), lineVersion = 0, nextTurn = null,
        remainingM = 2300.0, remainingS = 2100.0, off = false, offsetM = 3.0, rerouting = false, beeline = null,
        finished = false, waitingForFix = false,
    )

    private fun showPanel(settings: AppSettings, voice: VoiceStatus = VoiceStatus.READY): View {
        lateinit var view: View
        rule.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalAppSettings provides settings) {
                Column {
                    TurnCard(NavState(guidance, voice = voice), onClose = {})
                    NavigationDetails(NavigationUi(NavState(guidance, voice = voice), {}, {}, {}))
                }
            }
        }
        rule.waitForIdle()
        return view
    }

    @Test
    fun navigationKeepsTheScreenOnByDefault() {
        assertTrue(showPanel(AppSettings()).keepScreenOn)
    }

    @Test
    fun navigationLetsTheScreenSleepWhenSwitchedOff() {
        assertFalse(showPanel(AppSettings(keepScreenOn = false)).keepScreenOn)
    }

    /** Ansagen aus: Schalter steht auf aus, statt „keine deutsche Stimme“ (die fehlende Stimme ist dann egal). */
    @Test
    fun navigationSaysThatAnnouncementsAreOff() {
        showPanel(AppSettings(voice = false), voice = VoiceStatus.MISSING)
        rule.onNodeWithText("Ansagen").assertIsOff()
        rule.onNodeWithText(context.getString(R.string.nav_voice_missing)).assertDoesNotExist()
    }
}
