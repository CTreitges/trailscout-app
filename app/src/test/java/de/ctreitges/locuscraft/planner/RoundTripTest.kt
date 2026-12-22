package de.ctreitges.locuscraft.planner

import de.ctreitges.locuscraft.routing.BRouterEngine
import de.ctreitges.locuscraft.routing.OtherRoute
import de.ctreitges.locuscraft.routing.Route
import de.ctreitges.locuscraft.routing.RoutePoint
import de.ctreitges.locuscraft.routing.RouteResult
import de.ctreitges.locuscraft.routing.RouteShape
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.TrackStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Rundtour nach Wunschlänge: Regeln mit nachgestellter Engine, Ergebnis mit echter Kachel E5_N50 (wie
 * `BRouterEngineTest`; in CI nie übersprungen).
 */
class RoundTripTest {
    private val nuerburg = GeoPoint(50.3434, 6.9524)
    private val adenau = GeoPoint(50.3838, 6.9339)

    // --- echte Kachel ---

    private fun realEngine(): BRouterEngine {
        val dir = System.getenv("LC_SEGMENT_DIR")?.let(::File)
        val present = dir != null && File(dir, "E5_N50.rd5").isFile
        if (System.getenv("CI") != null) {
            assertTrue("CI: Kachel E5_N50.rd5 fehlt in LC_SEGMENT_DIR=$dir", present)
        } else {
            assumeTrue("lokal ohne Kachel E5_N50.rd5", present)
        }
        return BRouterEngine(dir!!, File("src/main/assets/brouter/profiles2"))
    }

    /** Sucht die Runde, prüft alles, was der Nutzer davon hat, und gibt mit [print] die Messwerte aus. */
    private fun assertRound(wish: RoundWish, print: Boolean = true): RoundResult.Found {
        val started = System.nanoTime()
        val result = RoundTrip(realEngine()).find(wish)
        val ms = (System.nanoTime() - started) / 1_000_000
        assertTrue("$wish → $result", result is RoundResult.Found)
        val found = result as RoundResult.Found
        val length = found.ready.totalM
        if (print) println(
            String.format(
                Locale.GERMANY,
                "RUNDE %s %d km %s Richtung %d°: %d m (%+.1f %%), doppelt %.1f %%, %d Zwischenpunkte, %d ms",
                wish.profile, wish.lengthM / 1000, wish.direction ?: "egal", found.directionDeg, length,
                100.0 * (length - wish.lengthM) / wish.lengthM, 100 * found.repeatedShare, found.plan.points.size - 2, ms,
            ),
        )
        assertEquals("Länge", wish.lengthM.toDouble(), length.toDouble(), wish.lengthM * 0.2)
        assertTrue("Dauer $ms ms", ms < 30_000)
        assertEquals("Start = Ziel im Plan", wish.start, found.plan.points.first())
        assertEquals("Start = Ziel im Plan", wish.start, found.plan.points.last())
        val line = found.ready.route.points.map { GeoPoint(it.lat, it.lon) }
        assertTrue("Linie schließt sich", TrackStats.distanceMeters(line.first(), line.last()) < 1.0)
        assertTrue("Zwischenpunkte", found.plan.points.size - 2 in 1..8)
        assertEquals(wish.profile, found.plan.profile)
        assertTrue("doppelt ${found.repeatedShare}", found.repeatedShare <= 0.25)
        return found
    }

    @Test fun realRound5KmOnFoot() { assertRound(RoundWish(nuerburg, RoutingProfile.HIKING, 5_000)) }

    @Test fun realRound10KmOnFoot() { assertRound(RoundWish(nuerburg, RoutingProfile.HIKING, 10_000)) }

    @Test fun realRound20KmOnFoot() { assertRound(RoundWish(nuerburg, RoutingProfile.HIKING, 20_000)) }

    @Test fun realRound30KmByBike() { assertRound(RoundWish(nuerburg, RoutingProfile.BIKE, 30_000)) }

