package de.ctreitges.locuscraft.planner

import de.ctreitges.locuscraft.navigation.Announcement.Kind
import de.ctreitges.locuscraft.navigation.NavFix
import de.ctreitges.locuscraft.navigation.Navigator
import de.ctreitges.locuscraft.navigation.RouteLine
import de.ctreitges.locuscraft.routing.BRouterEngine
import de.ctreitges.locuscraft.routing.RouteResult
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * „Umkehren“, „Zurück zum Start“ und Höhenprofil mit echter Route Nürburg → Hohe Acht aus der Kachel E5_N50 (CI lädt
 * sie nach `LC_SEGMENT_DIR`, wie in `NavigationRealRouteTest`). In CI nie übersprungen.
 */
class PlanRealRouteTest {
    private val plan = RoutePlan(listOf(GeoPoint(50.3434, 6.9524), GeoPoint(50.3864, 7.0115)))

    private fun ready(plan: RoutePlan): PlanState.Ready {
        val dir = System.getenv("LC_SEGMENT_DIR")?.let(::File)
        val present = dir != null && File(dir, "E5_N50.rd5").isFile
        if (System.getenv("CI") != null) {
            assertTrue("CI: Kachel E5_N50.rd5 fehlt in LC_SEGMENT_DIR=$dir", present)
        } else {
            assumeTrue("lokal ohne Kachel E5_N50.rd5", present)
        }
        val result = BRouterEngine(dir!!, File("src/main/assets/brouter/profiles2")).route(plan.points, plan.profile)
        assertTrue("Ergebnis: $result", result is RouteResult.Success)
        return Planner.stateOf(result, plan) as PlanState.Ready
    }

    @Test
    fun backToStartGivesOneRouteThereAndBack() {
        val there = ready(plan)
        val round = ready(plan.backToStart())
        assertEquals("hin und zurück", 2.0, round.totalM.toDouble() / there.totalM, 0.2)
        val points = round.route.points.map { GeoPoint(it.lat, it.lon) }
        assertEquals(points.first(), points.last())

        // Abgehen: Die Führung endet erst nach dem Rückweg, nicht schon am Start oder am Umkehrpunkt.
        val line = RouteLine(points)
        val navigator = Navigator(round.route)
        val updates = (0..(line.lengthM / 5).toInt()).map { i ->
            line.pointAt(i * 5.0).let { navigator.update(NavFix(it.lat, it.lon, 5.0)) }
        }
        val arrived = updates.indexOfFirst { it.arrived }
        assertTrue("Ziel nach ${arrived * 5} von ${line.lengthM} m", arrived * 5 > line.lengthM - 50)
        assertTrue(updates.flatMap { it.announcements }.none { it.kind == Kind.OFF_ROUTE })
    }

    @Test
    fun elevationProfileSwapsAscentAndDescentWhenReversed() {
        val up = ready(plan).route.elevationProfile()!!
        val down = ready(plan.reversed()).route.elevationProfile()!!
        assertTrue("Hohe Acht liegt höher als die Nürburg-Straße", up.ascentM > up.descentM)
        assertTrue(down.descentM > down.ascentM)
        assertTrue("höchster Punkt ${up.highest.altitudeM}", up.highest.altitudeM in 650.0..760.0) // Hohe Acht 747 m
    }
}
