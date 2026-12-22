package de.ctreitges.locuscraft.navigation

import de.ctreitges.locuscraft.navigation.NavFixtures.offset
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.routing.TurnCommand
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sitzung aus Teil 2: Neuberechnung anstoßen, Route tauschen, verwerfen, Luftlinie, Track folgen. */
class GuidanceSessionTest {
    private val lRoute = NavFixtures.lRoute()
    private val lLine = RouteLine(lRoute.points.map { GeoPoint(it.lat, it.lon) })

    private fun fix(p: GeoPoint) = NavFix(p.lat, p.lon, accuracyM = 5.0)

    /** Auf der Linie bis [alongM] gehen (alle 5 m), dann [awayM] nach Süden (bzw. [eastM] nach Osten) weg; alle Schritte. */
    private fun walkAndLeave(session: GuidanceSession, alongM: Double, awayM: Double = 80.0, eastM: Double = 0.0): List<GuidanceStep> {
        val steps = mutableListOf<GuidanceStep>()
        var a = 0.0
        while (a <= alongM) {
            steps += session.update(fix(lLine.pointAt(a)))
            a += 5.0
        }
        repeat(4) { steps += session.update(fix(offset(lLine.pointAt(alongM), eastM, if (eastM == 0.0) -awayM else 0.0))) }
        return steps
    }

    private fun kinds(steps: List<GuidanceStep>) = steps.flatMap { s -> s.announcements.map { it.kind } }

    @Test
    fun leavingTheRouteAsksForARerouteFromHereToTheDestination() {
        val session = GuidanceSession(GuidanceTarget.FollowRoute(lRoute))
        val steps = walkAndLeave(session, alongM = 300.0)
        val requests = steps.mapNotNull { it.reroute }
        assertEquals(1, requests.size)
        val request = requests.single()
        assertEquals(2, request.waypoints.size)
        assertEquals(lRoute.waypoints.last(), request.waypoints.last())
        assertEquals(RoutingProfile.HIKING, request.profile)
        val k = kinds(steps)
        assertTrue(k.indexOf(Announcement.Kind.REROUTING) > k.indexOf(Announcement.Kind.OFF_ROUTE))
        assertTrue(session.view.rerouting)
        assertTrue(session.view.off)
        assertNull("abseits keine Abbiegung", session.view.nextTurn)
    }

    @Test
    fun passedViaPointsAreDroppedOpenOnesKept() {
        val via = lLine.pointAt(1000.0)
        val route = lRoute.copy(waypoints = listOf(lRoute.waypoints.first(), via, lRoute.waypoints.last()))
        val before = GuidanceSession(GuidanceTarget.FollowRoute(route))
        assertEquals(3, walkAndLeave(before, alongM = 500.0).mapNotNull { it.reroute }.single().waypoints.size)
        val after = GuidanceSession(GuidanceTarget.FollowRoute(route))
        val waypoints = walkAndLeave(after, alongM = 1200.0, eastM = 80.0).mapNotNull { it.reroute }.single().waypoints
        assertEquals(listOf(lRoute.waypoints.last()), waypoints.drop(1))
    }

    @Test
    fun newRouteReplacesTheOldOneAndIsAnnounced() {
        val session = GuidanceSession(GuidanceTarget.FollowRoute(lRoute))
        val request = walkAndLeave(session, alongM = 300.0).firstNotNullOf { it.reroute }
        val here = request.waypoints.first()
        val newPoints = listOf(here, offset(here, 0.0, 300.0), offset(here, 700.0, 300.0))
        val newRoute = NavFixtures.route(newPoints, listOf(NavFixtures.hint(1, TurnCommand.RIGHT))).copy(waypoints = listOf(here, lRoute.waypoints.last()))
        assertTrue(session.rerouted(request.id, newRoute))
        assertEquals(1, session.view.lineVersion)
        assertFalse(session.view.rerouting)
        assertFalse(session.view.off)
        assertTrue(session.view.newRoute)
        val first = session.update(fix(here))
        assertTrue(first.announcements.single().text.startsWith("Neue Route."))
        assertTrue("bis zur ersten Abbiegung", session.view.newRoute)
        val newLine = RouteLine(newPoints)
        (1..40).map { session.update(fix(newLine.pointAt(it * 10.0))) }
        assertFalse("nach der ersten Abbiegung (Knick bei 300 m) nicht mehr", session.view.newRoute)
    }

    @Test
    fun staleOrUnknownRerouteAnswersAreIgnored() {
        val session = GuidanceSession(GuidanceTarget.FollowRoute(lRoute))
        val request = walkAndLeave(session, alongM = 300.0).firstNotNullOf { it.reroute }
        assertFalse(session.rerouted(request.id + 1, lRoute))
        assertTrue(session.rerouteFailed(request.id + 1, RerouteFailure.NO_DATA).isEmpty())
        assertTrue(session.view.rerouting)
    }

