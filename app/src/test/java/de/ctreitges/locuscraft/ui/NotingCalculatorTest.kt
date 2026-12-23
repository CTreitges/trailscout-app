package de.ctreitges.locuscraft.ui

import de.ctreitges.locuscraft.area.BrokenRouteNotes
import de.ctreitges.locuscraft.planner.PlanState
import de.ctreitges.locuscraft.planner.Planner
import de.ctreitges.locuscraft.planner.RoundDirection
import de.ctreitges.locuscraft.planner.RoundResult
import de.ctreitges.locuscraft.planner.RoundTrip
import de.ctreitges.locuscraft.planner.RoundWish
import de.ctreitges.locuscraft.planner.RoutePlan
import de.ctreitges.locuscraft.routing.OtherRoute
import de.ctreitges.locuscraft.routing.Route
import de.ctreitges.locuscraft.routing.RoutePoint
import de.ctreitges.locuscraft.routing.RouteResult
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.routing.TileFixture
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.cos

/** Welches Gebiet nach einer Rechnung mit kaputten Offline-Routen vermerkt und zum Neuladen angeboten wird. */
class NotingCalculatorTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val dir get() = folder.root

    /** Kurz nördlich der Gebietsgrenze 50,0° N in der Eifel. */
    private val start = GeoPoint(50.01, 6.95)
    private val plan = RoutePlan(listOf(start, GeoPoint(50.02, 7.1)))
    private val south = RoundWish(start, RoutingProfile.HIKING, 10_000, RoundDirection.SOUTH)
    private val shown = route(start, plan.points.last())

    private val named = "lookup version mismatch (old rd5?) lookups.dat=11 E5_N45.rd5=10"
    private val unnamed = "top index checksum error"

    @Before
    fun tilesAreLoaded() = listOf("E5_N50", "E5_N45", "E10_N50").forEach(::load)

    /** Alle Dateien lassen sich öffnen; die nachgestellte Engine meldet trotzdem einen Schaden, also liegt er weiter hinten. */
    private fun load(name: String) = File(dir, "$name.rd5").run { if (isFile) appendText("x") else writeBytes(TileFixture.healthy()) }

    /** Jedes Mal neu gelesen, wie nach einem Neustart der App. */
    private fun noted() = BrokenRouteNotes(File(dir, BrokenRouteNotes.FILE_NAME), dir).broken()

    private fun route(vararg points: GeoPoint) =
        Route(RoutingProfile.HIKING, points.toList(), points.map { RoutePoint(it.lat, it.lon, null) }, 1_000, 900, 10, emptyList())

    /** Die Engine antwortet immer mit [answer]. */
    private fun calculator(answer: RouteResult, round: RoundResult = RoundResult.Failed(answer), other: OtherRoute = OtherRoute.Failed(answer)) =
        NotingCalculator(
            object : RouteCalculator {
                override fun route(plan: RoutePlan) = answer

                override fun otherRoute(shown: Route, alternative: Int, isCancelled: () -> Boolean) = other

                override fun roundTrip(wish: RoundWish, loaded: Set<String>, isCancelled: () -> Boolean) = round

                override fun cancel() = Unit
            },
            BrokenRouteNotes(File(dir, BrokenRouteNotes.FILE_NAME), dir),
        )

    private fun broken(message: String) = calculator(RouteResult.BrokenTiles(message))

    /** Echte Suche nach einer Runde; nur das Gebiet südlich von 50,0° N ist kaputt, und die Engine sagt dazu [message]. */
    private fun searching(message: String) = NotingCalculator(
        object : RouteCalculator by calculator(RouteResult.Cancelled) {
            override fun roundTrip(wish: RoundWish, loaded: Set<String>, isCancelled: () -> Boolean) = RoundTrip(
                loop = { w, radiusM, directionDeg, _ ->
                    val lat = w.start.lat + radiusM / 111_195.0 * cos(Math.toRadians(directionDeg.toDouble()))
                    if (lat < 50.0) RouteResult.BrokenTiles(message) else RouteResult.NoRoute("no track found")
                },
                route = { _, _ -> error("nicht nötig") },
            ).find(wish, loaded = loaded)
        },
        BrokenRouteNotes(File(dir, BrokenRouteNotes.FILE_NAME), dir),
    )

    /** Was die App zum Neuladen anbietet: im Planer für [plan], in der Rundtour für den Start. */
    private fun offered(result: RouteResult, plan: RoutePlan = this.plan) = (Planner.stateOf(result, plan) as PlanState.NeedTiles).also { assertEquals(true, it.broken) }.tiles

    private fun offered(result: RoundResult) = offered((result as RoundResult.Failed).result, RoutePlan(listOf(start)))

    @Test
    fun aRoundTripFromTheBorderNamesTheBrokenNeighbour() {
        val result = searching(named).roundTrip(south, setOf("E5_N50", "E5_N45")) { false }
        assertEquals("Vermerk", setOf("E5_N45"), noted())
        assertEquals("Angebot", listOf("E5_N45"), offered(result))
    }

    @Test
    fun withoutANameEveryLoadedAreaTheRoundCanReachCounts() {
        val result = searching(unnamed).roundTrip(south, setOf("E5_N50", "E5_N45")) { false }
        assertEquals("Vermerk", setOf("E5_N50", "E5_N45"), noted())
        assertEquals("Angebot", listOf("E5_N50", "E5_N45"), offered(result))
    }

    @Test
    fun aMissingNeighbourIsNotOfferedAsBroken() {
        File(dir, "E5_N45.rd5").delete()
        val result = broken(unnamed).roundTrip(south, setOf("E5_N50")) { false }
        assertEquals(setOf("E5_N50"), noted())
        assertEquals(listOf("E5_N50"), offered(result))
    }

    @Test
    fun aDetourThroughABrokenAreaNamesOnlyThatArea() { // Start und Ziel liegen beide in E5_N50
        val result = broken(named).route(plan)
        assertEquals("Vermerk", setOf("E5_N45"), noted())
        assertEquals("Angebot", listOf("E5_N45"), offered(result))
    }

    @Test
    fun anotherRouteNamesTheAreaOfTheDetour() {
        val result = broken(named).otherRoute(shown, 0) { false }
        assertEquals("Vermerk", setOf("E5_N45"), noted())
        assertEquals("Angebot", listOf("E5_N45"), offered((result as OtherRoute.Failed).result))
    }

    @Test
    fun anotherRoundNamesTheAreaOfTheDetour() {
        val result = searching(named).roundTrip(south.copy(shown = setOf(180)), setOf("E5_N50", "E5_N45")) { false }
        assertEquals("Vermerk", setOf("E5_N45"), noted())
        assertEquals("Angebot", listOf("E5_N45"), offered(result))
    }

    @Test
    fun withoutANameTheAreasOfTheRouteCount() {
        val across = RoutePlan(listOf(start, GeoPoint(49.9, 6.95)))
        val result = broken(unnamed).route(across)
        assertEquals(setOf("E5_N50", "E5_N45"), noted())
        assertEquals(listOf("E5_N50", "E5_N45"), offered(result, across))
    }

    /** Die Luftlinie bleibt in E5_N50, aber 7 km um die Punkte sucht die Engine nach Wegen, auch über die Grenze. */
    @Test
    fun withoutANameTheAreasAroundThePointsCount() {
        val result = broken(unnamed).route(plan)
        assertEquals(setOf("E5_N50", "E5_N45"), noted())
        assertEquals(listOf("E5_N50", "E5_N45"), offered(result))
        val inland = RoutePlan(listOf(GeoPoint(50.08, 6.95), GeoPoint(50.1, 7.1)))
        assertEquals("weiter weg von der Grenze", listOf("E5_N50"), offered(broken(unnamed).route(inland), inland))
    }

    @Test
    fun aNameThatIsNotOnThePhoneDoesNotCount() {
        val inland = RoutePlan(listOf(GeoPoint(50.08, 6.95), GeoPoint(50.1, 7.1)))
        for (name in listOf("E0_N45", "E7_N51", "../geheim")) {
            val result = broken("lookup version mismatch (old rd5?) lookups.dat=11 $name.rd5=10").route(inland)
            assertEquals(name, setOf("E5_N50"), noted())
            assertEquals(name, listOf("E5_N50"), offered(result, inland))
        }
    }

    @Test
    fun otherFailuresAreNoNote() {
        val point = "datafile E5_N45.rd5 not found"
        val failures = listOf(
            RouteResult.Cancelled, RouteResult.Timeout, RouteResult.MissingTiles(listOf("E5_N45")), RouteResult.NoRoute("no track found"), RouteResult.Failed(point),
        )
        for (failure in failures) {
            val calculator = calculator(failure)
            assertSame("Route", failure, calculator.route(plan))
            assertEquals("Andere Strecke", OtherRoute.Failed(failure), calculator.otherRoute(shown, 0) { false })
            assertEquals("Rundtour", RoundResult.Failed(failure), calculator.roundTrip(south, setOf("E5_N50")) { false })
            assertEquals("$failure", emptySet<String>(), noted())
        }
        for (round in listOf(RoundResult.NoFit, RoundResult.StartTooFar(900))) {
            assertSame(round, calculator(RouteResult.Timeout, round = round).roundTrip(south, setOf("E5_N50")) { false })
        }
        calculator(RouteResult.Timeout, other = OtherRoute.None).otherRoute(shown, 0) { false }
        assertEquals("keine Runde, keine andere Strecke", emptySet<String>(), noted())
    }

    @Test
    fun otherFailuresKeepAnEarlierNote() {
        broken(named).route(plan)
        calculator(RouteResult.Timeout).route(plan)
        calculator(RouteResult.Cancelled).roundTrip(south, setOf("E5_N50")) { false }
        assertEquals(setOf("E5_N45"), noted())
    }

    @Test
    fun theNoteEndsWithANewFileOrARouteThroughTheArea() {
        broken(named).route(plan)
        calculator(RouteResult.Success(shown)).route(plan)
        assertEquals("die Route blieb in E5_N50", setOf("E5_N45"), noted())
        calculator(RouteResult.Success(route(start, GeoPoint(49.9, 6.95)))).route(plan)
        assertEquals("Route durch das Gebiet", emptySet<String>(), noted())
        broken(named).route(plan)
        load("E5_N45")
        assertEquals("neu geladen", emptySet<String>(), noted())
    }
}
