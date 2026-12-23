package de.ctreitges.locuscraft.planner

import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.routing.BRouterEngine
import de.ctreitges.locuscraft.routing.Route
import de.ctreitges.locuscraft.routing.RoutePoint
import de.ctreitges.locuscraft.routing.RouteResult
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Planer zwischen Punkten, Kacheln und Engine: fehlende Kacheln, Fehlerfälle, Luftlinie abseits von Wegen, Anzeige. */
class PlannerTest {
    private val adenau = GeoPoint(50.3838, 6.9339)
    private val daun = GeoPoint(50.1975, 6.8306)
    private val bitburg = GeoPoint(49.9670, 6.5270)

    private fun route(waypoints: List<GeoPoint>, line: List<GeoPoint>) = Route(
        profile = RoutingProfile.HIKING,
        waypoints = waypoints,
        points = line.map { RoutePoint(it.lat, it.lon, 400.0) },
        lengthM = 1234,
        durationS = 1800,
        ascentM = 50,
        hints = emptyList(),
    )

    @Test
    fun missingTilesBeforeComputing() {
        val plan = RoutePlan(listOf(adenau, bitburg))
        assertEquals(listOf("E5_N45"), Planner.missingTiles(plan, setOf("E5_N50")))
        assertEquals(listOf("E5_N50", "E5_N45"), Planner.missingTiles(plan, emptySet()))
        assertEquals(emptyList<String>(), Planner.missingTiles(RoutePlan(listOf(adenau, daun)), setOf("E5_N50")))
        assertEquals(emptyList<String>(), Planner.missingTiles(RoutePlan(listOf(bitburg)), emptySet())) // nur Start
    }

    @Test
    fun engineResultsBecomeStates() {
        val plan = RoutePlan(listOf(adenau, bitburg))
        val ok = route(plan.points, plan.points)
        assertTrue(Planner.stateOf(RouteResult.Success(ok), plan) is PlanState.Ready)
        assertEquals(PlanState.NeedTiles(listOf("E5_N45")), Planner.stateOf(RouteResult.MissingTiles(listOf("E5_N45")), plan))
        // kaputte Kacheln: alle Kacheln der Route zum Neuladen
        assertEquals(PlanState.NeedTiles(listOf("E5_N50", "E5_N45"), broken = true), Planner.stateOf(RouteResult.BrokenTiles("too short"), plan))
        val noted = RouteResult.BrokenTiles("too short", listOf("E5_N45"))
        assertEquals("nur die vermerkten", PlanState.NeedTiles(listOf("E5_N45"), broken = true), Planner.stateOf(noted, plan))
        assertEquals(PlanError.TIMEOUT, (Planner.stateOf(RouteResult.Timeout, plan) as PlanState.Failed).error)
        assertEquals(PlanError.NO_ROUTE, (Planner.stateOf(RouteResult.NoRoute("x"), plan) as PlanState.Failed).error)
        assertEquals(PlanError.FAILED, (Planner.stateOf(RouteResult.Failed("x"), plan) as PlanState.Failed).error)
        assertNull("abgebrochen = neuere Berechnung läuft", Planner.stateOf(RouteResult.Cancelled, plan))
    }

    /**
     * Review PR #15 (wichtig): bei kaputten Routing-Daten lud der Knopf immer nur die erste Kachel neu — war die zweite
     * kaputt, ging die Route nie. Jetzt lädt er alle Kacheln der Route nacheinander, bei fehlenden alle fehlenden.
     */
    @Test
    fun loadButtonLoadsEveryNeededTile() {
        val broken = PlanState.NeedTiles(listOf("E5_N50", "E10_N50"), broken = true)
        assertEquals(listOf("E5_N50", "E10_N50"), Planner.tilesToLoad(broken, setOf("E5_N50", "E10_N50")))
        val missing = PlanState.NeedTiles(listOf("E5_N50", "E5_N45", "E10_N50"))
        assertEquals(listOf("E5_N45", "E10_N50"), Planner.tilesToLoad(missing, setOf("E5_N50")))
        assertEquals(emptyList<String>(), Planner.tilesToLoad(PlanState.NeedTiles(listOf("E5_N50")), setOf("E5_N50")))
    }

