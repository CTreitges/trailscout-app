package de.ctreitges.locuscraft.navigation

import de.ctreitges.locuscraft.navigation.Announcement.Kind
import de.ctreitges.locuscraft.routing.BRouterEngine
import de.ctreitges.locuscraft.routing.Route
import de.ctreitges.locuscraft.routing.RouteResult
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Wirkungsnachweis N4: echte Wanderroute Nürburg → Hohe Acht aus der Kachel E5_N50 (CI lädt sie nach
 * `LC_SEGMENT_DIR`, wie der A2-Test) — einmal ganz abgehen, alle Abbiegungen werden deutsch angesagt, dann mitten auf
 * der Route seitlich weggehen, bis die Abweichung erkannt wird. In CI nie übersprungen.
 */
class NavigationRealRouteTest {
    private val profileDir = File("src/main/assets/brouter/profiles2")

    private fun realRoute(): Route {
        val dir = System.getenv("LC_SEGMENT_DIR")?.let(::File)
        val present = dir != null && File(dir, "E5_N50.rd5").isFile
        if (System.getenv("CI") != null) {
            assertTrue("CI: Kachel E5_N50.rd5 fehlt in LC_SEGMENT_DIR=$dir", present)
        } else {
            assumeTrue("lokal ohne Kachel E5_N50.rd5", present)
        }
        val result = BRouterEngine(dir!!, profileDir)
            .route(listOf(GeoPoint(50.3434, 6.9524), GeoPoint(50.3864, 7.0115)), RoutingProfile.HIKING)
        assertTrue("Ergebnis: $result", result is RouteResult.Success)
        return (result as RouteResult.Success).route
    }

    @Test
    fun realRouteIsAnnouncedInGermanAndDeviationIsDetected() {
        val route = realRoute()
        assertTrue("Zeiten je Punkt aus der Engine", route.points.all { it.timeS != null })
        val spokenHints = route.hints.indices.filter { AnnouncementTexts.action(route.hints[it]) != null }.toSet()

        // 1) ganze Route in 2-m-Schritten abgehen
        val walk = NavFixtures.walk(Navigator(route), stepM = 2.0)
        val all = walk.flatMap { it.update.announcements }
        val nowHints = all.filter { it.kind == Kind.NOW }.mapNotNull { it.hintIndex }
        assertEquals("jede ansagbare Abbiegung genau einmal „Jetzt“", spokenHints.toList(), nowHints)
        val turnTexts = all.filter { it.kind == Kind.PRE || it.kind == Kind.NOW }.map { it.text }
        assertTrue(turnTexts.all { it.startsWith("In ") || it.startsWith("Jetzt ") })
        assertTrue(turnTexts.toString(), turnTexts.any { "links abbiegen" in it } && turnTexts.any { "rechts" in it })
        assertEquals(Kind.START, all.first().kind)
        assertEquals(Kind.ARRIVAL, all.last().kind)
        assertTrue("keine Abweichung beim Abgehen", all.none { it.kind == Kind.OFF_ROUTE })
        val firstTime = walk.first().update.progress.remainingS!!
        assertEquals("Restzeit am Start = Planzeit", route.durationS.toDouble(), firstTime, 2.0)

        // 2) zur Mitte gehen, dann quer zur Route weg (2 m je Fix), bis die Abweichung gemeldet wird
        val navigator = Navigator(route)
        val line = RouteLine(route.points.map { GeoPoint(it.lat, it.lon) })
        val middle = line.lengthM / 2
        NavFixtures.walk(navigator, stepM = 5.0, toM = middle)
        val here = line.pointAt(middle)
        val ahead = line.pointAt(middle + 10)
        val (east, north) = perpendicularUnit(here, ahead)
        var detectedAt: Double? = null
        var fixesOver = 0
        for (i in 1..100) {
            val p = NavFixtures.offset(here, east * 2.0 * i, north * 2.0 * i)
            val update = navigator.update(NavFix(p.lat, p.lon, 5.0))
            if (update.progress.offsetM > navigator.rules.offRouteM) fixesOver++
            if (update.announcements.any { it.kind == Kind.OFF_ROUTE }) {
                detectedAt = update.progress.offsetM
                break
            }
        }
        assertTrue("Abweichung erkannt", detectedAt != null)
        assertTrue("nach höchstens 3 Fixes über der Schwelle ($fixesOver)", fixesOver in 1..3)
        println(
            "N4 Echte Route: ${route.hints.size} Hinweise → ${nowHints.size} deutsche Ansagen, " +
                "Abweichung nach ${detectedAt!!.roundToInt()} m erkannt",
        )
    }

    /** Einheitsvektor (Ost, Nord) quer zur Richtung von [a] nach [b], nach rechts. */
    private fun perpendicularUnit(a: GeoPoint, b: GeoPoint): Pair<Double, Double> {
        val dEast = (b.lon - a.lon) * cos(Math.toRadians(a.lat))
        val dNorth = b.lat - a.lat
        val length = sqrt(dEast * dEast + dNorth * dNorth)
        return (dNorth / length) to (-dEast / length)
    }
}
