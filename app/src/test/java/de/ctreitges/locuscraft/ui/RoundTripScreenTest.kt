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
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sun.net.httpserver.HttpServer
import de.ctreitges.locuscraft.planner.RoundDirection
import de.ctreitges.locuscraft.planner.RoundResult
import de.ctreitges.locuscraft.planner.RoundWish
import de.ctreitges.locuscraft.planner.RoutePlan
import de.ctreitges.locuscraft.recording.LiveValues
import de.ctreitges.locuscraft.routing.OtherRoute
import de.ctreitges.locuscraft.routing.RouteResult
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.routing.files.TileDownloader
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
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI

/**
 * Rundtour und „Andere Strecke“ in der Leiste (map-screen.md §2.3): Wunsch, Suche, Abbruch, was fehlt, und dass eine
 * gescheiterte oder abgebrochene Suche die gezeigte Strecke nie verliert.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h923dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RoundTripScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var bench by mutableStateOf(WorkBench())
    private val fake get() = bench.calculator
    private val here = WorkBench.HERE
    private val spot = GeoPoint(50.36, 6.98)
    private val goal = GeoPoint(50.352, 6.97)
    private val between = GeoPoint(50.348, 6.962)

    private fun show(fontScale: Float = 1f) = rule.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) { bench.Screen() }
    }

    private fun showRound(fontScale: Float = 1f) {
        bench.works.toRound()
        show(fontScale)
    }

    /** Eine 9,4 km lange Runde steht im Planer. */
    private fun showFound() {
        fake.rounds += sampleRound(here, 9_400, 0)
        showRound()
        place("Suchen").performClick()
        finish()
        assertShown("9,4\u00A0km")
    }

    /** Eine geplante Strecke von 2 km steht im Planer. */
    private fun showPlanned() {
        bench.planner.open()
        bench.tapMap(here)
        bench.tapMap(goal)
        bench.finish()
        show()
        assertShown("2,0\u00A0km")
    }

    private fun finish() {
        rule.waitForIdle()
        bench.finish()
        rule.waitForIdle()
    }

    private val inBar = hasAnyAncestor(hasTestTag(MAP_BAR_TAG))
    private fun place(name: String): SemanticsNodeInteraction =
        rule.onNode(hasClickAction() and inBar and (hasText(name) or hasContentDescription(name)))
    private fun button(name: String) = rule.onNode(hasText(name) and hasClickAction() and !inBar)
    private fun openWork() = rule.onNodeWithTag(WORK_LINE_TAG).performClick()
    private fun assertShown(text: String) = rule.onNodeWithText(text, substring = true).assertIsDisplayed()
    private fun assertAbsent(text: String) = rule.onNodeWithText(text, substring = true).assertDoesNotExist()

    // --- Wunsch ---

    @Test
    fun wishIsSearchedAndTheRoundBecomesANormalPlan() {
        fake.rounds += sampleRound(here, 14_600, 90)
        showRound()
        assertShown("10\u00A0km · Wandern · Richtung egal")
        assertShown("Start: dein Standort")
        openWork()
        button("15\u00A0km").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        button("Osten").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        assertShown("15\u00A0km · Wandern · nach Osten")
        place("Suchen").performClick()
        finish()
        assertEquals(listOf(RoundWish(here, RoutingProfile.HIKING, 15_000, RoundDirection.EAST)), fake.wishes)
        assertShown("14,6\u00A0km")
        place("Starten").assertIsEnabled()
        assertFalse("die Rundtour ist in den Planer übergegangen", bench.round.active)
        assertEquals("Start und Ziel sind dieselbe Stelle", here, bench.planner.plan.points.last())
        assertEquals("die Runde ist gezeichnet", listOf(here, here), bench.drawn.route.let { listOf(it.first(), it.last()) })
    }

    /** Die Trefferhöhe darf nicht an der Schrift hängen: bei der kleinsten Systemschrift ist der Text am niedrigsten. */
    @Test
    fun choicesStayTallEnoughWithSmallFont() {
        showRound(fontScale = 0.85f)
        openWork()
        listOf("Wandern", "Rad", "5\u00A0km", "15\u00A0km", "Egal", "Osten").forEach {
            button(it).performScrollTo().assertHeightIsAtLeast(48.dp)
        }
    }

    @Test
    fun cyclingOffersItsOwnLengths() {
        showRound()
        openWork()
        button("Rad").performScrollTo().performClick()
        assertShown("30\u00A0km · Rad · Richtung egal")
        listOf("15\u00A0km", "50\u00A0km").forEach { button(it).performScrollTo().assertIsDisplayed() }
        button("5\u00A0km").assertDoesNotExist()
        button("Wandern").performScrollTo().performClick()
        assertShown("10\u00A0km · Wandern")
    }

    @Test
    fun tappingTheMapSetsTheStartAndTheOwnPlaceBringsItBack() {
        fake.rounds += RoundResult.NoFit
        showRound()
        assertShown("Tippen: Start")
        bench.tapMap(spot)
        assertShown("Start: Stelle auf der Karte")
        assertEquals("der Start ist auf der Karte zu sehen", listOf(spot), bench.drawn.marks)
        place("Suchen").performClick()
        finish()
        assertEquals(spot, fake.wishes.single().start)
        openWork()
        button("Mein Standort als Start").performScrollTo().performClick()
        assertShown("Start: dein Standort")
        assertEquals(emptyList<GeoPoint>(), bench.drawn.marks)
    }

    @Test
    fun tappingTheMapOnlyFoldsWhileSomethingIsOpen() {
        showRound()
        openWork()
        rule.waitForIdle()
        rule.runOnUiThread { bench.tapMap(spot) }
        rule.waitForIdle()
        assertAbsent("Woanders starten?")
        assertNull("kein Start gesetzt", bench.round.mapStart)
    }

    @Test
    fun unknownPlaceIsExplainedAndTheMapHelps() {
        bench.here = null
        showRound()
        place("Suchen").performClick()
        assertShown("Dein Standort ist noch nicht bekannt.")
        assertTrue("ohne Start wird nicht gesucht", fake.wishes.isEmpty())
        bench.tapMap(spot)
        assertAbsent("Dein Standort ist noch nicht bekannt.")
        assertShown("Start: Stelle auf der Karte")
    }

    // --- Suche, Abbruch, Misserfolg ---

    @Test
    fun searchShowsProgressAndCancellingReturnsToTheChoice() {
        fake.rounds += sampleRound(here, 9_400, 0)
        showRound()
        openWork()
        button("20\u00A0km").performScrollTo().performClick()
        openWork()
        rule.waitForIdle()
        place("Suchen").performClick()
        assertShown("Runde wird gesucht …")
        assertAbsent("Tippen: Start")
        bench.tapMap(spot)
        assertNull("während der Suche ändert Tippen nichts", bench.round.mapStart)
        val before = fake.cancels
        place("Abbrechen").performClick()
        assertTrue("die Engine wurde angehalten", fake.cancels > before)
        assertShown("20\u00A0km · Wandern · Richtung egal")
        finish()
        assertFalse("ein spätes Ergebnis öffnet den Planer nicht", bench.planner.active)
        place("Suchen").assertIsEnabled()
    }

    @Test
    fun everyFailureNamesTheReason() {
        showRound()
        listOf(
            RoundResult.NoFit to "Hier gibt es keine Runde mit dieser Strecke.",
            RoundResult.StartTooFar(4_300) to "Der Start ist 4,3\u00A0km vom nächsten Weg entfernt.",
            RoundResult.Failed(RouteResult.Timeout) to "Die Suche dauerte zu lange.",
            RoundResult.Failed(RouteResult.Failed("kaputt")) to "Die Runde ließ sich nicht berechnen.",
        ).forEach { (result, text) ->
            fake.rounds += result
            place("Suchen").performClick()
            finish()
            assertShown(text)
        }
        openWork()
        button("5\u00A0km").performScrollTo().performClick()
        assertAbsent("Die Runde ließ sich nicht berechnen.")
    }

    @Test
    fun missingDataAreLoadedAndTheSearchGoesOn() {
        val body = ByteArray(300_000)
        // Quelle: JDK com.sun.net.httpserver.HttpServer (wie RoutingDataTest).
        val http = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
            createContext("/") { ex ->
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            start()
        }
        try {
            bench = WorkBench(downloader = { dir ->
                TileDownloader(dir, urlFor = { URI("http://127.0.0.1:${http.address.port}/$it.rd5").toURL() })
            })
            fake.rounds += RoundResult.Failed(RouteResult.MissingTiles(listOf("E0_N50")))
            fake.rounds += sampleRound(here, 9_400, 270)
            showRound()
            place("Suchen").performClick()
            finish()
            assertShown("Offline-Routen fehlen")
            place("Laden").performClick()
            finish()
            assertTrue("geladen: ${bench.routing.loaded.keys}", "E0_N50" in bench.routing.loaded)
            assertEquals("nach dem Laden gleich gesucht", 2, fake.wishes.size)
            assertShown("9,4\u00A0km")
        } finally {
            http.stop(0)
        }
    }

    @Test
    fun failedDownloadIsReportedAndCanBeRepeated() {
        fake.rounds += RoundResult.Failed(RouteResult.MissingTiles(listOf("E0_N50")))
        showRound()
        place("Suchen").performClick()
        finish()
        place("Laden").performClick()
        finish()
        assertShown("Server")
        place("Laden").assertIsEnabled()
        assertEquals("ohne Daten wird nicht weitergesucht", 1, fake.wishes.size)
    }

    // --- Andere Runde ---

    @Test
    fun otherRoundReplacesTheShownOne() {
        showFound()
        fake.rounds += sampleRound(here, 10_700, 45)
        place("Andere Runde").performClick()
        assertShown("Andere Runde wird gesucht …")
        finish()
        assertShown("10,7\u00A0km")
        assertEquals("die gesehene Runde kommt nicht noch einmal", setOf(0), fake.wishes.last().shown)
        place("Andere Runde").assertIsEnabled()
    }

    @Test
    fun failedOrCancelledOtherRoundKeepsTheShownOne() {
        showFound()
        listOf(
            RoundResult.NoFit to "Keine andere Runde gefunden.",
            RoundResult.Failed(RouteResult.Timeout) to "Die Suche dauerte zu lange.",
            RoundResult.Failed(RouteResult.MissingTiles(listOf("E0_N50"))) to "fehlen Offline-Routen.",
        ).forEach { (result, text) ->
            fake.rounds += result
            place("Andere Runde").performClick()
            finish()
            assertShown(text)
            assertShown("9,4\u00A0km")
        }
        place("Andere Runde").performClick()
        place("Abbrechen").performClick()
        finish()
        assertShown("9,4\u00A0km")
        place("Starten").assertIsEnabled()
        place("Andere Runde").assertIsEnabled()
    }

    @Test
    fun changedRoundOffersUndoInstead() {
        showFound()
        bench.tapMap(between)
        finish()
        place("Andere Runde").assertDoesNotExist()
        place("Rückgängig").assertIsEnabled()
    }

    @Test
    fun otherRoundSurvivesRotating() {
        showFound()
        bench = bench.rotated()
        finish()
        fake.rounds += sampleRound(here, 10_700, 45)
        place("Andere Runde").performClick()
        finish()
        assertShown("10,7\u00A0km")
        assertEquals(setOf(0), fake.wishes.last().shown)
    }

    @Test
    fun wishSurvivesRotating() {
        showRound()
        openWork()
        button("20\u00A0km").performScrollTo().performClick()
        button("Norden").performScrollTo().performClick()
        openWork()
        rule.waitForIdle()
        bench.tapMap(spot)
        bench = bench.rotated()
        assertShown("20\u00A0km · Wandern · nach Norden")
        assertShown("Start: Stelle auf der Karte")
        assertEquals(listOf(spot), bench.drawn.marks)
    }

    /** Planen beendet, während „Andere Runde“ noch rechnet: Die alte Suche taucht im nächsten Plan nicht wieder auf. */
    @Test
    fun abandonedSearchDoesNotReturnInTheNextPlan() {
        showFound()
        place("Andere Runde").performClick()
        bench.planner.close()
        bench.works.toRound()
        fake.rounds += RoundResult.NoFit
        place("Suchen").performClick()
        finish()
        assertShown("Hier gibt es keine Runde mit dieser Strecke.")
        bench.works.toPlanner(bench.planner::open)
        assertAbsent("Andere Runde wird gesucht …")
        assertShown("Start antippen")
        place("Ab hier").assertIsEnabled()
    }

    // --- Andere Strecke ---

    private fun findOther(result: OtherRoute) {
        fake.others += result
        openWork()
        button("Andere Strecke").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
    }

    private val otherRoute = OtherRoute.Found(sampleRoute(RoutePlan(listOf(here, goal)), 3_000), alternative = 1)

    @Test
    fun otherRouteIsShownAndUndoBringsTheFirstBack() {
        showPlanned()
        findOther(otherRoute)
        assertShown("Andere Strecke wird gesucht …")
        finish()
        assertShown("3,0\u00A0km")
        place("Rückgängig").performClick()
        finish()
        assertShown("2,0\u00A0km")
    }

    @Test
    fun missingOrCancelledOtherRouteKeepsTheShownOne() {
        showPlanned()
        listOf(
            OtherRoute.None to "Keine andere Strecke gefunden.",
            OtherRoute.Failed(RouteResult.Timeout) to "Die Suche dauerte zu lange.",
            OtherRoute.Failed(RouteResult.Failed("kaputt")) to "Die andere Strecke ließ sich nicht berechnen.",
        ).forEach { (result, text) ->
            findOther(result)
            finish()
            assertShown(text)
            assertShown("2,0\u00A0km")
        }
        findOther(otherRoute)
        place("Abbrechen").performClick()
        finish()
        assertShown("2,0\u00A0km")
        place("Starten").assertIsEnabled()
    }

    @Test
    fun chosenRouteSurvivesRotatingButNotNewPoints() {
        showPlanned()
        findOther(otherRoute)
        finish()
        bench = bench.rotated()
        finish()
        assertShown("3,0\u00A0km")
        bench.tapMap(between)
        finish()
        assertEquals("neue Punkte: wieder die beste Strecke", 0, fake.planned.last().alternative)
        assertShown("2,0\u00A0km")
    }

    // --- Was läuft, bleibt bedienbar; Wechsel ---

    @Test
    fun recordingStaysOperableDuringTheSearch() {
        bench.recording = RecordingUi.Active(LiveValues(durationMillis = 754_000, distanceM = 1_200.0), paused = false, waitingForGps = false)
        fake.rounds += sampleRound(here, 9_400, 0)
        showRound()
        place("Suchen").performClick()
        rule.onNodeWithTag(RUNNING_LINE_TAG).assertIsDisplayed().performClick()
        button("Pause").performClick()
        assertEquals(listOf("Pause"), bench.called)
        assertEquals(RoundState.Searching, bench.round.state)
    }

    @Test
    fun plannedRouteIsOnlyDroppedAfterAYes() {
        showPlanned()
        bench.works.toRound()
        button("Weiter planen").performClick()
        assertShown("2,0\u00A0km")
        assertFalse(bench.round.active)
        bench.works.toRound()
        button("Verwerfen").performClick()
        assertShown("10\u00A0km · Wandern")
        assertFalse("nie zwei zugleich", bench.planner.active)
    }

    @Test
    fun closingEndsTheRoundTrip() {
        showRound()
        bench.tapMap(spot)
        place("Rundtour beenden").performClick()
        assertFalse(bench.round.active)
        assertNull("der Start ist von der Karte verschwunden", bench.drawn.plan)
        assertAbsent("10\u00A0km · Wandern")
    }

    @Test
    fun doubleFontKeepsEverythingReachable() {
        fake.rounds += sampleRound(here, 9_400, 0)
        showRound(fontScale = 2f)
        listOf("Ändern", "Suchen", "Beenden").forEach { place(it).assertIsDisplayed().assertHeightIsAtLeast(48.dp) }
        openWork()
        button("Nordwesten").performScrollTo().assertIsDisplayed().performClick()
        openWork()
        assertShown("nach Nordwesten")
        place("Suchen").performClick()
        place("Ändern").assertIsNotEnabled()
        place("Abbrechen").assertIsDisplayed()
        finish()
        place("Andere Runde").assertIsDisplayed()
    }
}
