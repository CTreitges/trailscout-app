package de.ctreitges.locuscraft.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.offline.NearbyKind
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Jeder Weg in den Planer, während gemessen oder eine Rundtour gewählt wird (map-screen.md §2.4): nie zwei Arbeiten
 * zugleich, Rückfrage vor dem Verlust, und die Zurück-Taste trifft die Arbeit, die in der Leiste steht.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h923dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WorkSwitchTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var bench by mutableStateOf(WorkBench())
    private val here = WorkBench.HERE
    private val place = WorkBench.PLACE
    private val a = GeoPoint(50.34, 6.95)
    private val b = GeoPoint(50.35, 6.95)

    private enum class Before { ONE_PLACE, TWO_PLACES, ROUND_CHOOSING, ROUND_SEARCHING }

    /** Weg in den Planer: die Handgriffe und die Punkte, die danach im Plan stehen. */
    private inner class Way(val plan: List<GeoPoint>, val go: () -> Unit)

    private val fromSearch = Way(listOf(here, place)) {
        openSearch()
        tap("Route hierher")
    }
    private val fromNearby = Way(listOf(here, place)) {
        openNearby()
        tapInList("Route hierher")
    }
    /** „Zum Auto“ auf der Parkplatz-Seite. */
    private val toTheCar = Way(listOf(here, place)) {
        bench.parking.open()
        goToTheCar()
    }

    private fun goToTheCar() {
        val car = PointEntity(id = 1, name = "Parkplatz", lat = place.lat, lon = place.lon, symbol = "PARKING", folderId = null, createdAtMillis = 0)
        rule.runOnIdle { routeToCar(car, here, bench.parking, bench.coords, bench.routeFromHere) {} }
    }

    private val targetAsStart = Way(listOf(place)) {
        bench.coords.showFound(place, WorkBench.PLACE_NAME)
        inBar("Als Start")
    }
    private val targetAsGoal = Way(listOf(here, place)) {
        bench.coords.showFound(place, WorkBench.PLACE_NAME)
        inBar("Route hierher")
    }
    private val menu = Way(emptyList()) { bench.planRoute() }
    private val menuWithTarget = Way(listOf(here, place)) {
        bench.coords.showFound(place, WorkBench.PLACE_NAME)
        bench.planRoute()
    }

    private val fromLibrary = Way(listOf(here, place)) { bench.openInPlanner(listOf(here, place)) }

    private fun openSearch() {
        bench.search.openSearch()
        rule.onNode(hasSetTextAction()).performTextReplacement(WorkBench.PLACE_NAME)
        tap("Suchen")
        rule.onAllNodesWithText(WorkBench.PLACE_NAME)[1].performScrollTo().performClick() // [0] ist das Suchfeld
    }

    private fun openNearby() {
        bench.nearby.show(NearbyKind.FOOD)
        tapInList(WorkBench.PLACE_NAME)
    }

    private fun tap(text: String) = rule.onNodeWithText(text).performScrollTo().performClick()
    private fun tapInList(text: String) {
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text))
        rule.onNodeWithText(text).performClick()
    }
    private fun inBar(text: String) = rule.onNode(hasText(text) and hasClickAction() and hasAnyAncestor(hasTestTag(MAP_BAR_TAG))).performClick()
    private fun assertShown(text: String) = rule.onNodeWithText(text, substring = true).assertIsDisplayed()
    private fun assertAbsent(text: String) = rule.onNodeWithText(text, substring = true).assertDoesNotExist()
    private fun back() {
        rule.waitForIdle() // erst dann gehört die Taste dem, was jetzt zu sehen ist
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    private fun show() = rule.setContent { bench.Screen() }

    private fun start(before: Before) {
        bench = WorkBench()
        bench.calculator.rounds += sampleRound(here, 9_400, 0)
        when (before) {
            Before.ONE_PLACE -> {
                bench.works.toMeasure()
                bench.tapMap(a)
            }
            Before.TWO_PLACES -> {
                bench.works.toMeasure()
                listOf(a, b).forEach(bench::tapMap)
            }
            Before.ROUND_CHOOSING -> {
                bench.works.toRound()
                bench.tapMap(a)
            }
            Before.ROUND_SEARCHING -> {
                bench.works.toRound()
                bench.round.search()
            }
        }
        rule.waitForIdle()
    }

    private fun active() = listOfNotNull(
        "Planer".takeIf { bench.planner.active }, "Messen".takeIf { bench.measure.active }, "Rundtour".takeIf { bench.round.active },
    )

    /** Aus jeder Arbeit heraus: höchstens eine Rückfrage, danach nur der Planer, und Zurück lässt seine Strecke stehen. */
    private fun leadsToThePlannerAlone(way: Way) {
        show()
        for (before in Before.entries) {
            start(before)
            way.go()
            if (before == Before.TWO_PLACES) {
                assertEquals("$before: erst fragen", listOf("Messen"), active())
                assertShown("Messen beenden?")
                tapDialog("Messen beenden")
            } else {
                assertAbsent("Messen beenden?")
            }
            assertEquals("$before: nie zwei zugleich", listOf("Planer"), active())
            bench.finish()
            assertEquals("$before: ein spätes Ergebnis ändert daran nichts", listOf("Planer"), active())
            assertEquals("$before: Punkte im Plan", way.plan, bench.planner.plan.points)
            assertEquals("$before: Marken auf der Karte", way.plan, bench.drawn.marks)
            back()
            if (way.plan.isEmpty()) {
                assertEquals("$before: der leere Planer ist zu, nichts taucht wieder auf", emptyList<String>(), active())
                continue
            }
            assertShown("Geplante Route verwerfen?")
            assertEquals("$before: Zurück löscht die Strecke nicht", way.plan, bench.drawn.marks)
            tapDialog("Weiter planen")
            assertEquals("$before", listOf("Planer"), active())
            assertEquals("$before", way.plan, bench.drawn.marks)
        }
    }

    private fun tapDialog(text: String) = rule.onNode(hasText(text) and hasClickAction()).performClick()

    @Test
    fun routeFromTheSearch() = leadsToThePlannerAlone(fromSearch)

    @Test
    fun routeFromNearby() = leadsToThePlannerAlone(fromNearby)

    @Test
    fun routeToTheCar() = leadsToThePlannerAlone(toTheCar)

    @Test
    fun targetAsStart() = leadsToThePlannerAlone(targetAsStart)

    @Test
    fun routeToTheTarget() = leadsToThePlannerAlone(targetAsGoal)

    @Test
    fun planRouteFromTheMenu() = leadsToThePlannerAlone(menu)

    @Test
    fun planRouteFromTheMenuTakesTheTargetAlong() = leadsToThePlannerAlone(menuWithTarget)

    @Test
    fun openingASavedLineFromTheLibrary() = leadsToThePlannerAlone(fromLibrary)

    /** Zurück nach „Route hierher“ an einem Treffer gehört dem Planer, der in der Leiste steht. */
    @Test
    fun backAfterARouteFromAFoundPlaceKeepsTheRoute() {
        show()
        for (way in listOf(fromSearch, fromNearby)) for (before in listOf(Before.ONE_PLACE, Before.ROUND_CHOOSING, Before.ROUND_SEARCHING)) {
            start(before)
            way.go()
            bench.finish()
            back()
            assertEquals("$before: Strecke noch auf der Karte", listOf(here, place), bench.drawn.marks)
            assertShown("Geplante Route verwerfen?")
        }
    }

    /** „Weiter messen“: Treffer bzw. Ziel bleiben offen, das Maß auch; Zurück schließt eins nach dem anderen. */
    @Test
    fun keepMeasuringLosesNothing() {
        show()
        for ((name, way) in listOf("Suche" to fromSearch, "In der Nähe" to fromNearby, "Ziel" to targetAsGoal, "Als Start" to targetAsStart)) {
            start(Before.TWO_PLACES)
            way.go()
            assertShown("Messen beenden?")
            tapDialog("Weiter messen")
            assertEquals(name, listOf("Messen"), active())
            assertEquals(name, listOf(a, b), bench.drawn.marks)
            back()
            assertEquals("$name: Zurück schließt zuerst, was darüber liegt", listOf("Messen"), active())
            assertShown("1,1\u00A0km · Luftlinie")
            back()
            assertEquals(name, emptyList<String>(), active())
        }
    }

    /** Ohne Standort gibt es keinen Plan: Der Treffer steht mit dem Grund da, die Arbeit darunter läuft weiter. */
    @Test
    fun foundPlaceWithoutLocationKeepsTheWork() {
        show()
        for ((name, way) in listOf("Suche" to fromSearch, "In der Nähe" to fromNearby)) for (before in Before.entries) {
            start(before)
            val work = active()
            val marks = bench.drawn.marks
            goWithoutLocation(way)
            assertAbsent("Messen beenden?")
            assertEquals("$name, $before", work, active())
            assertTrue("$name, $before: Hinweis", bench.coords.notice == CoordinateNotice.NO_START)
            back()
            assertEquals("$name, $before: Zurück schließt nur das Ziel", work, active())
            assertEquals("$name, $before", marks, bench.drawn.marks)
        }
    }

    private val found get() = listOf("Suche" to fromSearch, "In der Nähe" to fromNearby)

    private fun startWithPlan(vararg points: GeoPoint, putAway: Boolean = false) {
        bench = WorkBench()
        bench.planner.load(points.toList(), RoutingProfile.HIKING)
        if (putAway) bench.planner.suspendForNavigation()
        bench.finish()
        rule.waitForIdle()
    }

    /** Der Standort geht verloren, während der Treffer offen ist. */
    private fun goWithoutLocation(way: Way) {
        if (way === fromSearch) openSearch() else openNearby()
        bench.here = null
        routeHere(way)
    }

    private fun routeHere(way: Way) = if (way === fromSearch) tap("Route hierher") else tapInList("Route hierher")

    /** Prüfer TF-FIND: „Route hierher“ ersetzte bei offenem Plan still das letzte Ziel und begann am alten Start. */
    @Test
    fun foundPlaceAsksBeforeReplacingAPlanAndThenStartsHere() {
        show()
        for ((name, way) in found) for (putAway in listOf(false, true)) {
            startWithPlan(a, b, putAway = putAway)
            way.go()
            assertEquals("$name, weggelegt $putAway: erst fragen", listOf(a, b), bench.planner.plan.points)
            assertShown("Neue Route planen?")
            tapDialog("Alte behalten")
            assertEquals("$name: alter Plan unverändert", listOf(a, b), bench.planner.plan.points)
            assertTrue("$name: Treffer bleibt offen", bench.search.open || bench.nearby.isOpen)
            routeHere(way)
            tapDialog("Neue Route")
            assertEquals("$name: ab dem Standort", way.plan, bench.planner.plan.points)
            assertEquals(name, listOf("Planer"), active())
            assertTrue("$name: Suche zu", !bench.search.open && !bench.nearby.isOpen)
            rule.runOnIdle { bench.planner.undo() }
            assertEquals("$name: Rückgängig holt den alten Plan", listOf(a, b), bench.planner.plan.points)
        }
    }

    /** „Zum Auto“: Seite und markiertes Ziel gehen erst mit der neuen Route zu. */
    @Test
    fun theCarAsksBeforeReplacingAPlanAndThenClosesItsPage() {
        show()
        startWithPlan(a, b)
        bench.parking.open()
        bench.coords.showFound(a, "Ziel")
        goToTheCar()
        tapDialog("Alte behalten")
        assertEquals(listOf(a, b), bench.planner.plan.points)
        assertTrue("Seite bleibt", bench.parking.isOpen)
        assertEquals("Ziel bleibt", a, bench.coords.target)
        goToTheCar()
        tapDialog("Neue Route")
        assertEquals(listOf(here, place), bench.planner.plan.points)
        assertTrue("Seite zu", !bench.parking.isOpen)
        assertEquals("altes Ziel liegt nicht über der Route", null, bench.coords.target)
    }

    /** Ohne Standort: Ein fertiger Plan bleibt, wie er ist; nur einem einzelnen Start fehlt das Ziel. */
    @Test
    fun foundPlaceWithoutLocationOnlyCompletesALoneStart() {
        show()
        for ((name, way) in found) {
            startWithPlan(a, b)
            goWithoutLocation(way)
            assertEquals("$name: Ziel nicht still ersetzt", listOf(a, b), bench.planner.plan.points)
            assertEquals(name, place, bench.coords.target)
            assertTrue("$name: Hinweis", bench.coords.notice == CoordinateNotice.NO_START)
            startWithPlan(a)
            goWithoutLocation(way)
            assertEquals("$name: einzelner Start", listOf(a, place), bench.planner.plan.points)
        }
    }

    /** Beim Messen mit weggelegtem Plan fragt nur eine der beiden Rückfragen. */
    @Test
    fun measuringOverAPlanPutAwayAsksOnlyOnce() {
        show()
        for ((name, way) in found) {
            startWithPlan(a, b, putAway = true)
            bench.works.toMeasure()
            listOf(a, b).forEach(bench::tapMap)
            rule.waitForIdle()
            way.go()
            assertAbsent("Neue Route planen?")
            tapDialog("Messen beenden")
            assertAbsent("Neue Route planen?")
            assertEquals(name, listOf("Planer"), active())
            assertEquals(name, way.plan, bench.planner.plan.points)
            rule.runOnIdle { bench.planner.undo() }
            assertEquals("$name: Rückgängig holt den alten Plan", listOf(a, b), bench.planner.plan.points)
        }
    }

    /** „Route hierher“ in der Ziel-Leiste ohne Standort: Hinweis, und die offene Arbeit bleibt, wie sie ist (wie am Treffer). */
    @Test
    fun targetAsGoalWithoutLocationEndsNothing() {
        show()
        for (before in Before.entries) {
            start(before)
            val work = active()
            val marks = bench.drawn.marks
            bench.here = null
            targetAsGoal.go()
            rule.waitForIdle()
            assertEquals("$before", work, active())
            assertEquals("$before", marks, bench.drawn.marks)
            assertEquals("$before: Ziel bleibt", place, bench.coords.target)
            assertTrue("$before: Hinweis", bench.coords.notice == CoordinateNotice.NO_START)
        }
    }

    /** Ohne Standort über Ziel-Leiste und Menü: nie zwei zugleich; „Als Start“ braucht keinen Standort. */
    @Test
    fun targetAndMenuWithoutLocationNeverRunTwoAtOnce() {
        show()
        for (way in listOf(targetAsStart, menu, menuWithTarget)) for (before in Before.entries) {
            start(before)
            bench.here = null
            way.go()
            if (before == Before.TWO_PLACES) tapDialog("Messen beenden")
            bench.finish()
            assertEquals("$before", listOf("Planer"), active())
            if (way === menuWithTarget) assertEquals("$before: das Ziel wartet auf einen Start", place, bench.coords.held)
            assertEquals("$before", if (way === targetAsStart) way.plan else emptyList(), bench.drawn.marks)
        }
    }

    /** „Punkt auf der Karte“ legt sich davor: Tippen und Zurück gehören dem Fadenkreuz, die Arbeit darunter bleibt. */
    @Test
    fun crosshairOverTheWorkLosesNothing() {
        show()
        for (before in Before.entries) {
            start(before)
            val work = active()
            val marks = bench.drawn.marks
            bench.mapPoint.open()
            assertShown("Schieb die Karte, bis das Kreuz richtig steht.")
            bench.tapMap(place)
            assertEquals("$before: Tippen setzt keine Stelle", marks, bench.drawn.marks)
            back()
            assertFalse("$before: Zurück schließt das Fadenkreuz", bench.mapPoint.active)
            assertEquals("$before", work, active())
            assertEquals("$before", marks, bench.drawn.marks)
        }
    }

    @Test
    fun startingAWorkEndsTheCrosshair() {
        show()
        val starts = listOf<Pair<String, () -> Unit>>(
            "Rundtour" to { bench.works.toRound() }, "Messen" to { bench.works.toMeasure() }, "Planer" to { bench.planRoute() },
        )
        for ((name, start) in starts) {
            bench = WorkBench()
            bench.mapPoint.open()
            start()
            assertFalse("$name: das Fadenkreuz läge darüber", bench.mapPoint.active)
            assertEquals(listOf(name), active())
            assertAbsent("Schieb die Karte, bis das Kreuz richtig steht.")
        }
    }

    @Test
    fun longPressSetsNoPointDuringAWork() {
        show()
        for (before in Before.entries) {
            start(before)
            bench.longPress(place)
            assertFalse("$before: die Arbeit behält das Tippen", bench.mapPoint.active)
            assertEquals("$before", emptyList<GeoPoint>(), bench.placed)
        }
        bench = WorkBench()
        bench.longPress(place)
        assertShown("Schieb die Karte, bis das Kreuz richtig steht.")
        assertEquals("ohne Arbeit steht das Kreuz an der Stelle", place, bench.mapPoint.spotNow())
        assertEquals("gesetzt ist noch nichts", emptyList<GeoPoint>(), bench.placed)
    }

    /** Beim Messen und bei der Rundtour selbst: Zurück trifft genau sie, eine Suche hält es nur an. */
    @Test
    fun backEndsTheShownWork() {
        show()
        for (before in Before.entries) {
            start(before)
            back()
            if (before == Before.ROUND_SEARCHING) {
                assertEquals("die Auswahl bleibt", listOf("Rundtour"), active())
                assertFalse(bench.round.state == RoundState.Searching)
                back()
            }
            assertEquals("$before", emptyList<String>(), active())
            assertEquals("$before", emptyList<GeoPoint>(), bench.drawn.marks)
        }
    }
}