    /** Alle Längen und Richtungen der geplanten Oberfläche: Der Nutzer darf jede Kombination tippen. */
    @Test
    fun realRoundsInEveryDirectionAndLength() {
        val wishes = listOf(5_000, 10_000, 15_000, 20_000).map { RoutingProfile.HIKING to it } +
            listOf(15_000, 30_000, 50_000).map { RoutingProfile.BIKE to it }
        var count = 0
        var worstLength = 0.0
        var worstRepeated = 0.0
        for ((profile, length) in wishes) for (direction in RoundDirection.entries) {
            val found = assertRound(RoundWish(nuerburg, profile, length, direction), print = false)
            worstLength = maxOf(worstLength, abs(found.ready.totalM - length) * 100.0 / length)
            worstRepeated = maxOf(worstRepeated, found.repeatedShare * 100)
            count++
            val farthest = found.ready.route.points.map { GeoPoint(it.lat, it.lon) }.maxBy { TrackStats.distanceMeters(nuerburg, it) }
            assertTrue("$direction: weitester Punkt $farthest", offDirection(direction, farthest) <= 100)
        }
        println(String.format(Locale.GERMANY, "RUNDEN %d von 56, größte Abweichung %.1f %%, höchstens doppelt %.1f %%", count, worstLength, worstRepeated))
    }

    @Test
    fun realOtherRoundLooksDifferent() {
        for (direction in listOf(null, RoundDirection.NORTH)) {
            var wish = RoundWish(adenau, RoutingProfile.HIKING, 10_000, direction)
            val rounds = (1..3).map { assertRound(wish).also { wish = wish.another(it) }.ready.route.points }
            rounds.zipWithNext { before, after ->
                assertTrue("$direction: andere Runde sieht anders aus", RouteShape.differs(after, before))
            }
        }
    }

    /** „Andere Strecke“ auch für eine Runde: Start und Ziel liegen auf demselben Punkt. */
    @Test
    fun realRoundHasOtherRoutesToo() {
        val found = assertRound(RoundWish(nuerburg, RoutingProfile.HIKING, 10_000))
        val other = realEngine().otherRoute(found.ready.route, 0)
        assertTrue("$other", other is OtherRoute.Found)
        val points = (other as OtherRoute.Found).route.points
        assertEquals("bleibt eine Runde", points.first().lat to points.first().lon, points.last().lat to points.last().lon)
    }

    /** Der Plan ist ein normaler Plan: Der Planer rechnet ihn neu und zeigt dieselbe Länge, die versprochen war. */
    @Test
    fun realRoundSurvivesRecalculationInThePlanner() {
        val found = assertRound(RoundWish(nuerburg, RoutingProfile.HIKING, 10_000, RoundDirection.EAST))
        val again = realEngine().route(found.plan.points, found.plan.profile)
        assertEquals(found.ready, Planner.stateOf(again, found.plan))
    }

    // --- Befunde der Prüfung TF-ROUND, echte Kachel ---

    /** Kurz für Fehlermeldungen: die Linie selbst sagt nichts. */
    private fun brief(result: RoundResult): String = when (result) {
        is RoundResult.Found -> "Runde ${result.ready.totalM} m, doppelt ${result.repeatedShare}, Luftlinie ${result.ready.offRoadM} m"
        is RoundResult.Failed -> "${result.result}"
        is RoundResult.StartTooFar -> "StartTooFar ${result.gapM} m"
        RoundResult.NoFit -> "NoFit"
    }

    private fun search(lat: Double, lon: Double, lengthM: Int, profile: RoutingProfile = RoutingProfile.HIKING, direction: RoundDirection? = null) =
        RoundTrip(realEngine()).find(RoundWish(GeoPoint(lat, lon), profile, lengthM, direction), loaded = setOf("E5_N50"))

    /** Halbinsel Marken: nur ein Damm führt weg, jede „Runde“ ginge auf demselben Weg zurück (98,5 % doppelt). */
    @Test
    fun realThereAndBackIsNotARound() {
        val result = search(52.4580, 5.1050, 10_000)
        assertTrue(brief(result), result == RoundResult.NoFit || result == RoundResult.Failed(RouteResult.Timeout))
    }

    /** Mitten im IJsselmeer: 4,3 km der „Runde“ wären Luftlinie über Wasser. */
    @Test
    fun realRoundAcrossWaterIsNotOffered() {
        val result = search(52.7500, 5.3500, 5_000)
        assertEquals("StartTooFar 2158 m", brief(result))
    }

    /** Sauerland: Die Engine landet auf einem abgeschnittenen Weg; das ist „keine Runde“, kein technischer Fehler. */
    @Test
    fun realIslandIsNoTechnicalFailure() {
        for (direction in RoundDirection.entries) {
            val result = search(51.3975, 7.8402, 5_000, direction = direction)
            assertTrue("$direction: ${brief(result)}", (result as? RoundResult.Failed)?.result !is RouteResult.Failed)
        }
    }

