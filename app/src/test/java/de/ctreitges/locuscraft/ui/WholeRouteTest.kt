package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.map.FittedView
import de.ctreitges.locuscraft.map.LineFit
import de.ctreitges.locuscraft.map.WebMercator
import de.ctreitges.locuscraft.routing.OtherRoute
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.components.show
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * P2-ROUTEFIT (Fund F10 der Abnahme): Von der fertigen Route aus „Rundtour“ und „Route hierher“ war oft nur ein Stück zu
 * sehen. Sie kommt einmal ganz ins Bild, frei von Leiste und Knöpfen; beim Planen von Hand bleibt die Karte stehen.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WholeRouteTest {
    @get:Rule
    val rule = createComposeRule()

    private var bench by mutableStateOf(WorkBench())
    private val planner get() = bench.planner
    private val target = WorkBench.PLACE
    private val far = GeoPoint(50.36, 6.99)

    private fun show(font: Float = 1f) = rule.show(font) { bench.Screen(PaddingValues(top = 24.dp, bottom = 20.dp)) }

    private fun tap(text: String) {
        rule.onNodeWithText(text).performClick()
        rule.waitForIdle()
    }

    private fun finish() {
        rule.runOnIdle { bench.finish() }
        rule.waitForIdle()
    }

    /** Was die Karte zuletzt ganz zeigen sollte: Linie und alle Planerpunkte der Route, die gerade zu sehen ist. */
    private fun assertShownWhole(times: Int, why: String) {
        assertEquals(why, times, bench.shownWhole.size)
        assertEquals(why, bench.drawn.route + bench.drawn.marks, bench.shownWhole.last())
    }

    private fun assertNotMoved(why: String) {
        assertTrue("$why: Route fehlt", bench.drawn.route.isNotEmpty())
        assertEquals(why, emptyList<List<GeoPoint>>(), bench.shownWhole)
    }

    private fun routeHere(button: String = "Route hierher") {
        rule.runOnIdle { bench.coords.showFound(target, "Adenau") }
        tap(button)
    }

    private fun findRound(direction: Int = 45) {
        bench.calculator.rounds += sampleRound(WorkBench.HERE, 10_000, direction)
        rule.runOnIdle { bench.works.toRound() }
        rule.runOnIdle { bench.round.search() }
        finish()
    }

    /** Leerer Planer, dann zwei Punkte angetippt; nicht zu [target], sonst wäre „Route hierher“ dorthin schon gerechnet. */
    private fun planByHand() {
        rule.runOnIdle { bench.planRoute() }
        rule.runOnIdle { bench.tapMap(WorkBench.HERE) }
        rule.runOnIdle { bench.tapMap(far) }
        finish()
    }

    // Ziel 1

    @Test
    fun aFinishedRoundIsShownWhole() {
        show()
        findRound()
        assertShownWhole(1, "Rundtour")
    }

    @Test
    fun aRouteToHereIsShownWholeOnceItIsReady() {
        show()
        routeHere()
        assertTrue("rechnet noch", bench.shownWhole.isEmpty())
        finish()
        assertShownWhole(1, "Route hierher")
    }

    /** „Als Start“ an einem Ort, dann „Route hierher“ am nächsten. */
    @Test
    fun aRouteToHereFromAChosenStartIsShownWhole() {
        show()
        rule.runOnIdle { planner.useAsStart(far) }
        routeHere()
        finish()
        assertEquals(listOf(far, target), planner.plan.points)
        assertShownWhole(1, "Start gewählt")
    }

    /** Dieselbe Route noch einmal angefordert: Sie ist schon gerechnet und kommt gleich wieder ganz ins Bild. */
    @Test
    fun askingAgainForTheSameRouteShowsItAgain() {
        show()
        routeHere()
        finish()
        routeHere()
        tap("Neue Route")
        finish()
        assertShownWhole(2, "noch einmal")
    }

    // Ziel 2

    @Test
    fun planningByHandLeavesTheMapAlone() {
        show()
        planByHand()
        assertNotMoved("von Hand")
        // Nach „Route hierher“ geht es von Hand weiter, bevor sie fertig ist.
        routeHere()
        tap("Neue Route")
        rule.runOnIdle { bench.tapMap(far) }
        finish()
        rule.runOnIdle { planner.undo() }
        finish()
        rule.runOnIdle { planner.setProfile(RoutingProfile.BIKE) }
        finish()
        assertNotMoved("weiter von Hand")
    }

    /** Wandern oder Rad gewechselt, solange „Route hierher“ rechnet: Gewartet wird weiter auf dieselbe Route. */
    @Test
    fun changingTheProfileMeanwhileKeepsTheRequest() {
        show()
        routeHere()
        rule.runOnIdle { planner.setProfile(RoutingProfile.BIKE) }
        finish()
        assertShownWhole(1, "Rad")
        rule.runOnIdle { planner.setProfile(RoutingProfile.HIKING) }
        finish()
        assertEquals("danach von Hand", 1, bench.shownWhole.size)
    }

    @Test
    fun turningTheDisplayAfterwardsDoesNotMoveTheMapAgain() {
        show()
        routeHere()
        finish()
        assertShownWhole(1, "vorher")
        rule.runOnIdle { bench = bench.rotated() }
        finish()
        assertNotMoved("nach dem Drehen")
    }

    /** Gedreht, während sie noch rechnet: Gezeigt wurde sie noch nie, also kommt sie danach, und erst wenn die Karte steht. */
    @Test
    fun turningWhileItCalculatesShowsItOnceTheNewMapIsThere() {
        show()
        routeHere()
        rule.runOnIdle { bench = bench.rotated().apply { mapReady = false } }
        finish()
        assertNotMoved("Karte lädt noch")
        rule.runOnIdle { bench.mapReady = true }
        rule.waitForIdle()
        assertShownWhole(1, "Karte steht")
        rule.runOnIdle { bench = bench.rotated() }
        finish()
        assertNotMoved("nur einmal")
    }

    @Test
    fun aNavigationKeepsTheMap() {
        show()
        rule.runOnIdle { bench.navigating = true }
        routeHere("Neues Ziel")
        finish()
        assertNotMoved("während der Navigation")
        rule.runOnIdle { bench.navigating = false }
        rule.waitForIdle()
        assertNotMoved("auch danach nicht")
    }

    /** Beginnt eine Navigation, während „Route hierher“ rechnet, kommt danach nur der Plan wieder. */
    @Test
    fun aNavigationStartedMeanwhileDropsTheRequest() {
        show()
        routeHere()
        rule.runOnIdle { bench.startNavigation() }
        finish()
        rule.runOnIdle { bench.endNavigation() }
        finish()
        assertNotMoved("Plan wieder da")
    }

    @Test
    fun anotherRouteIsShownWholeAgainButUndoIsNot() {
        show()
        planByHand()
        bench.calculator.others += OtherRoute.Found(sampleRoute(planner.plan, 9_000), alternative = 1)
        rule.runOnIdle { planner.otherRoute() }
        finish()
        assertShownWhole(1, "Andere Strecke")
        rule.runOnIdle { planner.undo() }
        finish()
        assertEquals("Rückgängig", 1, bench.shownWhole.size)
    }

    @Test
    fun anotherRoundIsShownWholeAgain() {
        show()
        findRound()
        bench.calculator.rounds += sampleRound(WorkBench.HERE, 11_000, 180)
        rule.runOnIdle { bench.round.another() }
        finish()
        assertShownWhole(2, "Andere Runde")
    }

    // Nacharbeit 1: Wer die Stelle auf der Karte gerade selbst bestimmt, dem fährt sie nicht weg.

    /**
     * [what] wird fertig, während das Fadenkreuz steht („Punkt auf der Karte“, „Verschieben“): Sonst läge danach eine andere
     * Stelle unter dem Kreuz und würde gespeichert. Auch ist das Kreuz weg, springt die Karte nicht nachträglich.
     */
    private fun assertStillUnderTheCross(what: String) {
        val before = bench.shownWhole.size
        rule.runOnIdle { bench.mapPoint.open() }
        finish()
        assertTrue("$what: Kreuz steht", bench.mapPoint.active)
        assertTrue("$what: Route fehlt", bench.drawn.route.isNotEmpty())
        assertEquals("$what: Karte unter dem Kreuz verschoben", before, bench.shownWhole.size)
        rule.runOnIdle { bench.mapPoint.close() }
        rule.waitForIdle()
        assertEquals("$what: Sprung nach dem Kreuz", before, bench.shownWhole.size)
        rule.runOnIdle { bench = bench.rotated() }
        finish()
        assertNotMoved("$what: nach dem Drehen")
    }

    @Test
    fun aRouteToHereDoesNotMoveTheMapUnderTheCross() {
        show()
        routeHere()
        assertStillUnderTheCross("Route hierher")
    }

    @Test
    fun anotherRouteDoesNotMoveTheMapUnderTheCross() {
        show()
        planByHand()
        bench.calculator.others += OtherRoute.Found(sampleRoute(planner.plan, 9_000), alternative = 1)
        rule.runOnIdle { planner.otherRoute() }
        assertStillUnderTheCross("Andere Strecke")
    }

    @Test
    fun aRoundDoesNotMoveTheMapUnderTheCross() {
        show()
        bench.calculator.rounds += sampleRound(WorkBench.HERE, 10_000, 45)
        rule.runOnIdle { bench.works.toRound() }
        rule.runOnIdle { bench.round.search() }
        assertStillUnderTheCross("Rundtour")
    }

    @Test
    fun anotherRoundDoesNotMoveTheMapUnderTheCross() {
        show()
        findRound()
        bench.calculator.rounds += sampleRound(WorkBench.HERE, 11_000, 180)
        rule.runOnIdle { bench.round.another() }
        assertStillUnderTheCross("Andere Runde")
    }

    private fun frames(count: Int) = repeat(count) {
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
    }

    /** Das Kreuz kommt genau in den Bildern, in denen die fertige Route noch auf ihren Platz wartet. */
    @Test
    fun aCrossInTheLastMomentHoldsTheMap() {
        show()
        val waiting = (0..8).count { frames ->
            rule.runOnIdle { bench = WorkBench() }
            routeHere()
            rule.mainClock.autoAdvance = false
            rule.runOnIdle { bench.finish() }
            frames(frames)
            val before = bench.shownWhole.size
            rule.runOnIdle { bench.mapPoint.open() }
            frames(12)
            assertEquals("Kreuz nach $frames Bildern", before, bench.shownWhole.size)
            assertNull("abgehakt", planner.wholeRoute)
            rule.mainClock.autoAdvance = true
            rule.waitForIdle()
            before == 0
        }
        assertTrue("Kreuz vor und nach der Fahrt geprüft: $waiting", waiting in 1..8)
    }

    /** Kreuz schon wieder zu, bevor die Route fertig ist: Dann kommt sie wie sonst ganz ins Bild. */
    @Test
    fun aCrossClosedInTimeDoesNotMatter() {
        show()
        routeHere()
        rule.runOnIdle { bench.mapPoint.open() }
        rule.waitForIdle()
        rule.runOnIdle { bench.mapPoint.close() }
        finish()
        assertShownWhole(1, "Kreuz schon zu")
    }

    /** Nach „Abbrechen“ beim Verschieben steht das Formular des Punkts wieder da, ohne Kreuz. */
    @Test
    fun anOpenPointFormHoldsTheMap() {
        show()
        routeHere()
        rule.runOnIdle { bench.pointForm = true }
        finish()
        rule.runOnIdle { bench.pointForm = false }
        rule.waitForIdle()
        assertNotMoved("Punkt-Formular")
    }

    /** Planerpunkt gewählt, während gerechnet wird: Der nächste Tipp verschiebt ihn, also bleibt die Karte stehen. */
    @Test
    fun aChosenPlannerPointHoldsTheMap() {
        show()
        routeHere()
        rule.runOnIdle { planner.select(1) }
        finish()
        rule.runOnIdle { planner.deselect() }
        rule.waitForIdle()
        assertNotMoved("Route hierher")
        for (choose in listOf(true, false)) {
            bench.calculator.others += OtherRoute.Found(sampleRoute(planner.plan, 9_000), alternative = 1)
            if (!choose) rule.runOnIdle { planner.select(1) } // schon vorher gewählt: Die Route ist der neuere Wunsch
            rule.runOnIdle { planner.otherRoute() }
            if (choose) rule.runOnIdle { planner.select(1) }
            finish()
            assertEquals("Andere Strecke, danach gewählt: $choose", if (choose) 0 else 1, bench.shownWhole.size)
            rule.runOnIdle { planner.deselect() }
        }
    }

    /** Messen und die Rundtour, deren Start man antippt, beenden den Planer: Seine Route kommt nicht mehr dazwischen. */
    @Test
    fun measuringAndChoosingAStartAreLeftAlone() {
        show()
        for (begin in listOf(bench.works::toMeasure, bench.works::toRound)) {
            routeHere()
            rule.runOnIdle { begin() }
            rule.runOnIdle { planner.close() }
            rule.runOnIdle { bench.tapMap(far) }
            finish()
            assertTrue("Arbeit offen", bench.works.otherShown)
            assertEquals(emptyList<List<GeoPoint>>(), bench.shownWhole)
        }
    }

    // Ziel 3

    /** So rechnen die Kartenmotoren mit [LineFit]: MapLibre mit beliebigen Stufen, Mapsforge nur mit ganzen. */
    private enum class Kind(val whole: Boolean, val closest: Double) { MAPLIBRE(false, 16.0), MAPSFORGE(true, 18.0) }

    private fun SemanticsNodeInteraction.px(): Rect {
        val at = getBoundsInRoot()
        return with(rule.density) { Rect(at.left.toPx(), at.top.toPx(), at.right.toPx(), at.bottom.toPx()) }
    }

    private fun checkFree(font: Float) {
        show(font)
        findRound()
        assertFree("Rundtour", 1)
        rule.runOnIdle { planner.close() }
        routeHere()
        finish()
        assertFree("Route hierher", 2)
    }

    /**
     * Die Route liegt im gemeldeten Platz, und der ist überall frei von Nadel, Knöpfen, Leiste und Statusleiste: So hängt
     * das Ergebnis nicht daran, ob gerade diese Route unter einem Knopf vorbeiläuft.
     */
    private fun assertFree(name: String, times: Int) {
        assertShownWhole(times, name)
        val map = rule.onNodeWithTag(MAP_AREA_TAG).px()
        val bar = rule.onNodeWithTag(WORK_LINE_TAG).px()
        val status = with(rule.density) { 24.dp.toPx() }
        val covers = mutableMapOf(
            "Nadel" to rule.onNodeWithTag(NEEDLE_TAG).px(),
            "Folgen" to rule.onNodeWithContentDescription("Mein Standort").px(),
        )
        // Plus und Minus fehlen, wenn wenig Karte frei ist.
        for (zoom in listOf("Karte vergrößern", "Karte verkleinern")) {
            val node = rule.onNodeWithContentDescription(zoom)
            if (runCatching { node.assertExists() }.isSuccess) covers[zoom] = node.px()
        }
        val route = bench.shownWhole.last()
        val area = checkNotNull(bench.wholeArea) { "Platz nicht gemeldet" }
        val free = Rect(map.left + area.left, map.top + area.top, map.left + area.right, map.top + area.bottom)
        assertTrue("$name: Platz $free unter der Statusleiste", free.top >= map.top + status)
        assertTrue("$name: Platz $free unter der Leiste ab ${bar.top}", free.bottom <= bar.top)
        assertTrue("$name: kein Platz $free", free.width > 0 && free.height > 0)
        covers.forEach { (cover, bounds) -> assertTrue("$name: „$cover“ $bounds im Platz $free", !bounds.overlaps(free)) }
        for (kind in Kind.entries) for (bearing in listOf(0.0, 130.0)) {
            val worldPx = if (kind.whole) 256.0 else 512.0 * rule.density.density
            val view = LineFit.view(route, area, map.width.toInt(), map.height.toInt(), bearing, worldPx, 0.0..kind.closest, kind.whole)
            for (at in route.map { onScreen(it, view, map, bearing, worldPx) }) {
                assertTrue("$name, $kind, $bearing°: $at außerhalb von $free", free.inflate(1f).contains(at))
            }
        }
    }

    private fun onScreen(point: GeoPoint, view: FittedView, map: Rect, bearing: Double, worldPx: Double): Offset {
        val world = worldPx * 2.0.pow(view.zoom)
        val east = (WebMercator.x(point.lon) - WebMercator.x(view.center.lon)) * world
        val south = (WebMercator.y(point.lat) - WebMercator.y(view.center.lat)) * world
        val a = Math.toRadians(-bearing)
        return map.center + Offset((east * cos(a) - south * sin(a)).toFloat(), (east * sin(a) + south * cos(a)).toFloat())
    }

    @Test fun nothingCoversTheRouteUprightAt100() = checkFree(1f)

    @Test fun nothingCoversTheRouteUprightAt200() = checkFree(2f)

    @Test @Config(qualifiers = "w923dp-h411dp-land-xxhdpi") fun nothingCoversTheRouteSidewaysAt100() = checkFree(1f)

    @Test @Config(qualifiers = "w923dp-h411dp-land-xxhdpi") fun nothingCoversTheRouteSidewaysAt200() = checkFree(2f)

    /** Das Planfeld steht offen, wenn „Andere Runde“ fertig wird: Frei ist nur die Karte darüber. */
    @Test
    fun anOpenPanelCountsAsCovered() {
        show()
        findRound()
        bench.calculator.rounds += sampleRound(WorkBench.HERE, 11_000, 180)
        rule.runOnIdle { bench.round.another() }
        rule.onNodeWithTag(WORK_LINE_TAG).performClick()
        rule.waitForIdle()
        assertTrue("aufgeklappt", bench.closePanel != null)
        finish()
        assertTrue("noch aufgeklappt", bench.closePanel != null)
        assertFree("aufgeklappt", 2)
        assertNull("abgehakt", planner.wholeRoute)
    }
}
