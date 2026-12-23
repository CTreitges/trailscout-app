package de.ctreitges.locuscraft.ui

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.guide.NavState
import de.ctreitges.locuscraft.guide.NavigationReplace
import de.ctreitges.locuscraft.navigation.GuidanceRules
import de.ctreitges.locuscraft.navigation.GuidanceTarget
import de.ctreitges.locuscraft.navigation.GuidanceView
import de.ctreitges.locuscraft.navigation.UpcomingTurn
import de.ctreitges.locuscraft.recording.LiveValues
import de.ctreitges.locuscraft.recording.RecordingProblem
import de.ctreitges.locuscraft.routing.TurnCommand
import de.ctreitges.locuscraft.routing.TurnHint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Leisten von Aufzeichnung und Navigation im Kartenbildschirm: was wo steht, wie viel Karte bleibt und dass nichts
 * Laufendes durch einen Fehltipp endet (map-screen.md §2). Gerechnet bei 923 dp Höhe, 52 davon Statusleiste, 20 unten.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h923dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PanelsTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var stopped = 0
    private var navigationStopped = 0
    private var closed = 0
    private var state by mutableStateOf(MapScreenState(hasMap = true, follow = FollowState.OFF))
    private var navigation by mutableStateOf<NavState?>(null)
    private var planning by mutableStateOf(false)
    private var target by mutableStateOf(false)
    private var finished by mutableStateOf(false)
    private var onTop by mutableStateOf(true)

    private val recording = RecordingUi.Active(LiveValues(durationMillis = 754_000, distanceM = 1_200.0), paused = false, waitingForGps = false)
    private val guiding = NavState(
        GuidanceView(
            isTrack = false, title = null, line = emptyList(), lineVersion = 0,
            nextTurn = UpcomingTurn(3, TurnHint(10, TurnCommand.LEFT, null, 0), 118.0, "Links abbiegen"),
            remainingM = 2300.0, remainingS = 2100.0, off = false, offsetM = 3.0, rerouting = false, beeline = null,
            finished = false, waitingForFix = false,
        ),
    )

    @Composable
    private fun Screen() = MapScreen(
        mapView = remember { View(ApplicationProvider.getApplicationContext()) },
        state = state,
        actions = MapScreenActions({}, onStop = { stopped++ }),
        insets = PaddingValues(top = 52.dp, bottom = 20.dp),
        work = if (target) sampleWork("Zielfeld") else if (planning) sampleWork("Planer") else null,
        navigation = navigation?.let { NavigationUi(it, { navigationStopped++ }, { closed++ }, {}) },
        finishedPanel = if (finished) ({ Text("Gespeichert") }) else null,
        onTop = onTop,
    )

    private fun show(fontScale: Float = 1f) = rule.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) { Screen() }
    }

    private fun bounds(tag: String) = rule.onNodeWithTag(tag).getUnclippedBoundsInRoot()

    /** Sichtbare Karte ohne den Teil hinter der Statusleiste. */
    private fun mapHeight(): Dp = bounds(MAP_AREA_TAG).let { it.bottom - maxOf(it.top, 52.dp) }

    private fun openRecording() = rule.onNode(hasText("0:12:34") and hasClickAction() and hasAnyAncestor(hasTestTag(MAP_BAR_TAG))).performClick()
    private fun openNavigation() = rule.onNodeWithTag(REST_LINE_TAG, useUnmergedTree = true).performClick()
    private fun inDialog(text: String) = rule.onNode(hasText(text) and hasClickAction() and hasAnyAncestor(isDialog()))
    private fun assertAbsent(text: String) = rule.onNodeWithText(text).assertDoesNotExist()

    // --- Höhen ---

    @Test
    fun navigatingAndRecordingLeaves560dpOfMap() {
        state = state.copy(recording = recording)
        navigation = guiding
        show()
        println("MESSWERT Navigieren+Aufzeichnen 100 %: ${mapHeight()}; ${listOf(TURN_CARD_TAG, REST_LINE_TAG, MAP_BAR_TAG).map { tag -> bounds(tag).let { it.bottom - it.top } }}")
        assertTrue("nur ${mapHeight()} Karte", mapHeight() >= 560.dp)
        assertEquals("map-screen.md §2.5", 644f, mapHeight().value, 644f * 0.05f)
    }

    @Test
    fun warningAndPauseKeepTheMapLarge() {
        state = state.copy(recording = recording.copy(paused = true))
        navigation = guiding.copy(view = guiding.view.copy(off = true, offsetM = 64.0, nextTurn = null))
        show()
        println("MESSWERT Warnung+Pausiert 100 %: ${mapHeight()}; ${listOf(TURN_CARD_TAG, REST_LINE_TAG, MAP_BAR_TAG).map { tag -> bounds(tag).let { it.bottom - it.top } }}")
        assertTrue("nur ${mapHeight()} Karte", mapHeight() >= 560.dp)
    }

    @Test
    fun doubleFontStillLeaves480dpOfMap() {
        state = state.copy(recording = recording)
        navigation = guiding
        show(fontScale = 2f)
        println("MESSWERT Navigieren+Aufzeichnen 200 %: ${mapHeight()}; ${listOf(TURN_CARD_TAG, REST_LINE_TAG, MAP_BAR_TAG).map { tag -> bounds(tag).let { it.bottom - it.top } }}")
        assertTrue("nur ${mapHeight()} Karte", mapHeight() >= 480.dp)
    }

    @Test
    fun openingLiesOverTheMapAndLeaves240dpFree() {
        state = state.copy(recording = recording)
        navigation = guiding
        show()
        val before = bounds(MAP_AREA_TAG)
        openRecording()
        rule.onNodeWithText("Stopp").assertIsDisplayed()
        assertEquals("die Karte springt nicht", before, bounds(MAP_AREA_TAG))
        val free = bounds(REST_LINE_TAG).top - before.top
        assertTrue("nur $free frei", free >= 240.dp)
        assertTrue("Folgen rückt mit", rule.onNodeWithContentDescription("Mein Standort").getUnclippedBoundsInRoot().bottom <= bounds(REST_LINE_TAG).top)
    }

    @Test
    fun atDoubleFontStopAndBarStayReachable() {
        state = state.copy(recording = recording.copy(waitingForGps = true, problem = RecordingProblem.STORAGE_LOW))
        navigation = guiding
        show(fontScale = 2f)
        rule.onNode(hasClickAction() and hasText("0:12:34") and hasAnyAncestor(hasTestTag(MAP_BAR_TAG))).performClick()
        rule.onNodeWithText("Stopp").assertIsDisplayed()
        rule.onNodeWithText("Menü").assertIsDisplayed()
        assertTrue(bounds(REST_LINE_TAG).top - bounds(MAP_AREA_TAG).top >= 240.dp)
    }

    // --- Was läuft, bleibt sichtbar ---

    @Test
    fun turnIsAtTheTopAndRestAboveTheBar() {
        state = state.copy(recording = recording)
        navigation = guiding
        show()
        assertEquals(0f, bounds(TURN_CARD_TAG).top.value, 0.5f)
        assertTrue(rule.onNodeWithText("Links abbiegen").getUnclippedBoundsInRoot().top >= 52.dp)
        assertEquals(bounds(TURN_CARD_TAG).bottom, bounds(MAP_AREA_TAG).top)
        assertEquals(bounds(REST_LINE_TAG).bottom, bounds(MAP_BAR_TAG).top)
        rule.onNodeWithText("noch 2,3\u00A0km · 35\u00A0min").assertIsDisplayed()
        rule.onNodeWithText("0:12:34").assertIsDisplayed()
    }

    @Test
    fun navigationStaysVisibleWhilePlanningAndWithATarget() {
        planning = true
        navigation = guiding
        show()
        val visible = listOf("Links abbiegen", "noch 2,3\u00A0km · 35\u00A0min")
        (visible + "Planer").forEach { rule.onNodeWithText(it).assertIsDisplayed() }
        target = true
        (visible + "Zielfeld").forEach { rule.onNodeWithText(it).assertIsDisplayed() }
        assertAbsent("Planer")
        rule.onNodeWithTag(RUNNING_LINE_TAG).performClick()
        rule.onNodeWithText("Navigation beenden").assertIsDisplayed()
        target = false
        assertAbsent("Navigation beenden")
        rule.onNodeWithText("Planer").assertIsDisplayed()
    }

    @Test
    fun onlyOnePartIsOpen() {
        state = state.copy(recording = recording)
        navigation = guiding
        show()
        openRecording()
        openNavigation()
        assertAbsent("Stopp")
        rule.onNodeWithText("Navigation beenden").assertIsDisplayed()
        openRecording()
        assertAbsent("Navigation beenden")
    }

    @Test
    fun arrivalIsClosedAtTheTopAndLeavesNoRest() {
        navigation = guiding
        show()
        openNavigation()
        navigation = guiding.copy(view = guiding.view.copy(finished = true))
        rule.onNodeWithText("Ziel erreicht").assertIsDisplayed()
        assertAbsent("Navigation beenden")
        rule.onNodeWithTag(REST_LINE_TAG).assertDoesNotExist()
        rule.onNodeWithText("Schließen").performClick()
        assertEquals(1, closed)
        // Die nächste Navigation beginnt zugeklappt.
        navigation = guiding
        assertAbsent("Navigation beenden")
    }

    @Test
    fun savedRecordingWaitsUntilNothingIsOpen() {
        navigation = guiding
        finished = true
        show()
        rule.onNodeWithText("Gespeichert").assertIsDisplayed()
        openNavigation()
        assertAbsent("Gespeichert")
    }

    // --- Schutz gegen Fehltipp ---

    @Test
    fun stopAsksAndTheRecordingRunsOnUntilConfirmed() {
        state = state.copy(recording = recording)
        show()
        openRecording()
        rule.onNodeWithText("Stopp").performClick()
        rule.onNodeWithText("Bisher: 0:12:34, 1,20\u00A0km.", substring = true).assertIsDisplayed()
        inDialog("Weiter aufzeichnen").performClick()
        assertEquals("ein Fehltipp beendet nichts", 0, stopped)
        rule.onNodeWithText("Stopp").performClick()
        inDialog("Beenden und speichern").performClick()
        assertEquals(1, stopped)
        assertAbsent("Stopp")
    }

    @Test
    fun pausedRecordingIsNotPromisedToRunOn() {
        state = state.copy(recording = recording.copy(paused = true))
        show()
        rule.onNode(hasText("Pausiert") and hasClickAction()).performClick()
        rule.onNodeWithText("Stopp").performClick()
        rule.onNodeWithText("Sie ist gerade angehalten.", substring = true).assertIsDisplayed()
        inDialog("Angehalten lassen").performClick()
        assertEquals(0, stopped)
    }

    @Test
    fun endingTheNavigationAsksFirst() {
        navigation = guiding
        show()
        openNavigation()
        rule.onNodeWithText("Navigation beenden").performClick()
        inDialog("Weiter navigieren").performClick()
        assertEquals(0, navigationStopped)
        rule.onNodeWithText("Navigation beenden").performClick()
        inDialog("Navigation beenden").performClick()
        assertEquals(1, navigationStopped)
    }

    @Test
    fun aNewTargetReplacesTheNavigationOnlyAfterYes() {
        val begun = mutableListOf<GuidanceTarget>()
        val replace = NavigationReplace({ true }) { begun += it }
        val track = GuidanceTarget.FollowTrack("Ahrsteig", emptyList(), GuidanceRules.FOOT)
        rule.setContent { NavigationReplaceDialog(replace) }
        replace.start(track)
        rule.onNodeWithText("Laufende Navigation ersetzen?").assertIsDisplayed()
        inDialog("Weiter navigieren").performClick()
        assertTrue("die alte führt weiter", begun.isEmpty())
        assertAbsent("Laufende Navigation ersetzen?")
        replace.start(track)
        inDialog("Ersetzen").performClick()
        assertEquals(listOf<GuidanceTarget>(track), begun)
    }

    // --- Drehen und Zurück ---

    /** Wie in der App: Der Track kommt nach dem Drehen erst nach dem ersten Bild aus der Datenbank. */
    private fun showLoadingLate(): StateRestorationTester {
        val tester = StateRestorationTester(rule)
        tester.setContent {
            var shown by remember { mutableStateOf<RecordingUi>(RecordingUi.Idle) }
            LaunchedEffect(Unit) { shown = recording }
            state = state.copy(recording = shown)
            Screen()
        }
        return tester
    }

    @Test
    fun foldedStaysFoldedAfterRotating() {
        val tester = showLoadingLate()
        assertAbsent("Stopp")
        tester.emulateSavedInstanceStateRestore()
        assertAbsent("Stopp")
    }

    @Test
    fun openStaysOpenAfterRotating() {
        val tester = showLoadingLate()
        openRecording()
        tester.emulateSavedInstanceStateRestore()
        rule.onNodeWithText("Stopp").assertIsDisplayed()
    }

    /** „Stopp“ in der Benachrichtigung, danach „Weiter aufzeichnen“. */
    @Test
    fun stoppedElsewhereTheNextRecordingStartsFolded() {
        state = state.copy(recording = recording)
        show()
        openRecording()
        rule.onNodeWithText("Stopp").assertIsDisplayed()
        state = state.copy(recording = RecordingUi.Idle)
        assertAbsent("Stopp")
        state = state.copy(recording = recording)
        rule.onNode(hasText("0:12:34") and hasAnyAncestor(hasTestTag(MAP_BAR_TAG))).assertIsDisplayed()
        assertAbsent("Stopp")
    }

    @Test
    fun backFoldsOnlyWhileTheMapIsOnTop() {
        state = state.copy(recording = recording)
        show()
        openRecording()
        rule.runOnIdle { assertTrue(rule.activity.onBackPressedDispatcher.hasEnabledCallbacks()) }
        onTop = false
        rule.runOnIdle { assertTrue("Zurück gehört dem oberen Bildschirm", !rule.activity.onBackPressedDispatcher.hasEnabledCallbacks()) }
        onTop = true
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        assertAbsent("Stopp")
    }
}