    /** Am Westrand der Kachel nach Westen: Dort fehlen Routing-Daten, und das kann der Nutzer beheben. */
    @Test
    fun realWesternTileEdgeAsksForTheMissingData() {
        val result = search(50.2500, 5.0050, 5_000, direction = RoundDirection.WEST)
        assertEquals("MissingTiles(tiles=[E0_N50])", brief(result))
    }

    /** Altenahr: nach der letzten Richtung beginnt „Andere Runde“ von vorn, statt bei „keine Runde“ zu bleiben. */
    @Test
    fun realOtherRoundStartsOverInAltenahr() {
        var wish = RoundWish(GeoPoint(50.5170, 6.9900), RoutingProfile.HIKING, 10_000)
        val directions = (1..12).map { i ->
            val result = RoundTrip(realEngine()).find(wish)
            assertTrue("Runde $i: ${brief(result)}", result is RoundResult.Found)
            (result as RoundResult.Found).also { wish = wish.another(it) }.directionDeg
        }
        assertTrue("$directions", directions.toSet().size >= 3)
        assertTrue("nie zweimal dieselbe nacheinander: $directions", directions.zipWithNext().all { (a, b) -> a != b })
    }

    /** Winkel in Grad zwischen gewünschter Richtung und Punkt. */
    private fun offDirection(direction: RoundDirection, p: GeoPoint): Double {
        val east = (p.lon - nuerburg.lon) * cos(Math.toRadians(nuerburg.lat))
        val bearing = Math.toDegrees(atan2(east, p.lat - nuerburg.lat))
        val diff = Math.floorMod((bearing - direction.degrees).roundToInt(), 360)
        return minOf(diff, 360 - diff).toDouble()
    }

    // --- Regeln mit nachgestellter Engine ---

    /** Kreis durch [nuerburg] mit [lengthM] Umfang; [spurM] = Stichweg davor, den man hin und zurück geht. */
    private fun circle(lengthM: Double, spurM: Double = 0.0): List<RoutePoint> {
        val r = lengthM / (2 * PI) / 111_195
        val spur = spurM / 111_195
        val k = cos(Math.toRadians(nuerburg.lat))
        val round = (0..72).map { i ->
            val a = 2 * PI * (i % 72) / 72
            RoutePoint(nuerburg.lat + spur + r - r * cos(a), nuerburg.lon + r * sin(a) / k, null)
        }
        val start = RoutePoint(nuerburg.lat, nuerburg.lon, null)
        return if (spurM > 0) listOf(start) + round + start else round
    }

    private fun success(points: List<RoutePoint>, waypoints: List<GeoPoint>) = RouteResult.Success(
        Route(
            RoutingProfile.HIKING, waypoints, points,
            TrackStats.lengthMeters(points.map { GeoPoint(it.lat, it.lon) }).roundToInt(), 0, 0, emptyList(),
        ),
    )

    private val wish = RoundWish(nuerburg, RoutingProfile.HIKING, 10_000, RoundDirection.NORTH)

    /** Engine, deren Runde [factor]-mal so lang ist wie der Radius. */
    private class Fake(val radii: MutableList<Int> = mutableListOf(), val directions: MutableList<Int> = mutableListOf()) {
        var last: List<RoutePoint> = emptyList()
    }

    private fun roundTrip(fake: Fake, spurM: (Int) -> Double = { 0.0 }, length: (Int) -> Double) = RoundTrip(
        loop = { w, radius, direction, _ ->
            fake.radii += radius
            fake.directions += direction
            fake.last = circle(length(radius), spurM(direction))
            success(fake.last, listOf(w.start))
        },
        route = { plan, _ -> success(fake.last, plan.points) },
    )

    @Test
    fun radiusIsCorrectedUntilLengthFits() {
        val fake = Fake()
        val found = roundTrip(fake) { it * 8.0 }.find(wish) as RoundResult.Found
        assertEquals("erst Länge/5, dann nach der gemessenen Länge", listOf(2_000, 1_250), fake.radii.map { (it / 10.0).roundToInt() * 10 })
        assertEquals(10_000.0, found.ready.totalM.toDouble(), 100.0)
    }

    @Test
    fun noRoundIsReportedInsteadOfAWrongLength() { // Sackgasse: jede Runde ist gleich lang, egal welcher Radius
        val fake = Fake()
        assertEquals(RoundResult.NoFit, roundTrip(fake) { 3_000.0 }.find(wish))
        assertEquals("je Richtung höchstens dreimal nachgestellt", 4 * 5, fake.radii.size)
    }