    /** Review PR #15: ein ausgeblendeter Ordner „Routen“ wird nicht vorgeschlagen (Route wäre unsichtbar). */
    @Test
    fun hiddenRouteFolderIsNotSuggested() {
        val visible = FolderEntity(id = 1, name = "Routen", visible = true)
        val hidden = FolderEntity(id = 1, name = "routen", visible = false)
        assertEquals("Routen", Planner.saveFolder("Routen", emptyList()))
        assertEquals("Routen", Planner.saveFolder("Routen", listOf(visible)))
        assertEquals("", Planner.saveFolder("Routen", listOf(hidden)))
    }

    @Test
    fun offRoadOnlyBeyondThreshold() {
        val start = GeoPoint(50.0, 7.0)
        val end = GeoPoint(50.0, 7.01)
        // Linie beginnt 100 m nördlich des Starts (Wiese), endet 5 m neben dem Ziel (GPS-Genauigkeit)
        val lineStart = GeoPoint(50.0 + 100 / 111_195.0, 7.0)
        val lineEnd = GeoPoint(50.0 + 5 / 111_195.0, 7.01)
        val r = route(listOf(start, end), listOf(lineStart, GeoPoint(50.001, 7.005), lineEnd))
        val off = Planner.offRoad(r.waypoints, r)
        assertEquals(1, off.size)
        assertEquals(start, off[0].from)
        assertEquals(lineStart, off[0].to)
        assertEquals(100.0, off[0].lengthM, 1.0)
        val ready = Planner.stateOf(RouteResult.Success(r), RoutePlan(r.waypoints)) as PlanState.Ready
        assertEquals(100, ready.offRoadM)
    }

    @Test
    fun savedLineIncludesOffRoadStartAndDestination() {
        val start = GeoPoint(50.0, 7.0)
        val end = GeoPoint(50.0, 7.01)
        val lineStart = GeoPoint(50.001, 7.0)
        val lineEnd = GeoPoint(50.001, 7.01)
        val r = route(listOf(start, end), listOf(lineStart, lineEnd))
        val ready = PlanState.Ready(r, Planner.offRoad(r.waypoints, r))
        assertEquals(listOf(start, lineStart, lineEnd, end), Planner.linePoints(ready))
        val onRoad = PlanState.Ready(r, emptyList())
        assertEquals(listOf(lineStart, lineEnd), Planner.linePoints(onRoad))
    }

    @Test
    fun formatsForGermanReaders() {
        assertEquals("45\u00A0min", PlanFormat.duration(45 * 60))
        assertEquals("3\u00A0h 10\u00A0min", PlanFormat.duration(3 * 3600 + 10 * 60 + 20))
        assertEquals("1\u00A0h 0\u00A0min", PlanFormat.duration(3599)) // auf Minuten gerundet
        assertEquals("850\u00A0m", PlanFormat.distance(850))
        assertEquals("34,7\u00A0km", PlanFormat.distance(34_724))
    }

    /**
     * Mengentest mit echter Engine und Kachel E5_N50 (CI): Adenau → Daun mit 10 Zwischenpunkten, Profil Rad.
     * Die Zeit steht im Test-Log; die Container-Zeit kommt aus der App (progress.md).
     */
    @Test
    fun realRouteWithTenViasStaysUsable() {
        val dir = System.getenv("LC_SEGMENT_DIR")?.let(::File)
        val present = dir != null && File(dir, "E5_N50.rd5").isFile
        if (System.getenv("CI") != null) assertTrue("CI: Kachel fehlt", present) else assumeTrue("lokal ohne Kachel", present)
        val vias = (1..10).map { i ->
            val f = i / 11.0
            GeoPoint(adenau.lat + (daun.lat - adenau.lat) * f, adenau.lon + (daun.lon - adenau.lon) * f)
        }
        val plan = RoutePlan(listOf(adenau, daun), RoutingProfile.BIKE).let { p -> vias.fold(p) { acc, v -> acc.add(v) } }
        assertEquals(12, plan.points.size)
        assertEquals(vias, plan.points.subList(1, 11)) // der Reihe nach eingefügt
        val engine = BRouterEngine(dir!!, File("src/main/assets/brouter/profiles2"))
        val t0 = System.nanoTime()
        val state = Planner.stateOf(engine.route(plan.points, plan.profile), plan)
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue("Ergebnis: $state", state is PlanState.Ready)
        val ready = state as PlanState.Ready
        assertTrue("Länge ${ready.route.lengthM}", ready.route.lengthM in 25_000..60_000)
        println("MENGENTEST Planer 12 Punkte (Rad, Adenau → Daun): ${ready.route.lengthM} m, ${ready.route.points.size} Linienpunkte, $ms ms")
    }
}
