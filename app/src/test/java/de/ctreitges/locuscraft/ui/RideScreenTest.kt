package de.ctreitges.locuscraft.ui

import android.os.Bundle
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.guide.NavState
import de.ctreitges.locuscraft.location.LocationAccess
import de.ctreitges.locuscraft.navigation.GuidanceView
import de.ctreitges.locuscraft.recording.LiveValues
import de.ctreitges.locuscraft.recording.ProblemAction
import de.ctreitges.locuscraft.recording.RecordingProblem
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.components.assertFullyReadable
import de.ctreitges.locuscraft.ui.components.show
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Große Anzeige für unterwegs bei 100 % und 200 % Schrift. Bildschirmgröße wie das Pixel 9 (411 × 914 dp). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RideScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val live = RecordingUi.Active(LiveValues(65 * 60_000L, 112_340.0), paused = false, waitingForGps = false)
    private val fix = CompassFix(GeoPoint(50.2, 6.8), accuracyM = 5f, speedMps = 18 / 3.6, altitudeM = 1500.0)
    private val route = GuidanceView(
        isTrack = false, title = null, line = emptyList(), lineVersion = 0, nextTurn = null,
        remainingM = 2300.0, remainingS = 2100.0, off = false, offsetM = 3.0, rerouting = false, beeline = null,
        finished = false, waitingForFix = false,
    )
    private var closed = 0
    private var solved: ProblemAction? = null
    private var askedPrecise = 0

    private fun showRide(fontScale: Float, recording: RecordingUi = live, fix: CompassFix? = this.fix, view: GuidanceView? = null, access: LocationAccess = LocationAccess.PRECISE) =
        rule.show(fontScale) {
            RideScreen(
                RideInput(System.currentTimeMillis(), recording, 321.0, fix, fixAgeMs = fix?.let { 1_000L }, navigation = view?.let { NavState(it) }, access = access),
                RideActions(onBack = { closed++ }, onAllowPrecise = { askedPrecise++ }, onRecordingProblem = { solved = it }),
            )
        }

    private fun assertReadable(vararg texts: String) = texts.forEach {
        val node = rule.onNodeWithText(it, useUnmergedTree = true)
        node.performScrollTo().assertIsDisplayed()
        node.assertFullyReadable()
    }

    private val recorded = arrayOf(
        "Tempo in km/h", "18", "Strecke in km", "112,34", "Unterwegs in Std.", "1:05", "Höhe in m", "1500", "Bergauf in m", "321", "Uhrzeit",
    )

    /** Am Lenker wischt niemand: Bei normaler Schrift steht alles ohne Scrollen da. */
    @Test
    fun sixValuesFitWithoutScrollingAtNormalFont() {
        showRide(1f)
        recorded.forEach { rule.onNodeWithText(it, useUnmergedTree = true).assertIsDisplayed() }
        assertReadable(*recorded)
    }

    @Test
    fun everyValueIsReadableAtDoubleFont() {
        showRide(2f)
        assertReadable(*recorded)
    }

    /**
     * Ohne Lesebrille: Die Zahl wächst, bis der Platz aufgebraucht ist. Gemessen wird der Platz (war 35 dp, damit blieb es
     * bei der kleinsten Schrift); die gewählte Schriftgröße selbst gibt Compose nicht heraus.
     */
    @Test
    fun numbersGetRoomToBeLarge() {
        showRide(1f)
        assertTrue("${roomFor("18")} dp", roomFor("18") >= 80)
    }

    @Test
    fun numbersGetMoreRoomAtDoubleFont() {
        showRide(2f)
        assertTrue("${roomFor("18")} dp", roomFor("18") >= 120)
    }

    private fun roomFor(number: String): Int {
        val results = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText(number, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return with(rule.density) { results.single().layoutInput.constraints.maxHeight.toDp().value.toInt() }
    }

    @Test
    fun navigationShowsRestAndArrival() {
        showRide(2f, view = route)
        assertReadable("Rest in km", "2,3", "Ankunft")
        rule.onNodeWithText("Strecke in km", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun screenReaderHearsEachValueAsOneSentence() {
        showRide(1f, fix = null)
        rule.onNodeWithContentDescription("Strecke 112,34 km").assertIsDisplayed()
        rule.onNodeWithContentDescription("Höhe unbekannt").assertIsDisplayed()
        rule.onNodeWithText("Suche GPS-Signal …").assertIsDisplayed()
    }

    @Test
    fun standingRecordingOffersToContinueAtDoubleFont() {
        showRide(2f, live.copy(paused = true, problem = RecordingProblem.STANDS))
        rule.onNodeWithText("Fortsetzen").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(ProblemAction.RESUME, solved)
    }

    /** Nach einer Ablehnung zeigt Android oft keinen Dialog mehr; „Standort erlauben“ wäre dann eine Sackgasse. */
    @Test
    fun deniedLocationLeadsToTheAppSettings() {
        var denied by mutableStateOf(false)
        val called = mutableListOf<String>()
        rule.show(1f) {
            RideScreen(
                RideInput(0L, RecordingUi.Idle, null, null, null, null, access = LocationAccess.NONE, denied = denied),
                RideActions({}, onAllowLocation = { called += "Dialog" }, onOpenAppSettings = { called += "Einstellungen" }),
            )
        }
        rule.onNodeWithText("Standort erlauben").performClick()
        rule.runOnIdle { denied = true }
        rule.onNodeWithText("Der Standort ist nicht erlaubt.", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Standort erlauben").assertDoesNotExist()
        rule.onNodeWithText("Einstellungen öffnen").performClick()
        assertEquals(listOf("Dialog", "Einstellungen"), called)
    }

    @Test
    fun approximateLocationOffersThePreciseOneWithoutRecording() {
        showRide(2f, RecordingUi.Idle, fix = null, access = LocationAccess.APPROXIMATE)
        rule.onNodeWithText("Nur der ungefähre Standort ist erlaubt. Tempo, Höhe und Navigation brauchen den genauen.").assertIsDisplayed()
        rule.onNodeWithText("Genauen Standort erlauben").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, askedPrecise)
    }

    @Test
    fun withoutRecordingASentenceExplainsTheMissingValues() {
        showRide(1f, RecordingUi.Idle)
        rule.onNodeWithText("Strecke, Zeit und Bergauf erscheinen, sobald du aufzeichnest.").assertIsDisplayed()
        rule.onNodeWithText("Bergauf in m", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun backCloses() {
        showRide(1f)
        rule.onNodeWithContentDescription("Zurück").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, closed)
    }

    @Test
    fun openScreenSurvivesRotation() {
        val saved = Bundle()
        RideController().apply { open() }.saveState(saved)
        assertTrue(RideController().apply { restoreState(saved) }.isOpen)
        assertFalse(RideController().apply { restoreState(null) }.isOpen)
    }

    /** Navigation und Aufzeichnung halten den Bildschirm wach; endet die eine, darf er wegen der anderen nicht ausgehen. */
    @Test
    fun screenStaysOnUntilTheLastUserIsGone() {
        lateinit var view: View
        var navigating by mutableStateOf(true)
        var recording by mutableStateOf(true)
        rule.show(1f) {
            view = LocalView.current
            if (navigating) KeepScreenOn()
            if (recording) KeepScreenOn()
        }
        rule.runOnIdle { navigating = false }
        rule.runOnIdle { assertTrue(view.keepScreenOn) }
        rule.runOnIdle { recording = false }
        rule.runOnIdle { assertFalse(view.keepScreenOn) }
    }
}
