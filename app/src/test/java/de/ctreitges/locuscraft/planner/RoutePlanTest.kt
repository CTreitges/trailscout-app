package de.ctreitges.locuscraft.planner

import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Planer-Regeln: Punkte setzen, Zwischenpunkte einfügen, verschieben, löschen, wählen, Profil wechseln. */
class RoutePlanTest {
    private val adenau = GeoPoint(50.3838, 6.9339)
    private val daun = GeoPoint(50.1975, 6.8306)
    private val nuerburg = GeoPoint(50.3434, 6.9524)
    private val hoheAcht = GeoPoint(50.3864, 7.0115)

    @Test
    fun tapsSetStartThenDestinationThenVia() {
        var plan = RoutePlan()
        assertEquals(NextTap.SET_START, plan.nextTap)
        assertFalse(plan.canRoute)
        plan = plan.tap(adenau)
        assertEquals(NextTap.SET_DESTINATION, plan.nextTap)
        assertFalse(plan.canRoute)
        plan = plan.tap(daun)
        assertTrue(plan.canRoute)
        assertEquals(NextTap.ADD_VIA, plan.nextTap)
        assertEquals(listOf(adenau, daun), plan.points)
        assertEquals(PlanRole.START, plan.role(0))
        assertEquals(PlanRole.DESTINATION, plan.role(1))
        plan = plan.tap(nuerburg)
        assertEquals(listOf(adenau, nuerburg, daun), plan.points)
        assertEquals(PlanRole.VIA, plan.role(1))
    }

    @Test
    fun viaGoesWhereTheDetourIsSmallest() {
        // Drei Punkte auf einer West-Ost-Linie; ein neuer Punkt kommt in den Abschnitt, in dem er am wenigsten Umweg macht.
        val a = GeoPoint(50.0, 7.0)
        val b = GeoPoint(50.0, 7.2)
        val c = GeoPoint(50.0, 7.4)
        val plan = RoutePlan(listOf(a, c)).add(b) // auf der Linie
        assertEquals(listOf(a, b, c), plan.points)
        val nearC = GeoPoint(50.01, 7.35)
        assertEquals(listOf(a, b, nearC, c), plan.add(nearC).points)
        val nearA = GeoPoint(50.01, 7.05)
        assertEquals(listOf(a, nearA, b, c), plan.add(nearA).points)
    }

    @Test
    fun viaNeverBeforeStartOrAfterDestination() {
        val a = GeoPoint(50.0, 7.0)
        val c = GeoPoint(50.0, 7.4)
        val behindDestination = GeoPoint(50.0, 7.6)
        val plan = RoutePlan(listOf(a, c)).add(behindDestination)
        assertEquals(a, plan.points.first())
        assertEquals(c, plan.points.last())
        assertEquals(behindDestination, plan.points[1])
    }

    @Test
    fun selectedPointMovesOnNextTap() {
        val plan = RoutePlan(listOf(adenau, nuerburg, daun)).select(1)
        assertEquals(1, plan.selected)
        assertEquals(NextTap.MOVE_SELECTED, plan.nextTap)
        val moved = plan.tap(hoheAcht)
        assertEquals(listOf(adenau, hoheAcht, daun), moved.points)
        assertNull(moved.selected)
    }

    @Test
    fun selectingTheSamePointAgainClearsSelection() {
        val plan = RoutePlan(listOf(adenau, daun)).select(0)
        assertNull(plan.select(0).selected)
        assertEquals(1, plan.select(1).selected)
        assertNull(plan.select(5).selected) // ungültig → keine Wahl
    }

    @Test
    fun deletingStartMakesNextPointTheStart() {
        val plan = RoutePlan(listOf(adenau, nuerburg, daun), selected = 0).delete(0)
        assertEquals(listOf(nuerburg, daun), plan.points)
        assertEquals(PlanRole.START, plan.role(0))
        assertNull(plan.selected)
    }

    @Test
    fun deletingDestinationMakesLastViaTheDestination() {
        val plan = RoutePlan(listOf(adenau, nuerburg, daun)).delete(2)
        assertEquals(listOf(adenau, nuerburg), plan.points)
        assertEquals(PlanRole.DESTINATION, plan.role(1))
    }

