package de.ctreitges.locuscraft.ui

import android.content.ComponentName
import android.content.Context
import android.speech.tts.TextToSpeech
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.guide.NavState
import de.ctreitges.locuscraft.guide.VoiceStatus
import de.ctreitges.locuscraft.navigation.Beeline
import de.ctreitges.locuscraft.navigation.GuidanceView
import de.ctreitges.locuscraft.navigation.UpcomingTurn
import de.ctreitges.locuscraft.routing.TurnCommand
import de.ctreitges.locuscraft.routing.TurnHint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Leisten der Navigation (M2b Teil 2): Abbiegung groß mit Entfernung, Rest mit Zeit, Abweichung und GPS-Verlust als
 * Warnung mit Text, „Navigation beenden“ mit Rückfrage bzw. nach dem Ziel „Schließen“; Dienst im Manifest als Vordergrunddienst „location“.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NavigationPanelTest {
    @get:Rule
    val rule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private val base = GuidanceView(
        isTrack = false, title = null, line = emptyList(), lineVersion = 0,
        nextTurn = UpcomingTurn(3, TurnHint(10, TurnCommand.LEFT, null, 0), 118.0, "Links abbiegen"),
        remainingM = 2300.0, remainingS = 2100.0, off = false, offsetM = 3.0, rerouting = false, beeline = null,
        finished = false, waitingForFix = false,
    )

    private var voiceSetTo: Boolean? = null

    /** Karte, Restzeile und Aufgeklapptes untereinander, wie im Kartenbildschirm mit offener Restzeile. */
    private fun show(state: NavState, onStop: () -> Unit = {}, onClose: () -> Unit = {}) = rule.setContent {
        Column {
            TurnCard(state, onClose)
            if (!state.view.finished) {
                RestText(state, withTime = true)
                NavigationDetails(NavigationUi(state, onStop, onClose, onVoice = { voiceSetTo = it }))
            }
        }
    }

    @Test
    fun nextTurnIsShownLargeWithRemainingDistanceAndTime() {
        show(NavState(base, voice = VoiceStatus.READY))
        rule.onNodeWithText("120\u00A0m").assertIsDisplayed()
        rule.onNodeWithText("Links abbiegen").assertIsDisplayed()
        rule.onNodeWithText("noch 2,3\u00A0km · 35\u00A0min").assertIsDisplayed()
    }

    /** Prüfer TF-RIDE: Ohne GPS blieb der letzte Rest stehen und sah gültig aus. */
    @Test
    fun withoutAFreshPositionTheRestIsADash() {
        show(NavState(base, noGps = true))
        rule.onNodeWithText("noch –").assertIsDisplayed()
        rule.onNodeWithText("2,3\u00A0km", substring = true).assertDoesNotExist()
    }

    @Test
    fun beforeTheFirstFixTheRestIsADash() {
        show(NavState(base.copy(waitingForFix = true)))
        rule.onNodeWithText("noch –").assertIsDisplayed()
    }

    @Test
    fun announcementsCanBeSwitchedOff() {
        show(NavState(base))
        rule.onNodeWithText("Ansagen").assertIsOn().performClick()
        assertEquals(false, voiceSetTo)
    }

    @Test
    fun offRouteWithoutRoutingDataShowsWarningAndBeeline() {
        show(NavState(base.copy(off = true, offsetM = 64.0, nextTurn = null, beeline = Beeline(64.0, 2.0))))
        rule.onNodeWithText("Route verlassen, 60\u00A0m daneben").assertIsDisplayed()
        rule.onNodeWithText("Zurück zur Route: 60\u00A0m Richtung Nord").assertIsDisplayed()
    }

    @Test
    fun afterARerouteTheNewRouteIsNamed() {
        show(NavState(base.copy(newRoute = true, lineVersion = 1)))
        rule.onNodeWithText("Neue Route ab hier").assertIsDisplayed()
        rule.onNodeWithText("Links abbiegen").assertIsDisplayed()
    }

    /** Review PR #23: TalkBack las den Abstand abseits der Route bei jedem Fix neu vor. */
    @Test
    fun changingDistancesAreNotInALiveRegion() {
        val live = SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)
        val quiet = !live and !hasAnyAncestor(live)
        show(NavState(base.copy(off = true, offsetM = 64.0, nextTurn = null, beeline = Beeline(64.0, 2.0))))
        rule.onNodeWithText("Route verlassen, 60\u00A0m daneben", useUnmergedTree = true).assert(quiet)
        rule.onNodeWithText("Zurück zur Route: 60\u00A0m Richtung Nord", useUnmergedTree = true).assert(quiet)
    }

    @Test
    fun turnDistanceIsQuietButTheActionIsAnnounced() {
        val live = SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)
        show(NavState(base))
        rule.onNodeWithText("120\u00A0m", useUnmergedTree = true).assert(!live and !hasAnyAncestor(live))
        rule.onNodeWithText("Links abbiegen", useUnmergedTree = true).assert(live)
    }

    @Test
    fun reroutingAndNoGpsAreSaidInWords() {
        show(NavState(base.copy(off = true, rerouting = true)))
        rule.onNodeWithText("Route wird neu berechnet …").assertIsDisplayed()
    }

    @Test
    fun noGpsWinsOverEverythingElse() {
        show(NavState(base, noGps = true))
        rule.onNodeWithText(context.getString(R.string.nav_no_gps)).assertIsDisplayed()
    }

    @Test
    fun trackShowsNameWarningAndNoDestinationWording() {
        show(NavState(base.copy(isTrack = true, title = "Ahrsteig", nextTurn = null, remainingS = null, off = true, offsetM = 85.0)))
        rule.onNodeWithText("Track folgen: Ahrsteig").assertIsDisplayed()
        rule.onNodeWithText("Track verlassen, 90\u00A0m daneben").assertIsDisplayed()
        rule.onNodeWithText("noch 2,3\u00A0km").assertIsDisplayed()
    }

    @Test
    fun missingGermanVoiceIsExplained() {
        show(NavState(base, voice = VoiceStatus.MISSING))
        rule.onNodeWithText(context.getString(R.string.nav_voice_missing)).assertIsDisplayed()
    }

    @Test
    fun stopAsksBeforeItEndsTheNavigation() {
        var stopped = 0
        show(NavState(base), onStop = { stopped++ })
        rule.onNodeWithText("Navigation beenden").performClick()
        rule.onNodeWithText("Weiter navigieren").performClick()
        assertEquals("ein Fehltipp beendet nichts", 0, stopped)
        rule.onNodeWithText("Navigation beenden").performClick()
        rule.onNode(hasText("Navigation beenden") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(1, stopped)
    }

    @Test
    fun afterArrivalOnlyCloseRemains() {
        var closed = false
        show(NavState(base.copy(finished = true)), onClose = { closed = true })
        rule.onNodeWithText("Ziel erreicht").assertIsDisplayed()
        rule.onNodeWithText("Schließen").performClick()
        assertTrue(closed)
    }

    @Test
    fun everyTurnCommandHasAnIcon() {
        TurnCommand.entries.forEach { assertTrue(it.name, turnIcon(it) != 0) }
        assertEquals(R.drawable.ic_turn_left, turnIcon(TurnCommand.LEFT))
        assertEquals(R.drawable.ic_roundabout_right, turnIcon(TurnCommand.ROUNDABOUT))
    }

    @Test
    fun navigationServiceIsALocationForegroundServiceAndNotExported() {
        @Suppress("DEPRECATION")
        val info = context.packageManager.getServiceInfo(
            ComponentName(context, "de.ctreitges.locuscraft.guide.NavigationService"),
            PackageManager.GET_META_DATA,
        )
        assertFalse(info.exported)
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION, info.foregroundServiceType)
    }

    @Test
    fun appMaySeeSpeechEngines() {
        val manifest = java.io.File("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE))
    }
}
