package de.ctreitges.locuscraft.routing

import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Engine-Wrapper mit dem echten BRouter-JAR und den Release-Profilen — reines JUnit ohne Robolectric: läuft der Kern
 * hier, hängt er nicht an Android. Die echte Route (A2) braucht die Kachel E5_N50 in `LC_SEGMENT_DIR` (CI lädt sie);
 * in CI wird der Test nie übersprungen, sondern scheitert, wenn die Kachel fehlt.
 */
class BRouterEngineTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val profileDir = File("src/main/assets/brouter/profiles2")
    private val nuerburg = GeoPoint(50.3434, 6.9524)
    private val hoheAcht = GeoPoint(50.3864, 7.0115)

    private fun realSegmentDir(): File {
        val dir = System.getenv("LC_SEGMENT_DIR")?.let(::File)
        val present = dir != null && File(dir, "E5_N50.rd5").isFile
        if (System.getenv("CI") != null) {
            assertTrue("CI: Kachel E5_N50.rd5 fehlt in LC_SEGMENT_DIR=$dir", present)
        } else {
            assumeTrue("lokal ohne Kachel E5_N50.rd5", present)
        }
        return dir!!
    }

    @Test
    fun realHikingRouteNuerburgToHoheAcht() { // A2
        val engine = BRouterEngine(realSegmentDir(), profileDir)
        val start = System.nanoTime()
        val result = engine.route(listOf(nuerburg, hoheAcht), RoutingProfile.HIKING)
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue("Ergebnis: $result", result is RouteResult.Success)
        val route = (result as RouteResult.Success).route
        // Probe vom 01.12. (RouteServer, gleiche Kachel): 9,6 km, 324 m Anstieg, 414 Punkte, 32 Hinweise
        assertTrue("Länge ${route.lengthM}", route.lengthM in 8_000..12_000)
        assertTrue("Anstieg ${route.ascentM}", route.ascentM in 200..450)
        assertTrue("Dauer ${route.durationS}", route.durationS > 0)
        assertTrue("Hinweise ${route.hints.size}", route.hints.size >= 10)
        assertTrue(route.points.size > 100)
        assertNotNull("Höhe aus der Kachel", route.points.first().elevationM)
        assertTrue(route.hints.all { it.pointIndex in route.points.indices })
        assertTrue(route.hints.any { it.command == TurnCommand.LEFT || it.command == TurnCommand.RIGHT })
        // M2b: Planzeit je Punkt (Restzeit der Navigation) steigt an und endet bei der Gesamtdauer
        val times = route.points.map { it.timeS!! }
        assertEquals(0.0, times.first(), 0.001)
        assertTrue(times.zipWithNext().all { (a, b) -> b >= a })
        assertEquals(route.durationS.toDouble(), times.last(), 1.0)
        // Ausfahrtnummer nur bei Kreisverkehren (diese Route hat keinen)
        assertTrue(route.hints.filter { it.command != TurnCommand.ROUNDABOUT }.all { it.roundaboutExit == null })
        // Linie beginnt und endet nahe an Start und Ziel (BRouter zieht Punkte auf den nächsten Weg)
        assertEquals(nuerburg.lat, route.points.first().lat, 0.005)
        assertEquals(hoheAcht.lon, route.points.last().lon, 0.005)
        println("A2 Route im Unit-Test: ${route.lengthM} m, ${route.hints.size} Hinweise (${route.ascentM} m Anstieg, $ms ms)")
    }

    @Test
    fun realBikeRouteWorksToo() {
        val engine = BRouterEngine(realSegmentDir(), profileDir)
        val result = engine.route(listOf(GeoPoint(50.3838, 6.9339), GeoPoint(50.1975, 6.8306)), RoutingProfile.BIKE)
        assertTrue("Ergebnis: $result", result is RouteResult.Success)
        assertTrue((result as RouteResult.Success).route.lengthM in 30_000..40_000) // Probe: 34,7 km
    }

    @Test
    fun timeoutIsReported() { // Bedrohungsmodell R6
        val engine = BRouterEngine(realSegmentDir(), profileDir, timeoutMs = 1)
        val result = engine.route(listOf(GeoPoint(50.3838, 6.9339), GeoPoint(50.1975, 6.8306)), RoutingProfile.BIKE)
        assertEquals(RouteResult.Timeout, result)
    }

    @Test
    fun cancelStopsRunningRoute() { // Review PR #13: Planer verlassen → Berechnung endet
        val engine = BRouterEngine(realSegmentDir(), profileDir)
        val canceller = Thread {
            val until = System.currentTimeMillis() + 5_000
            while (System.currentTimeMillis() < until) {
                engine.cancel()
                Thread.sleep(1)
            }
        }.apply { start() }
        val result = engine.route(listOf(GeoPoint(50.3838, 6.9339), GeoPoint(50.1975, 6.8306)), RoutingProfile.BIKE)
        canceller.interrupt()
        assertEquals(RouteResult.Cancelled, result)
    }

    @Test
    fun realRoundTripReturnsToStart() {
        val result = BRouterEngine(realSegmentDir(), profileDir).roundTrip(nuerburg, RoutingProfile.HIKING, 2_000, 90)
        assertTrue("Ergebnis: $result", result is RouteResult.Success)
        val points = (result as RouteResult.Success).route.points
        assertEquals(points.first().lat, points.last().lat, 0.00001)
        assertEquals(points.first().lon, points.last().lon, 0.00001)
        assertTrue("führt nach Osten", points.maxOf { it.lon } - nuerburg.lon > nuerburg.lon - points.minOf { it.lon })
    }

    @Test
    fun roundTripTimeLimitIsReported() { // die Engine selbst rechnet Rundkurse ohne Zeitlimit
        val engine = BRouterEngine(realSegmentDir(), profileDir)
        val started = System.nanoTime()
        val result = engine.roundTrip(GeoPoint(50.3838, 6.9339), RoutingProfile.BIKE, 25_000, 180, limitMs = 20)
        assertEquals(RouteResult.Timeout, result)
        assertTrue((System.nanoTime() - started) / 1_000_000 < 5_000)
    }

    @Test
    fun roundTripWithoutDataNamesTheTile() {
        val engine = BRouterEngine(tmp.newFolder("empty"), profileDir)
        assertEquals(RouteResult.MissingTiles(listOf("E5_N50")), engine.roundTrip(nuerburg, RoutingProfile.HIKING, 1_000, 0))
        assertTrue(engine.roundTrip(GeoPoint(Double.NaN, 7.0), RoutingProfile.HIKING, 1_000, 0) is RouteResult.Failed)
    }

    @Test
    fun realOtherRouteCyclesThroughVisiblyDifferentLines() { // B1: „Andere Strecke“
        val engine = BRouterEngine(realSegmentDir(), profileDir)
        val best = (engine.route(listOf(nuerburg, hoheAcht), RoutingProfile.HIKING) as RouteResult.Success).route
        var shown = best
        var alternative = 0
        val seen = mutableListOf(alternative)
        do {
            val other = engine.otherRoute(shown, alternative)
            assertTrue("Ergebnis: $other", other is OtherRoute.Found)
            other as OtherRoute.Found
            assertTrue("Variante ${other.alternative} sieht anders aus", RouteShape.differs(other.route.points, shown.points))
            assertEquals("gleiche Punkte", best.waypoints, other.route.waypoints)
            println("ANDERE STRECKE Variante ${other.alternative}: ${other.route.lengthM} m statt ${best.lengthM} m")
            shown = other.route
            alternative = other.alternative
            seen += alternative
        } while (alternative != 0 && seen.size <= 5)
        assertEquals("am Ende wieder die beste Strecke", best.points, shown.points)
    }

    @Test
    fun realOtherRouteSaysNoneOnShortWay() { // zwei Punkte auf demselben Wegstück
        val engine = BRouterEngine(realSegmentDir(), profileDir)
        val far = (engine.route(listOf(nuerburg, hoheAcht), RoutingProfile.HIKING) as RouteResult.Success).route.points
        val near = far.take(2).map { GeoPoint(it.lat, it.lon) }
        val shown = (engine.route(near, RoutingProfile.HIKING) as RouteResult.Success).route
        assertEquals(OtherRoute.None, engine.otherRoute(shown, 0))
    }

    @Test
    fun otherRouteWithoutDataIsAFailure() {
        val shown = Route(RoutingProfile.HIKING, listOf(nuerburg, hoheAcht), emptyList(), 0, 0, 0, emptyList())
        val result = BRouterEngine(tmp.newFolder("empty"), profileDir).otherRoute(shown, 0)
        assertEquals(OtherRoute.Failed(RouteResult.MissingTiles(listOf("E5_N50"))), result)
    }

    @Test
    fun repeatedShareCountsWaysWalkedTwice() {
        fun p(lat: Double, lon: Double) = RoutePoint(lat, lon, null)
        val a = p(50.0, 7.0); val b = p(50.01, 7.0); val c = p(50.02, 7.0)
        assertEquals(1.0, RouteShape.repeatedShare(listOf(a, b, a)), 0.001)
        assertEquals(0.0, RouteShape.repeatedShare(listOf(a, b, c)), 0.001)
        assertEquals(2.0 / 3, RouteShape.repeatedShare(listOf(a, b, c, b)), 0.001)
        assertEquals(0.0, RouteShape.repeatedShare(emptyList()), 0.0)
    }

    @Test
    fun smallOffsetIsNotAnotherRoute() {
        val line = (0..20).map { RoutePoint(50.0 + it * 0.001, 7.0, null) }
        assertFalse("10 m daneben", RouteShape.differs(line.map { it.copy(lon = 7.00014) }, line))
        assertTrue("70 m daneben", RouteShape.differs(line.map { it.copy(lon = 7.001) }, line))
    }

    @Test
    fun waypointNamesAndCoordinatesLikeServer() {
        val nodes = BRouterEngine.toNodes(listOf(nuerburg, GeoPoint(50.36, 6.98), hoheAcht))
        assertEquals(listOf("from", "via1", "to"), nodes.map { it.name })
        assertEquals(186_952_400, nodes[0].ilon) // (6.9524 + 180) * 1e6
        assertEquals(140_343_400, nodes[0].ilat) // (50.3434 + 90) * 1e6
        assertEquals(listOf("from", "to"), BRouterEngine.toNodes(listOf(nuerburg, hoheAcht)).map { it.name })
    }

    @Test
    fun missingTileIsNamed() {
        val engine = BRouterEngine(tmp.newFolder("empty"), profileDir)
        assertEquals(
            RouteResult.MissingTiles(listOf("E5_N50")),
            engine.route(listOf(nuerburg, hoheAcht), RoutingProfile.HIKING),
        )
    }

    @Test
    fun corruptTileGivesFailureNotCrash() { // Bedrohungsmodell R4
        val dir = tmp.newFolder("corrupt")
        File(dir, "E5_N50.rd5").writeBytes(ByteArray(200_000) { (it * 31 + 7).toByte() })
        val result = BRouterEngine(dir, profileDir).route(listOf(nuerburg, hoheAcht), RoutingProfile.HIKING)
        assertTrue("Ergebnis: $result", result is RouteResult.BrokenTiles)
    }

    @Test
    fun missingProfileGivesFailureNotCrash() {
        val result = BRouterEngine(tmp.newFolder("seg"), tmp.newFolder("noprofiles"))
            .route(listOf(nuerburg, hoheAcht), RoutingProfile.HIKING)
        assertFalse("Ergebnis: $result", result is RouteResult.Success)
    }

    @Test
    fun invalidCoordinatesAreRejectedAsValue() { // Review PR #13: NaN/vertauschte Werte ergaben eine erfundene Kachel
        val engine = BRouterEngine(tmp.newFolder("seg"), profileDir)
        listOf(GeoPoint(Double.NaN, 7.0), GeoPoint(200.0, 7.0), GeoPoint(50.0, -181.0), GeoPoint(50.0, Double.POSITIVE_INFINITY))
            .forEach { bad ->
                val result = engine.route(listOf(nuerburg, bad), RoutingProfile.HIKING)
                assertTrue("$bad → $result", result is RouteResult.Failed)
            }
    }

    @Test(expected = IllegalArgumentException::class)
    fun singlePointIsRejected() {
        BRouterEngine(tmp.newFolder("seg"), profileDir).route(listOf(nuerburg), RoutingProfile.HIKING)
    }

    @Test
    fun engineMessagesAreClassified() {
        assertEquals(RouteResult.MissingTiles(listOf("E5_N45")), BRouterEngine.classify("datafile E5_N45.rd5 not found"))
        assertEquals(RouteResult.Timeout, BRouterEngine.classify("target-island-check timeout after 0 seconds"))
        assertEquals(
            RouteResult.Cancelled,
            BRouterEngine.classify("operation killed by thread-priority-watchdog after 0 seconds"),
        )
        assertTrue(BRouterEngine.classify("from-position not mapped in existing datafile") is RouteResult.NoRoute)
        assertTrue(BRouterEngine.classify("no track found at pass=1") is RouteResult.NoRoute)
        // Abgeschnittenes Wegstück: kein Weg, kein technischer Fehler (Prüfung TF-ROUND)
        listOf("target island detected for section 0", "start island detected for section 2")
            .forEach { assertTrue(it, BRouterEngine.classify(it) is RouteResult.NoRoute) }
        // Kaputte Kachel → eigener Fall „neu laden“ (Checkpoint Teil 1→2); Texte aus PhysicalFile/NodesCache 1.7.10
        listOf(
            "file of size 5000000 too short, should be 183094016",
            "lookup version mismatch (old rd5?) lookups.dat=11 /tmp/E5_N50.rd5=10",
            "top index checksum error",
            "checkum error", // Schreibweise von OsmFile bei beschädigtem Inhalt
            "old, unsupported data-format",
            "error reading datafile E5_N50.rd5: java.io.EOFException",
        ).forEach { assertTrue(it, BRouterEngine.classify(it) is RouteResult.BrokenTiles) }
        // Kachelname, der nicht dem Muster entspricht, wird nicht übernommen (R5)
        assertTrue(BRouterEngine.classify("datafile ../../x.rd5 not found") is RouteResult.Failed)
    }

    @Test
    fun engineCommandsAreMapped() {
        assertEquals(TurnCommand.STRAIGHT, TurnCommand.fromEngine(1))
        assertEquals(TurnCommand.LEFT, TurnCommand.fromEngine(2))
        assertEquals(TurnCommand.SHARP_RIGHT, TurnCommand.fromEngine(7))
        assertEquals(TurnCommand.ROUNDABOUT, TurnCommand.fromEngine(14))
        assertEquals(TurnCommand.END, TurnCommand.fromEngine(100))
        assertEquals(TurnCommand.OTHER, TurnCommand.fromEngine(42))
    }

    @Test
    fun roundaboutExitKeepsNumberInBothDirections() { // Review PR #22: im Uhrzeigersinn liefert BRouter -2
        assertEquals(2, BRouterEngine.roundaboutExit(2))
        assertEquals(2, BRouterEngine.roundaboutExit(-2))
        assertEquals(null, BRouterEngine.roundaboutExit(0))
    }
}