    @Test
    fun deletingDownToOnePointStopsRouting() {
        val plan = RoutePlan(listOf(adenau, daun)).delete(1)
        assertFalse(plan.canRoute)
        assertEquals(NextTap.SET_DESTINATION, plan.nextTap)
        assertEquals(plan.points, plan.delete(7).points) // ungültiger Index ändert nichts
    }

    @Test
    fun startAtReplacesOrSetsStart() {
        assertEquals(listOf(nuerburg), RoutePlan().startAt(nuerburg).points)
        assertEquals(listOf(nuerburg, daun), RoutePlan(listOf(adenau, daun)).startAt(nuerburg).points)
    }

    /** M2a Teil 4: eingegebene Koordinaten „Als Ziel“. */
    @Test
    fun destinationAtReplacesDestinationAndKeepsVias() {
        val plan = RoutePlan(listOf(adenau, nuerburg, daun), selected = 1).destinationAt(hoheAcht, from = null)!!
        assertEquals(listOf(adenau, nuerburg, hoheAcht), plan.points)
        assertNull(plan.selected)
    }

    @Test
    fun destinationAtAppendsToSingleStart() {
        assertEquals(listOf(adenau, hoheAcht), RoutePlan(listOf(adenau)).destinationAt(hoheAcht, from = daun)!!.points)
    }

    @Test
    fun destinationAtOnEmptyPlanUsesOwnPositionAsStart() {
        val plan = RoutePlan(profile = RoutingProfile.BIKE).destinationAt(hoheAcht, from = daun)!!
        assertEquals(listOf(daun, hoheAcht), plan.points)
        assertEquals(RoutingProfile.BIKE, plan.profile)
        assertTrue(plan.canRoute)
    }

    @Test
    fun destinationAtWithoutStartAndPositionIsNotPossible() {
        assertNull(RoutePlan().destinationAt(hoheAcht, from = null))
    }

    @Test
    fun profileChangeKeepsPoints() {
        val plan = RoutePlan(listOf(adenau, daun)).withProfile(RoutingProfile.BIKE)
        assertEquals(RoutingProfile.BIKE, plan.profile)
        assertEquals(listOf(adenau, daun), plan.points)
        assertEquals(RoutingProfile.HIKING, RoutePlan().profile) // Vorgabe Wandern
    }

    @Test
    fun reversedSwapsStartAndDestinationAndViaOrder() {
        val plan = RoutePlan(listOf(adenau, nuerburg, hoheAcht, daun), RoutingProfile.BIKE, selected = 1).reversed()
        assertEquals(listOf(daun, hoheAcht, nuerburg, adenau), plan.points)
        assertEquals(PlanRole.START, plan.role(0))
        assertEquals(PlanRole.DESTINATION, plan.role(3))
        assertEquals(RoutingProfile.BIKE, plan.profile)
        assertNull(plan.selected) // sonst zeigte die Wahl auf einen anderen Punkt
        assertEquals(listOf(adenau, nuerburg, hoheAcht, daun), plan.reversed().points)
    }

    @Test
    fun reversedWithoutDestinationKeepsThePoints() {
        assertEquals(emptyList<GeoPoint>(), RoutePlan().reversed().points)
        assertEquals(listOf(adenau), RoutePlan(listOf(adenau)).reversed().points)
    }

    @Test
    fun backToStartEndsWhereItBegan() {
        val plan = RoutePlan(listOf(adenau, nuerburg, daun), RoutingProfile.BIKE, selected = 2).backToStart()
        assertEquals(listOf(adenau, nuerburg, daun, adenau), plan.points)
        assertEquals(PlanRole.VIA, plan.role(2)) // bisheriges Ziel
        assertEquals(PlanRole.DESTINATION, plan.role(3))
        assertEquals(RoutingProfile.BIKE, plan.profile)
        assertNull(plan.selected)
    }

    @Test
    fun backToStartTwiceOrWithoutDestinationChangesNothing() {
        val round = RoutePlan(listOf(adenau, daun)).backToStart()
        assertEquals(listOf(adenau, daun, adenau), round.points)
        assertEquals(round, round.backToStart())
        assertEquals(RoutePlan(), RoutePlan().backToStart())
        assertEquals(listOf(adenau), RoutePlan(listOf(adenau)).backToStart().points)
    }
}