    @Test
    fun directionWithLessRepeatedWayWins() {
        val fake = Fake()
        val spur = { direction: Int -> if (direction == 0) 2_000.0 else 0.0 }
        val found = roundTrip(fake, spur) { 5.0 * it }.find(wish) as RoundResult.Found
        assertEquals(listOf(0, 20), fake.directions.distinct())
        assertEquals(0.0, found.repeatedShare, 0.001)
    }

    @Test
    fun missingDataAndLakesTryTheNextDirection() {
        val inner = Fake()
        val works = RoundTrip(
            loop = { w, radius, direction, _ ->
                if (direction == 0) RouteResult.NoRoute("See") else success(circle(radius * 5.0).also { inner.last = it }, listOf(w.start))
            },
            route = { plan, _ -> success(inner.last, plan.points) },
        )
        assertTrue(works.find(wish) is RoundResult.Found)
        val missing = RouteResult.MissingTiles(listOf("E5_N50"))
        val nothing = RoundTrip(loop = { _, _, _, _ -> missing }, route = { _, _ -> error("nicht nötig") })
        assertEquals(RoundResult.Failed(missing), nothing.find(wish))
        val lakeThenMissing = RoundTrip(
            loop = { _, _, direction, _ -> if (direction == 0) RouteResult.NoRoute("See") else missing },
            route = { _, _ -> error("nicht nötig") },
        )
        assertEquals("fehlende Daten kann er laden, einen See nicht", RoundResult.Failed(missing), lakeThenMissing.find(wish))
    }

    @Test
    fun cancelStopsBetweenCalculations() {
        val fake = Fake()
        val result = roundTrip(fake) { 3_000.0 }.find(wish, isCancelled = { fake.radii.size >= 1 })
        assertEquals(RoundResult.Failed(RouteResult.Cancelled), result)
        assertEquals(1, fake.radii.size)
    }

    @Test
    fun timeLimitCoversTheWholeSearch() {
        var now = 0L
        val limits = mutableListOf<Long>()
        val slow = RoundTrip(
            loop = { w, _, _, limit -> limits += limit; now += 8_000; success(circle(3_000.0), listOf(w.start)) },
            route = { plan, limit -> limits += limit; now += 8_000; success(circle(3_000.0), plan.points) },
            nowMs = { now },
        )
        assertEquals(RoundResult.Failed(RouteResult.Timeout), slow.find(wish))
        assertEquals(listOf(30_000L, 22_000L, 14_000L, 6_000L), limits)
    }

    @Test
    fun viasAvoidTheRepeatedPart() {
        val line = circle(5_000.0, spurM = 1_000.0)
        val vias = RoundTrip.vias(line)
        assertTrue("${vias.size}", vias.size in 3..RoundTrip.MAX_VIAS)
        val spurEnd = line[1].lat
        assertTrue("$vias", vias.all { it.lat > spurEnd })
        assertEquals("nur hin und zurück: keine Runde", emptyList<GeoPoint>(), RoundTrip.vias(line.take(2) + line.first()))
    }

    @Test
    fun otherRoundNeverRepeatsTheOneJustShown() { // auch wenn die erste Richtung verworfen und die zweite gezeigt wurde
        val fake = Fake()
        val search = roundTrip(fake, { if (it == 0) 2_000.0 else 0.0 }) { 5.0 * it }
        var next = wish
        val shown = (1..4).map { (search.find(next) as RoundResult.Found).also { next = next.another(it) }.directionDeg }
        assertEquals(listOf(20, 340, 35, 325), shown)
    }

    @Test
    fun directionsCoverTheWishWithoutTheShownOnes() {
        assertEquals(listOf(0, 20, 340, 35, 325), RoundTrip.directions(wish))
        val any = wish.copy(direction = null)
        assertEquals(listOf(0, 45, 90, 135, 180, 225, 270, 315), RoundTrip.directions(any))
        assertEquals("gezeigte fallen weg", listOf(90, 135, 180, 225, 270, 315), RoundTrip.directions(any.copy(shown = setOf(0, 45))))
    }

    @Test
    fun mostlyRepeatedWayIsNoRound() { // Länge passt überall, aber 60 % sind Hin- und Rückweg
        val fake = Fake()
        assertEquals("NoFit", brief(roundTrip(fake, { 3_000.0 }) { 4_000.0 }.find(wish)))
    }

