package de.ctreitges.locuscraft.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.recording.LiveValues
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Strecke messen in der Leiste (map-screen.md §2.3, §2.4): Entfernung, Marken, Rückgängig und der Wechsel zum Planen. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h923dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MeasurePanelTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var bench by mutableStateOf(WorkBench())

    // 0,01° Breite sind 1,11 km.
    private val a = GeoPoint(50.34, 6.95)
    private val b = GeoPoint(50.35, 6.95)
    private val c = GeoPoint(50.37, 6.95)

    private fun show(fontScale: Float = 1f) = rule.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) { bench.Screen() }
    }

    private fun showMeasured(vararg points: GeoPoint, fontScale: Float = 1f) {
        bench.works.toMeasure()
        points.forEach(bench::tapMap)
        show(fontScale)
    }

    private val inBar = hasAnyAncestor(hasTestTag(MAP_BAR_TAG))
    private fun place(name: String): SemanticsNodeInteraction =
        rule.onNode(hasClickAction() and inBar and (hasText(name) or hasContentDescription(name)))
    private fun button(name: String) = rule.onNode(hasText(name) and hasClickAction() and !inBar)
    private fun openWork() = rule.onNodeWithTag(WORK_LINE_TAG).performClick()
    private fun assertShown(text: String) = rule.onNodeWithText(text, substring = true).assertIsDisplayed()
    private fun assertAbsent(text: String) = rule.onNodeWithText(text, substring = true).assertDoesNotExist()

    @Test
    fun everyTapIsVisibleAndTheDistanceAddsUp() {
        showMeasured()
        assertShown("Tippe die erste Stelle auf der Karte an")
        assertShown("Tippen: erste Stelle")
        place("Rückgängig").assertIsNotEnabled()
        bench.tapMap(a)
        assertShown("Jetzt die nächste Stelle antippen")
        assertEquals("schon der erste Tipp ist als Marke zu sehen", listOf(a), bench.drawn.marks)
        bench.tapMap(b)
        assertShown("1,1\u00A0km · Luftlinie")
        bench.tapMap(c)
        assertShown("3,3\u00A0km · Luftlinie")
        assertEquals(listOf(a, b, c), bench.drawn.marks)
        assertEquals("gestrichelt von Stelle zu Stelle", listOf(a to b, b to c), bench.drawn.offRoad.map { it.from to it.to })
    }

    @Test
    fun undoTakesTheLastPlaceBack() {
        showMeasured(a, b, c)
        place("Rückgängig").assertIsEnabled().performClick()
        assertShown("1,1\u00A0km · Luftlinie")
        assertEquals(listOf(a, b), bench.drawn.marks)
        repeat(2) { place("Rückgängig").performClick() }
        assertShown("Tippe die erste Stelle auf der Karte an")
        assertEquals(emptyList<GeoPoint>(), bench.drawn.marks)
    }

    @Test
    fun doneRemovesTheLineWithoutAsking() {
        showMeasured(a, b)
        place("Fertig").performClick()
        assertAbsent("Luftlinie")
        assertAbsent("Messen beenden?")
        assertNull("nichts mehr auf der Karte", bench.drawn.plan)
        assertTrue(bench.drawn.offRoad.isEmpty())
        bench.works.toMeasure()
        assertShown("Tippe die erste Stelle auf der Karte an")
    }

    @Test
    fun measuredPlacesSurviveRotating() {
        showMeasured(a, b)
        bench = bench.rotated()
        assertShown("1,1\u00A0km · Luftlinie")
        assertEquals(listOf(a, b), bench.drawn.marks)
    }

    @Test
    fun tappingTheMapOnlyFoldsWhileTheLineIsOpen() {
        showMeasured(a, b)
        openWork()
        assertShown("Gemessen wird geradeaus")
        rule.runOnUiThread { bench.tapMap(c) }
        assertAbsent("Gemessen wird geradeaus")
        assertShown("1,1\u00A0km · Luftlinie")
    }

    @Test
    fun planningAsksFirstAndReplacesTheMeasuring() {
        showMeasured(a, b)
        bench.works.toPlanner(bench.planner::open)
        assertShown("Messen beenden?")
        button("Weiter messen").performClick()
        assertShown("1,1\u00A0km · Luftlinie")
        assertFalse(bench.planner.active)
        bench.works.toPlanner(bench.planner::open)
        button("Messen beenden").performClick()
        assertShown("Start antippen")
        assertFalse("nie zwei zugleich", bench.measure.active)
        assertEquals("die Messlinie ist weg", emptyList<GeoPoint>(), bench.drawn.marks)
    }

    @Test
    fun singlePlaceIsDroppedWithoutAsking() {
        showMeasured(a)
        bench.works.toRound()
        assertAbsent("Messen beenden?")
        assertShown("10\u00A0km · Wandern")
        assertFalse(bench.measure.active)
    }

    @Test
    fun plannedRouteIsOnlyDroppedAfterAYes() {
        bench.planner.open()
        bench.tapMap(a)
        bench.tapMap(b)
        bench.finish()
        show()
        bench.works.toMeasure()
        button("Weiter planen").performClick()
        assertFalse(bench.measure.active)
        assertEquals(listOf(a, b), bench.planner.plan.points)
        bench.works.toMeasure()
        button("Verwerfen").performClick()
        assertShown("Tippe die erste Stelle auf der Karte an")
        assertFalse("nie zwei zugleich", bench.planner.active)
    }

    /** Ein für die Navigation weggelegter, dann verworfener Plan kommt nach ihr nicht als leerer Planer wieder. */
    @Test
    fun discardedPlanDoesNotReturnAfterTheNavigation() {
        bench.planner.open()
        listOf(a, b).forEach(bench::tapMap)
        bench.planner.suspendForNavigation()
        bench.planner.close()
        bench.planner.resumeAfterNavigation()
        assertFalse(bench.planner.active)
    }

    @Test
    fun recordingStaysOperable() {
        bench.recording = RecordingUi.Active(LiveValues(durationMillis = 754_000, distanceM = 1_200.0), paused = false, waitingForGps = false)
        showMeasured(a, b)
        rule.onNodeWithTag(RUNNING_LINE_TAG).assertIsDisplayed().performClick()
        button("Pause").performClick()
        assertEquals(listOf("Pause"), bench.called)
        assertShown("1,1\u00A0km · Luftlinie")
    }

    @Test
    fun doubleFontKeepsEverythingReachable() {
        showMeasured(a, b, fontScale = 2f)
        assertShown("1,1\u00A0km · Luftlinie")
        listOf("Rückgängig", "Fertig").forEach { place(it).assertIsDisplayed().assertHeightIsAtLeast(48.dp) }
    }
}
