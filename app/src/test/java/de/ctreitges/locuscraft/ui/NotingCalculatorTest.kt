package de.ctreitges.locuscraft.ui

import de.ctreitges.locuscraft.area.BrokenRouteNotes
import de.ctreitges.locuscraft.planner.PlanError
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
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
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
    private val inside = "checkum error"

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

    /** Nur das allerletzte Stück der Datei ist beschädigt: Öffnen lässt sie sich. */
    private fun damageInside(name: String) = File(dir, "$name.rd5").writeBytes(TileFixture.withContent { it == 25_599 })

    /** Route, „Andere Strecke“ und Rundtour mit einer Engine, die immer [message] meldet; Vermerk und Angebot nennen nur [area]. */
    private fun assertOnly(area: String, message: String, plan: RoutePlan = this.plan) {
        val calculator = broken(message)
        fun check(what: String, offer: List<String>) {
            assertEquals("$what: Angebot bei „$message“", listOf(area), offer)
            assertEquals("$what: Vermerk bei „$message“", setOf(area), noted())
            File(dir, BrokenRouteNotes.FILE_NAME).delete()
        }
        check("Route", offered(calculator.route(plan), plan))
        val another = calculator.otherRoute(route(*plan.points.toTypedArray()), 0) { false }
        check("Andere Strecke", offered((another as OtherRoute.Failed).result, plan))
        val round = calculator.roundTrip(south.copy(start = plan.points.first()), setOf("E5_N50", "E5_N45")) { false }
        check("Rundtour", offered(round))
    }

    @Test
    fun damageInsideTheNeighbourNamesOnlyTheNeighbour() {
        damageInside("E5_N45")
        for (message in listOf(inside, "old, unsupported data-format", unnamed)) assertOnly("E5_N45", message)
    }

    /** Die Route liegt 9 km nördlich der Grenze, die Engine war trotzdem im beschädigten Gebiet. */
    @Test
    fun damageInsideAFarAreaNamesOnlyThatArea() {
        damageInside("E5_N45")
        assertOnly("E5_N45", inside, RoutePlan(listOf(GeoPoint(50.08, 6.95), GeoPoint(50.1, 7.1))))
    }

    /** Eine Datei, die sich gar nicht öffnen lässt, meldet die Engine anders: Die war es nicht. */
    @Test
    fun damageInsideIsNotBlamedOnAnUnreadableFileElsewhere() {
        damageInside("E5_N45")
        File(dir, "E10_N50.rd5").writeBytes(TileFixture.unnamed.getValue("Kopf"))
        assertOnly("E5_N45", inside)
    }

    /**
     * Gebiete, deren Inhalt die App nach [message] liest, in dieser Reihenfolge; vor jedem Stück fragt sie nach einem Abbruch.
     * Nur dann zählt eine offene Datei: Den Griff einer Datei mit kaputtem Kopf lässt BRouter liegen.
     */
    private fun readAfter(message: String, answer: (String) -> NotingCalculator = ::broken): List<String> {
        val open = File("/proc/self/fd")
        assumeTrue("nur unter Linux", open.isDirectory)
        val read = LinkedHashSet<String>()
        var asked = 0
        answer(message).otherRoute(shown, 0) {
            if (Thread.currentThread().stackTrace.any { "TileCheck" in it.className } && asked++ % 1_000 == 0) read += open.listFiles().orEmpty().mapNotNull { runCatching { it.canonicalFile }.getOrNull() }
                .filter { it.parentFile == dir.canonicalFile && it.extension == "rd5" }.map { it.nameWithoutExtension }
            false
        }
        File(dir, BrokenRouteNotes.FILE_NAME).delete()
        return read.toList()
    }

    /** Ein Gebiet ist bis zu 263 MB groß: Gelesen wird nur, was die Antwort noch ändern kann. */
    @Test
    fun onlyFilesThatMatterAreRead() {
        listOf("E5_N50", "E5_N45", "E10_N50").forEach { File(dir, "$it.rd5").writeBytes(TileFixture.withContent { false }) }
        assertEquals("alles heil", listOf("E5_N50", "E5_N45", "E10_N50"), readAfter(inside))
        damageInside("E10_N50")
        assertEquals("Schaden in der Ferne", listOf("E5_N50", "E5_N45", "E10_N50"), readAfter(inside))
        damageInside("E5_N45")
        assertEquals("Schaden in der Nähe", listOf("E5_N50", "E5_N45"), readAfter(inside))
        assertEquals("die Engine nennt das Gebiet", emptyList<String>(), readAfter(named))
        for (other in listOf(RouteResult.Timeout, RouteResult.NoRoute(inside), RouteResult.Cancelled)) {
            assertEquals("$other", emptyList<String>(), readAfter("") { calculator(other) })
        }
        assertEquals("Route gelingt", emptyList<String>(), readAfter("") { calculator(RouteResult.Timeout, other = OtherRoute.Found(shown, 1)) })
        File(dir, "E5_N45.rd5").writeBytes(TileFixture.unnamed.getValue("Kopf"))
        assertEquals("lässt sich nicht öffnen", emptyList<String>(), readAfter(unnamed))
    }

    /** Zwei Gebiete zu je 2 GB: Die ganze Prüfung dauert Sekunden. „Abbrechen“ wartet nicht darauf und vermerkt nichts. */
    @Test
    fun cancellingEndsTheCheckSoon() {
        for (name in listOf("E5_N50", "E5_N45")) TileFixture.saveHuge(File(dir, "$name.rd5").apply { delete() })
        val calculator = broken(inside)
        var stop = false
        val ways = mapOf<String, Pair<() -> RouteResult, () -> Unit>>(
            "Route" to Pair({ calculator.route(plan) }, { calculator.cancel() }),
            "Andere Strecke" to Pair({ (calculator.otherRoute(shown, 0) { stop } as OtherRoute.Failed).result }, { stop = true }),
            "Rundtour" to Pair({ (calculator.roundTrip(south, setOf("E5_N50", "E5_N45")) { stop } as RoundResult.Failed).result }, { stop = true }),
            "Andere Strecke, Engine angehalten" to Pair({ (calculator.otherRoute(shown, 0) { false } as OtherRoute.Failed).result }, { calculator.cancel() }),
        )
        for ((what, way) in ways) {
            stop = false
            val result = AtomicReference<RouteResult>()
            val running = thread { result.set(way.first()) }
            while (running.isAlive && running.stackTrace.none { "TileCheck" in it.className }) Thread.sleep(1)
            Thread.sleep(100)
            assertTrue("$what: prüft noch", running.isAlive)
            val stopped = System.nanoTime()
            way.second()
            running.join(60_000)
            val ms = (System.nanoTime() - stopped) / 1_000_000
            assertTrue("$what: endet erst nach $ms ms", ms < 1_000)
            assertEquals(what, RouteResult.Cancelled, result.get())
            assertEquals("$what: Vermerk", emptySet<String>(), noted())
        }
        damageInside("E5_N45")
        assertEquals("die nächste Rechnung prüft wieder", listOf("E5_N45"), offered(calculator.route(plan)))
    }

    /** Die Engine meldet [message]; bevor die App die Dateien ansieht, geschieht [change]. */
    private fun brokenWhile(message: String, change: () -> Unit) = NotingCalculator(
        object : RouteCalculator by calculator(RouteResult.Cancelled) {
            private fun answer() = RouteResult.BrokenTiles(message).also { change() }

            override fun route(plan: RoutePlan) = answer()

            override fun otherRoute(shown: Route, alternative: Int, isCancelled: () -> Boolean) = OtherRoute.Failed(answer())

            override fun roundTrip(wish: RoundWish, loaded: Set<String>, isCancelled: () -> Boolean) = RoundResult.Failed(answer())
        },
        BrokenRouteNotes(File(dir, BrokenRouteNotes.FILE_NAME), dir),
    )

    /**
     * Vor jeder Rechnung stehen die Dateien wie in [before], während der Rechnung geschieht [change]. Route, „Andere Strecke“
     * und Rundtour vermerken und bieten danach genau [areas] an; ohne Gebiet heißt es nur „ließ sich nicht berechnen“.
     */
    private fun assertAfterChange(what: String, message: String, areas: List<String>, before: () -> Unit, plan: RoutePlan = this.plan, change: () -> Unit) {
        val expected = if (areas.isEmpty()) PlanState.Failed(PlanError.FAILED, message) else PlanState.NeedTiles(areas, broken = true)
        val calculator = brokenWhile(message, change)
        val ways = mapOf<String, () -> RouteResult>(
            "Route" to { calculator.route(plan) },
            "Andere Strecke" to { (calculator.otherRoute(route(*plan.points.toTypedArray()), 0) { false } as OtherRoute.Failed).result },
            "Rundtour" to { (calculator.roundTrip(south.copy(start = plan.points.first()), setOf("E5_N50")) { false } as RoundResult.Failed).result },
        )
        for ((way, run) in ways) {
            tilesAreLoaded()
            before()
            assertEquals("$what, $way: Angebot", expected, Planner.stateOf(run(), plan))
            assertEquals("$what, $way: Vermerk", areas.toSet(), noted())
            File(dir, BrokenRouteNotes.FILE_NAME).delete()
        }
    }

    private val inland = RoutePlan(listOf(GeoPoint(50.15, 6.95), GeoPoint(50.15, 7.3)))

    private fun delete(name: String) = check(File(dir, "$name.rd5").delete())

    private fun reload(name: String) = File(dir, "$name.rd5").writeBytes(TileFixture.healthy() + 1)

    /** Das kaputte Gebiet ist gerade neu geladen oder gelöscht: Die übrigen sind heil, neu laden hülfe nichts. */
    @Test
    fun anAreaChangedDuringTheCalculationIsNotOffered() {
        for (where in listOf(plan, inland)) {
            val damages = mapOf(inside to { damageInside("E5_N45") }, unnamed to { File(dir, "E5_N45.rd5").writeBytes(TileFixture.unnamed.getValue("Kopf")) }, named to {})
            for ((message, damage) in damages) {
                assertAfterChange("„$message“, neu geladen, ab ${where.points.first()}", message, emptyList(), damage, where) { reload("E5_N45") }
                assertAfterChange("„$message“, gelöscht, ab ${where.points.first()}", message, emptyList(), damage, where) { delete("E5_N45") }
            }
        }
    }

    /** Kam ein Gebiet erst während der Rechnung dazu, kann es das kaputte sein. */
    @Test
    fun anAreaThatCameDuringTheCalculationLeavesTheOthersAlone() =
        assertAfterChange("neu dazu", inside, emptyList(), { delete("E5_N45") }) { damageInside("E5_N45") }

    @Test
    fun onlyTheDamagedAreaThatStayedTheSameIsOffered() {
        assertAfterChange("heiles gelöscht", inside, listOf("E5_N45"), { damageInside("E5_N45") }) { delete("E10_N50") }
        assertAfterChange("heiles in der Nähe gelöscht", inside, listOf("E5_N45"), { damageInside("E5_N45") }) { delete("E5_N50") }
        val both = { damageInside("E5_N50"); damageInside("E5_N45") }
        assertAfterChange("eins von zwei kaputten neu", inside, listOf("E5_N50"), both) { reload("E5_N45") }
    }

    /** Die Prüfung selbst dauert Sekunden; auch dabei kann ein Gebiet neu ankommen, vor oder nach seiner eigenen Prüfung. */
    @Test
    fun anAreaChangedDuringTheCheckIsNotOffered() {
        for (damaged in listOf("E5_N50", "E5_N45")) {
            damageInside(damaged)
            val other = if (damaged == "E5_N45") "E5_N50" else "E5_N45"
            File(dir, "$other.rd5").writeBytes(TileFixture.withContent { false })
            var asked = 0
            val result = broken(inside).otherRoute(shown, 0) { // 25.600 Stücke je Datei, das 30.000. liegt in der zweiten
                if (++asked == if (damaged == "E5_N45") 10 else 30_000) reload(damaged)
                false
            }
            assertEquals(damaged, PlanState.Failed(PlanError.FAILED, inside), Planner.stateOf((result as OtherRoute.Failed).result, plan))
            assertEquals("$damaged: Vermerk", emptySet<String>(), noted())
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
