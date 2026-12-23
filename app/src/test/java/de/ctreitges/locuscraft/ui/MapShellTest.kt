package de.ctreitges.locuscraft.ui

import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.location.FixState
import de.ctreitges.locuscraft.recording.LiveValues
import de.ctreitges.locuscraft.recording.RecordingProblem
import de.ctreitges.locuscraft.ui.components.TsMessage
import de.ctreitges.locuscraft.ui.components.TsMessageKind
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

/** Kartenbildschirm: freie Karte, untere Leiste, Folgen, Meldungen; auch bei 200 % Schrift (map-screen.md §1 und §3). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MapShellTest {
    @get:Rule
    val rule = createComposeRule()

    private val called = mutableListOf<String>()
    private var state by mutableStateOf(
        MapScreenState(hasMap = true, follow = FollowState.OFF),
    )
    private val actions = MapScreenActions(
        onFollow = { called += "Folgen" },
        onMessageClose = { called += "Schließen" },
        onMessageAction = { called += "Knopf der Meldung" },
        onRecord = { called += "Aufzeichnen" },
        onMenu = { called += "Menü" },
        onNeedle = { called += "Kartendrehung" },
        onZoom = { called += "Zoom $it" },
        onQuickPoint = { called += "Punkt hier" },
        onRecordingProblem = { called += it.name },
    )

    private fun showMap(fontScale: Float = 1f, work: BarWork? = null, finishedHeight: Int? = null) = rule.show(fontScale) {
        MapScreen(
            mapView = View(ApplicationProvider.getApplicationContext()),
            state = state,
            actions = actions,
            insets = PaddingValues(top = 40.dp, bottom = 24.dp),
            emptyMap = { FirstRunMap(null, { called += "Karte holen" }, { called += "Karte wählen" }, {}) },
            work = work,
            finishedPanel = finishedHeight?.let { { Box(Modifier.fillMaxWidth().height(it.dp)) { Text("Gespeichert") } } },
            metersPerPixel = { 2.0 },
        )
    }

    private fun button(text: String) = rule.onNode(hasText(text) and hasClickAction())
    private val barRecording = hasClickAction() and hasAnyAncestor(hasTestTag(MAP_BAR_TAG)) and
        SemanticsMatcher("klappt die Aufzeichnung") { it.config.getOrNull(SemanticsActions.OnClick)?.label?.startsWith("Aufzeichnung") == true }
    private fun icon(description: String) = rule.onNodeWithContentDescription(description)
    private val SemanticsNodeInteraction.bounds: DpRect get() = getUnclippedBoundsInRoot()
    private fun stateIs(text: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text)

    private fun recording(paused: Boolean = false, waiting: Boolean = false, problem: RecordingProblem? = null) =
        RecordingUi.Active(LiveValues(durationMillis = 754_000, distanceM = 1_200.0), paused, waiting, problem)

    @Test
    fun everyControlCallsItsOwnHandler() {
        showMap()
        listOf("Aufzeichnen", "Menü", "Punkt hier").forEach { button(it).assertHeightIsAtLeast(64.dp).performClick() }
        icon("Kompassnadel, Kartendrehung ändern").performClick()
        icon("Karte vergrößern").performClick()
        icon("Karte verkleinern").performClick()
        icon("Mein Standort").performClick()
        assertEquals(listOf("Aufzeichnen", "Menü", "Punkt hier", "Kartendrehung", "Zoom 1", "Zoom -1", "Folgen"), called)
    }

    @Test
    fun atRestOnlyFourControlsAndTheSourcesLieOnTheMap() {
        showMap()
        val all = rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().size
        assertEquals("vier und die Quellenangabe auf der Karte, drei in der Leiste", 8, all)
    }

    @Test
    fun mapReachesTheTopAndEndsAtTheBar() {
        showMap()
        val map = rule.onNodeWithTag(MAP_AREA_TAG).bounds
        val bar = rule.onNodeWithTag(MAP_BAR_TAG).bounds
        val screen = rule.onRoot().bounds
        assertEquals(0f, map.top.value, 0.5f)
        assertTrue("Karte $map ragt in die Leiste $bar", map.bottom <= bar.top)
        assertEquals("Leiste endet über der Navigationsleiste", screen.bottom.value - 24f, bar.bottom.value, 0.6f)
        assertTrue("nur ${map.bottom - map.top} Karte", map.bottom - map.top >= 700.dp)
        assertTrue("Nadel unter der Statusleiste", icon("Kompassnadel, Kartendrehung ändern").bounds.top >= 40.dp)
    }

    @Test
    fun menuIsExactlyInTheMiddle() {
        showMap()
        val menu = button("Menü").bounds
        val screen = rule.onRoot().bounds
        assertEquals(screen.right.value / 2, (menu.left.value + menu.right.value) / 2, 1f)
    }

    @Test
    fun barIsFullyReadableAtLargeFont() {
        showMap(fontScale = 2f)
        listOf("Aufzeichnen", "Punkt hier").forEach {
            rule.onNodeWithText(it, useUnmergedTree = true).assertIsDisplayed().assertFullyReadable()
        }
        // „Menü“ ist nur so breit wie sein Text; die Abfrage rechnet mit der ganzen Breite und meldet dann immer Überlauf.
        val results = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText("Menü", useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        val menu = results.single()
        val needs = menu.multiParagraph.maxIntrinsicWidth
        val detail = "„Menü“ braucht $needs, hat ${menu.size}, Absatz ${menu.multiParagraph.width} x ${menu.multiParagraph.height}"
        assertTrue(detail, menu.lineCount == 1 && needs <= menu.size.width && menu.multiParagraph.height <= menu.size.height)
        assertNothingOverlaps()
    }

    @Test
    fun nothingOverlapsAtNormalFont() {
        showMap()
        assertNothingOverlaps()
    }

    private fun assertNothingOverlaps() {
        val parts = listOf("Kompassnadel, Kartendrehung ändern", "Karte vergrößern", "Karte verkleinern", "Mein Standort", "Maßstab: 200 m")
            .associateWith { icon(it).bounds } + mapOf(
            "Quellenangabe" to rule.onNodeWithText("OpenStreetMap", substring = true, useUnmergedTree = true).bounds,
            "Aufzeichnen" to button("Aufzeichnen").bounds,
            "Menü" to button("Menü").bounds,
            "Punkt hier" to button("Punkt hier").bounds,
        )
        val names = parts.keys.toList()
        for (i in names.indices) for (j in i + 1 until names.size) {
            val a = parts.getValue(names[i])
            val b = parts.getValue(names[j])
            val apart = a.right <= b.left || b.right <= a.left || a.bottom <= b.top || b.bottom <= a.top
            assertTrue("${names[i]} $a liegt über ${names[j]} $b", apart)
        }
    }

    @Test
    fun followButtonNamesItsState() {
        showMap()
        val spoken = mapOf(
            FollowState.OFF to "Folgen aus",
            FollowState.FOLLOWING to "Karte folgt",
            FollowState.SEARCHING to "GPS wird gesucht",
        )
        spoken.forEach { (follow, text) ->
            state = state.copy(follow = follow)
            icon("Mein Standort").assert(stateIs(text)).assertHeightIsAtLeast(56.dp).assertWidthIsAtLeast(56.dp)
        }
    }

    @Test
    fun followStateComesFromFollowingAndFix() {
        fun of(following: Boolean, waiting: Boolean, fix: FixState, allowed: Boolean = true) = followState(following, waiting, fix, allowed)
        assertEquals(FollowState.OFF, of(following = false, waiting = false, fix = FixState.FRESH))
        assertEquals(FollowState.FOLLOWING, of(following = true, waiting = false, fix = FixState.FRESH))
        assertEquals(FollowState.SEARCHING, of(following = true, waiting = false, fix = FixState.STALE))
        assertEquals(FollowState.SEARCHING, of(following = false, waiting = true, fix = FixState.NONE))
        assertEquals("ohne Erlaubnis sucht nichts", FollowState.OFF, of(following = false, waiting = true, fix = FixState.NONE, allowed = false))
    }

    @Test
    fun recordingShowsDurationAndFoldsItsPanel() {
        state = state.copy(recording = recording())
        showMap()
        rule.onAllNodesWithText("Aufzeichnen").assertCountEquals(0)
        rule.onNodeWithText("Stopp").assertDoesNotExist()
        rule.onNodeWithText("12:34", substring = true).assertIsDisplayed()
        button("0:12:34").performClick()
        rule.onNodeWithText("Stopp").assertIsDisplayed()
        rule.onNode(barRecording).performClick()
        rule.onNodeWithText("Stopp").assertDoesNotExist()
    }

    @Test
    fun recordingWithoutGpsOrPausedSaysSoInTheBar() {
        state = state.copy(recording = recording(waiting = true))
        showMap(fontScale = 2f)
        rule.onNodeWithText("Warte auf GPS", useUnmergedTree = true).assertIsDisplayed()
        state = state.copy(recording = recording(paused = true))
        rule.onNodeWithText("Pausiert", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun recordingProblemShowsItsRemedyWithoutOpening() {
        state = state.copy(recording = recording())
        showMap()
        state = state.copy(recording = recording(paused = true, problem = RecordingProblem.INTERRUPTED))
        rule.onNodeWithText("Stopp").assertDoesNotExist()
        button("Fortsetzen").assertIsDisplayed().performClick()
        assertEquals(listOf("RESUME"), called)
        rule.onNode(barRecording).performClick()
        rule.onNodeWithText("Stopp").assertIsDisplayed()
        rule.onAllNodesWithText("Fortsetzen").assertCountEquals(1)
    }

    @Test
    fun messageIsVisibleWhilePlanning() {
        showMap(work = sampleWork("Planer"))
        rule.onNodeWithTag(MAP_MESSAGE_TAG).assertDoesNotExist()
        state = state.copy(message = TsMessage(TsMessageKind.SUCCESS, "Punkt gespeichert", "Rückgängig"))
        rule.onNodeWithText("Punkt gespeichert").assertIsDisplayed()
        button("Rückgängig").performClick()
        button("Schließen").performClick()
        assertEquals(listOf("Knopf der Meldung", "Schließen"), called)
    }

    @Test
    fun tallPanelLeavesMapAndBar() {
        showMap(finishedHeight = 2_000)
        val map = rule.onNodeWithTag(MAP_AREA_TAG).bounds
        assertTrue("nur ${map.bottom - map.top - 40.dp} Karte frei", map.bottom - map.top - 40.dp >= 240.dp)
        button("Menü").assertIsDisplayed().performClick()
        assertEquals(listOf("Menü"), called)
    }

    @Test
    fun withoutMapBothWaysToAMapAreButtonsAndTheBarStays() {
        state = state.copy(hasMap = false)
        showMap(fontScale = 2f)
        rule.onNodeWithText("Noch keine Karte").assertExists()
        button("Karte holen").performScrollTo().performClick()
        button("Karte wählen").performScrollTo().performClick()
        button("Menü").performClick()
        assertEquals(listOf("Karte holen", "Karte wählen", "Menü"), called)
    }

    @Test
    fun longHintCoversNoControl() {
        state = state.copy(message = TsMessage(TsMessageKind.INFO, "Damit die Karte dir folgen kann, braucht TrailScout deinen Standort. ".repeat(3), "Weiter"))
        showMap(fontScale = 2f)
        val message = rule.onNodeWithTag(MAP_MESSAGE_TAG).bounds
        assertTrue("Meldung $message lässt der Karte 240 dp", message.top - 40.dp >= 239.5.dp)
        assertTrue("Meldung $message über Maßstab ${icon("Maßstab: 200 m").bounds}, Leiste ${rule.onNodeWithTag(MAP_BAR_TAG).bounds}", message.bottom <= icon("Maßstab: 200 m").bounds.top - 3.dp) // 3 Innenabstand
        listOf("Karte vergrößern", "Karte verkleinern", "Mein Standort").forEach {
            assertTrue("Meldung $message deckt $it", message.right <= icon(it).bounds.left)
        }
    }
}
