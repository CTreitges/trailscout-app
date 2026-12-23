package de.ctreitges.locuscraft.ui

import de.ctreitges.locuscraft.area.BrokenRouteNotes
import de.ctreitges.locuscraft.planner.PlanState
import de.ctreitges.locuscraft.planner.Planner
import de.ctreitges.locuscraft.planner.RoundDirection
import de.ctreitges.locuscraft.planner.RoundResult
import de.ctreitges.locuscraft.planner.RoundTrip
import de.ctreitges.locuscraft.planner.RoundWish
import de.ctreitges.locuscraft.planner.RoutePlan
import de.ctreitges.locuscraft.routing.BRouterEngine
import de.ctreitges.locuscraft.routing.OtherRoute
import de.ctreitges.locuscraft.routing.Route
import de.ctreitges.locuscraft.routing.RoutePoint
import de.ctreitges.locuscraft.routing.RouteResult
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.routing.TileFixture
import de.ctreitges.locuscraft.routing.TileName
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

/**
 * Ein Gebiet ist kaputt, und die echte Engine sagt nicht, welches (zu kurz, Kopf, Verzeichnis, Inhalt). Vermerkt und angeboten
 * wird trotzdem genau dieses, auch wenn die Luftlinie es nie berührt: Die Engine öffnet die Nachbardatei schon beim
 * Suchen des nächsten Wegs. Die heile E5_N50 ist echt, wo es Wege braucht (in CI nie übersprungen).
 */
class UnnamedBrokenAreaTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val dir get() = folder.root
    private val engine by lazy { BRouterEngine(dir, File("src/main/assets/brouter/profiles2")) }
    private val calculator by lazy {
        NotingCalculator(
            object : RouteCalculator {
                override fun route(plan: RoutePlan) = engine.route(plan.points, plan.profile, plan.alternative)

                override fun otherRoute(shown: Route, alternative: Int, isCancelled: () -> Boolean) = engine.otherRoute(shown, alternative)

                override fun roundTrip(wish: RoundWish, loaded: Set<String>, isCancelled: () -> Boolean) = RoundTrip(engine).find(wish, loaded = loaded)

                override fun cancel() = Unit
            },
            notes(),
        )
    }

    private fun notes() = BrokenRouteNotes(File(dir, BrokenRouteNotes.FILE_NAME), dir)

    private fun save(name: String, bytes: ByteArray) = File(dir, "$name.rd5").writeBytes(bytes)

    private fun realNorth() {
        val real = System.getenv("LC_SEGMENT_DIR")?.let { File(it, "E5_N50.rd5") }
        val present = real?.isFile == true
        if (System.getenv("CI") != null) assertTrue("CI: Kachel fehlt: $real", present) else assumeTrue("lokal ohne Kachel E5_N50.rd5", present)
        Files.createSymbolicLink(File(dir, "E5_N50.rd5").toPath(), real!!.absoluteFile.toPath())
    }

    private fun forget() = File(dir, BrokenRouteNotes.FILE_NAME).delete()

    /** Die Engine meldet kaputte Daten ohne Namen; vermerkt und angeboten ist genau [area]. */
    private fun assertOnly(area: String, what: String, result: RouteResult, plan: RoutePlan) {
        assertTrue("$what: $result", result is RouteResult.BrokenTiles)
        assertEquals("$what: ohne Namen", null, TileName.fromBrokenMessage((result as RouteResult.BrokenTiles).detail))
        assertEquals("$what: Vermerk", setOf(area), notes().broken())
        assertEquals("$what: Angebot", PlanState.NeedTiles(listOf(area), broken = true), Planner.stateOf(result, plan))
        forget()
    }

    private fun north(lat: Double) = RoutePlan(listOf(GeoPoint(lat, 6.95), GeoPoint(50.10, 6.95)))

    private fun shown(plan: RoutePlan) =
        Route(plan.profile, plan.points, plan.points.map { RoutePoint(it.lat, it.lon, null) }, 9_000, 9_000, 10, emptyList())

    @Test
    fun aRouteAwayFromTheBorderNamesTheNeighbour() {
        realNorth()
        for ((damage, bytes) in TileFixture.unnamed) {
            save("E5_N45", bytes)
            for (lat in listOf(50.004, 50.008, 50.012, 50.02, 50.03)) {
                assertOnly("E5_N45", "Route ab $lat, $damage", calculator.route(north(lat)), north(lat))
            }
        }
    }

    @Test
    fun anotherRouteNamesTheNeighbour() {
        realNorth()
        for ((damage, bytes) in TileFixture.unnamed) {
            save("E5_N45", bytes)
            val result = calculator.otherRoute(shown(north(50.008)), 0) { false }
            assertOnly("E5_N45", "Andere Strecke, $damage", (result as OtherRoute.Failed).result, north(50.008))
        }
    }

    @Test
    fun aRoundTripInAnyDirectionNamesTheNeighbour() {
        realNorth()
        val loaded = setOf("E5_N50", "E5_N45")
        for ((damage, bytes) in TileFixture.unnamed) {
            save("E5_N45", bytes)
            var broken = 0
            val starts = if (damage == "zu kurz") listOf(50.004, 50.01, 50.02, 50.03) else listOf(50.01) // jede Suche rechnet echt
            for (lat in starts) for (direction in RoundDirection.entries + null) {
                val wish = RoundWish(GeoPoint(lat, 6.95), RoutingProfile.HIKING, 10_000, direction)
                val shown = (0 until 360 step 45).toSet()
                for ((what, asked) in listOf("Rundtour" to wish, "Andere Runde" to wish.copy(shown = shown))) {
                    val result = calculator.roundTrip(asked, loaded) { false }
                    if (result is RoundResult.Found) {
                        assertEquals("$what ab $lat, $direction, $damage gelingt", emptySet<String>(), notes().broken())
                    } else {
                        assertOnly("E5_N45", "$what ab $lat, $direction, $damage", (result as RoundResult.Failed).result, RoutePlan(listOf(wish.start)))
                        broken++
                    }
                }
            }
            assertTrue("$damage: nur $broken Rundtouren trafen das kaputte Gebiet", broken >= 12)
        }
    }

    /** Waagrechte und senkrechte Grenze und die Ecke von vier Gebieten: Es zählt immer nur das kaputte. */
    @Test
    fun whereFourAreasMeetOnlyTheBrokenOneCounts() {
        val areas = listOf("E5_N50", "E10_N50", "E5_N45", "E10_N45")
        val near = listOf(-0.008, 0.008)
        for ((damage, bytes) in TileFixture.unnamed) for (area in areas) {
            areas.forEach { save(it, if (it == area) bytes else TileFixture.healthy()) }
            for (lat in near) for (lon in near) {
                val start = GeoPoint(50.0 + lat, 10.0 + lon)
                val plan = RoutePlan(listOf(start, GeoPoint(50.0 + lat * 5, 10.0 + lon * 5)))
                assertOnly(area, "Route ab $start, $area $damage", calculator.route(plan), plan)
                val wish = RoundWish(start, RoutingProfile.HIKING, 10_000, if (lat > 0) RoundDirection.NORTH else RoundDirection.SOUTH)
                val round = calculator.roundTrip(wish, areas.toSet()) { false }
                assertOnly(area, "Rundtour ab $start, $area $damage", (round as RoundResult.Failed).result, RoutePlan(listOf(start)))
            }
        }
    }

    /** „Neu laden“ hilft beim ersten Mal, statt 183 MB für das heile Gebiet zu holen und wieder dasselbe zu melden. */
    @Test
    fun reloadingWhatIsOfferedHelps() {
        realNorth()
        for ((damage, bytes) in TileFixture.unnamed) {
            save("E5_N45", bytes)
            val offered = (Planner.stateOf(calculator.route(north(50.008)), north(50.008)) as PlanState.NeedTiles).tiles
            if ("E5_N45" in offered) save("E5_N45", TileFixture.healthy())
            val again = calculator.route(north(50.008))
            assertTrue("$damage: nach dem Neuladen von $offered: $again", again is RouteResult.Success)
            assertEquals(damage, emptySet<String>(), notes().broken())
        }
    }

    /** Bei langen Strecken sucht die Engine noch 17 km neben der Luftlinie und öffnet dort das kaputte Gebiet. */
    @Test
    fun anAreaFarBesideTheRouteIsFoundAsWell() {
        realNorth()
        for ((damage, bytes) in TileFixture.unnamed) {
            save("E5_N45", bytes)
            for ((lat, lon) in listOf(50.08 to 7.3, 50.15 to 7.6)) {
                val plan = RoutePlan(listOf(GeoPoint(lat, 6.95), GeoPoint(lat, lon)))
                assertOnly("E5_N45", "Route auf $lat nach $lon, $damage", calculator.route(plan), plan)
            }
        }
    }

    /** Ein kaputtes Gebiet, das mit dieser Route nichts zu tun hat, zählt nicht, solange eins in der Nähe kaputt ist. */
    @Test
    fun aBrokenAreaElsewhereIsLeftAlone() {
        save("E5_N50", TileFixture.healthy())
        for (damage in listOf("Kopf", TileFixture.INSIDE)) {
            save("E5_N45", TileFixture.unnamed.getValue(damage))
            save("E10_N45", TileFixture.unnamed.getValue(damage))
            assertOnly("E5_N45", "Route, $damage", calculator.route(north(50.008)), north(50.008))
        }
    }
}