    @Test
    fun comingBackBeforeTheResultCancelsTheReroute() {
        val session = GuidanceSession(GuidanceTarget.FollowRoute(lRoute))
        val request = walkAndLeave(session, alongM = 300.0).firstNotNullOf { it.reroute }
        val back = (0..3).map { session.update(fix(lLine.pointAt(310.0 + it * 5))) }
        assertTrue(back.any { it.cancelReroute })
        assertFalse(session.view.rerouting)
        assertFalse("verworfene Route wird nicht übernommen", session.rerouted(request.id, lRoute))
        assertEquals(0, session.view.lineVersion)
    }

    @Test
    fun withoutRoutingDataGuideByBeelineUntilBack() {
        val session = GuidanceSession(GuidanceTarget.FollowRoute(lRoute))
        val request = walkAndLeave(session, alongM = 300.0, awayM = 80.0).firstNotNullOf { it.reroute }
        val said = session.rerouteFailed(request.id, RerouteFailure.NO_DATA)
        assertEquals(AnnouncementTexts.NO_ROUTING_DATA, said.single().text)
        session.update(fix(offset(lLine.pointAt(300.0), 0.0, -80.0)))
        val beeline = session.view.beeline!!
        assertEquals(80.0, beeline.distanceM, 2.0)
        assertEquals("nach Norden zurück zur Linie", "Nord", GuidanceSession.compassWord(beeline.bearingDeg))
        repeat(3) { session.update(fix(lLine.pointAt(305.0 + it * 5))) }
        assertNull(session.view.beeline)
        assertFalse(session.view.off)
    }

    @Test
    fun noRouteFoundHasItsOwnText() {
        val session = GuidanceSession(GuidanceTarget.FollowRoute(lRoute))
        val request = walkAndLeave(session, alongM = 300.0).firstNotNullOf { it.reroute }
        assertEquals(AnnouncementTexts.NO_NEW_ROUTE, session.rerouteFailed(request.id, RerouteFailure.NO_ROUTE).single().text)
    }

    @Test
    fun offRoadStartIsJoinedByBeelineSoTheRerouteDoesNotLoop() {
        // Standort 60 m südlich des nächsten Wegs: die Engine beginnt am Weg, die Linie beginnt beim Standort.
        val here = offset(NavFixtures.origin, 0.0, -60.0)
        val points = NavFixtures.line(500.0 to 0.0, 0.0 to 300.0)
        val route = NavFixtures.route(points, listOf(NavFixtures.hint(50, TurnCommand.LEFT)))
            .copy(waypoints = listOf(here, points.last()))
        val joined = GuidanceSession.withOffRoadStart(route)
        assertEquals(points.size + 1, joined.points.size)
        assertEquals(51, joined.hints.single().pointIndex)
        val session = GuidanceSession(GuidanceTarget.FollowRoute(route))
        val line = RouteLine(joined.points.map { GeoPoint(it.lat, it.lon) })
        val steps = (0..(line.lengthM / 5).toInt()).map { session.update(fix(line.pointAt(it * 5.0))) }
        assertTrue(steps.none { it.reroute != null })
        assertTrue(kinds(steps).contains(Announcement.Kind.NOW))
        assertTrue(session.view.finished)
    }

    @Test
    fun startOnTheWayIsNotChanged() {
        assertEquals(lRoute, GuidanceSession.withOffRoadStart(lRoute))
    }

    @Test
    fun trackFollowWarnsButNeverReroutes() {
        val points = NavFixtures.line(1000.0 to 0.0)
        val session = GuidanceSession(GuidanceTarget.FollowTrack("Runde", points, GuidanceRules.FOOT))
        assertTrue(session.view.isTrack)
        assertEquals("Runde", session.view.title)
        val line = RouteLine(points)
        val steps = (0..40).map { session.update(fix(line.pointAt(it * 5.0))) } +
            (1..4).map { session.update(fix(offset(line.pointAt(200.0), 0.0, 70.0))) }
        assertTrue(steps.none { it.reroute != null })
        assertTrue(kinds(steps).contains(Announcement.Kind.OFF_ROUTE))
        assertTrue(session.view.off)
        assertEquals(800.0, session.view.remainingM, 10.0)
        assertNotNull(session.view.beeline)
    }

    @Test
    fun beforeTheFirstFixTheViewWaitsAndShowsTheWholeRoute() {
        val session = GuidanceSession(GuidanceTarget.FollowRoute(lRoute))
        assertTrue(session.view.waitingForFix)
        assertEquals(lLine.lengthM, session.view.remainingM, 0.5)
        session.update(fix(lLine.pointAt(0.0)))
        assertFalse(session.view.waitingForFix)
        assertEquals("Links abbiegen", session.view.nextTurn?.label)
    }

    @Test
    fun compassWordsCoverAllDirections() {
        assertEquals("Nord", GuidanceSession.compassWord(359.0))
        assertEquals("Nordost", GuidanceSession.compassWord(45.0))
        assertEquals("Süd", GuidanceSession.compassWord(180.0))
        assertEquals("Nordwest", GuidanceSession.compassWord(-45.0))
        val east = GuidanceSession.beeline(NavFixtures.origin, offset(NavFixtures.origin, 100.0, 0.0))
        assertEquals(90.0, east.bearingDeg, 1.0)
        assertEquals(100.0, east.distanceM, 1.0)
    }
}