    @Test
    fun straightLineToTheNearestWayIsLimitedAndCounted() { // Start im See: 1,5 km bis zum Ufer, hin und zurück
        fun south(meters: Int) = GeoPoint(nuerburg.lat - meters / 111_195.0, nuerburg.lon)
        val line = circle(8_000.0)
        val search = RoundTrip(
            loop = { w, _, _, _ -> success(line, listOf(w.start)) },
            route = { plan, _ -> success(line, plan.points) },
        )
        assertEquals("StartTooFar 1500 m", brief(search.find(wish.copy(start = south(1_500)))))
        val near = search.find(wish.copy(start = south(450))) as RoundResult.Found
        assertEquals("zweimal 450 m von 8,9 km", 900 / 8_900.0, near.repeatedShare, 0.005)
    }

    @Test
    fun missingNeighbourTileIsNamedWhenNothingFits() {
        val edge = wish.copy(start = GeoPoint(50.25, 5.005), direction = RoundDirection.WEST)
        val island = RoundTrip(loop = { _, _, _, _ -> RouteResult.NoRoute("Insel") }, route = { _, _ -> error("nicht nötig") })
        assertEquals(RoundResult.Failed(RouteResult.MissingTiles(listOf("E0_N50"))), island.find(edge, loaded = setOf("E5_N50")))
        assertEquals("alles geladen: wirklich keine Runde", RoundResult.Failed(RouteResult.NoRoute("Insel")), island.find(edge, loaded = setOf("E5_N50", "E0_N50")))
        val east = edge.copy(direction = RoundDirection.EAST)
        assertEquals("nach Osten fehlt nichts", RoundResult.Failed(RouteResult.NoRoute("Insel")), island.find(east, loaded = setOf("E5_N50")))
        val shortRound = circle(1_000.0).map { it.copy(lat = it.lat - nuerburg.lat + edge.start.lat, lon = it.lon - nuerburg.lon + edge.start.lon) }
        val tooShort = RoundTrip(
            loop = { w, _, _, _ -> success(shortRound, listOf(w.start)) },
            route = { plan, _ -> success(shortRound, plan.points) },
        )
        assertEquals("auch nach zu kurzen Runden", RoundResult.Failed(RouteResult.MissingTiles(listOf("E0_N50"))), tooShort.find(edge, loaded = setOf("E5_N50")))
    }

    @Test
    fun missingTileAtTheStartIsNamedWithoutCalculating() {
        val search = RoundTrip(loop = { _, _, _, _ -> error("rechnet") }, route = { _, _ -> error("rechnet") })
        assertEquals(RoundResult.Failed(RouteResult.MissingTiles(listOf("E5_N50"))), search.find(wish, loaded = emptySet()))
    }

    @Test
    fun missingDataIsNotHiddenByAnEarlierFailure() {
        val missing = RouteResult.MissingTiles(listOf("E0_N50"))
        val search = RoundTrip(
            loop = { _, _, direction, _ -> if (direction == 0) RouteResult.Failed("kaputt") else missing },
            route = { _, _ -> error("nicht nötig") },
        )
        assertEquals(RoundResult.Failed(missing), search.find(wish))
    }

    @Test
    fun otherRoundStartsOverWhenSomeDirectionsNeverFit() { // nur 0°, 20° und 340° taugen
        val fake = Fake()
        val search = roundTrip(fake) { radius -> if (fake.directions.last() in listOf(0, 20, 340)) radius * 5.0 else 1_000.0 }
        var next = wish
        val shown = (1..7).map { (search.find(next) as RoundResult.Found).also { next = next.another(it) }.directionDeg }
        assertEquals(listOf(0, 20, 340, 0, 20, 340, 0), shown)
    }

    @Test
    fun otherRoundStartsOverWhenEveryDirectionWasShown() {
        val search = roundTrip(Fake()) { it * 5.0 }
        var next = wish
        val shown = (1..11).map { (search.find(next) as RoundResult.Found).also { next = next.another(it) }.directionDeg }
        assertEquals(listOf(0, 20, 340, 35, 325, 0, 20, 340, 35, 325, 0), shown)
    }

    @Test
    fun onlyOneRoundMeansNoOtherRound() { // ehrlich „keine andere Runde“ statt dieselbe noch einmal
        val fake = Fake()
        val search = roundTrip(fake) { radius -> if (fake.directions.last() == 0) radius * 5.0 else 1_000.0 }
        val first = search.find(wish) as RoundResult.Found
        assertEquals(RoundResult.NoFit, search.find(wish.another(first)))
    }
}
