package de.ctreitges.locuscraft.planner

import de.ctreitges.locuscraft.routing.Route
import de.ctreitges.locuscraft.routing.RoutePoint
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** „Rückgängig“ im Planer (Befund K13) und das Höhenprofil des Plans. */
class PlanHistoryTest {
    private val adenau = GeoPoint(50.3838, 6.9339)
    private val daun = GeoPoint(50.1975, 6.8306)
    private val nuerburg = GeoPoint(50.3434, 6.9524)
    private val hoheAcht = GeoPoint(50.3864, 7.0115)
    private val plan = RoutePlan(listOf(adenau, nuerburg, daun))

    /** Eine Änderung, dann „Rückgängig“: Punkte und Profil wie vorher, und mehr ist nicht zurückzunehmen. */
    private fun assertUndone(name: String, before: RoutePlan = plan, change: (RoutePlan) -> RoutePlan) {
        val changed = PlanHistory(before).change(change(before))
        assertTrue("$name: Rückgängig fehlt", changed.canUndo)
        val undone = changed.undo()
        assertEquals(name, before.copy(selected = null), undone.plan)
        assertFalse("$name: ein Schritt zu viel", undone.canUndo)
    }

    @Test
    fun undoAfterEveryKindOfChange() {
        assertUndone("Start setzen", RoutePlan()) { it.tap(adenau) }
        assertUndone("Ziel setzen", RoutePlan(listOf(adenau))) { it.tap(daun) }
        assertUndone("Zwischenpunkt") { it.tap(hoheAcht) }
        assertUndone("Verschieben", plan.select(1)) { it.tap(hoheAcht) }
        assertUndone("Löschen", plan.select(1)) { it.delete(1) }
        assertUndone("Mein Standort als Start") { it.startAt(hoheAcht) }
        assertUndone("Als Ziel") { it.destinationAt(hoheAcht, from = null)!! }
        assertUndone("Profil") { it.withProfile(RoutingProfile.BIKE) }
        assertUndone("Umkehren") { it.reversed() }
        assertUndone("Zurück zum Start") { it.backToStart() }
    }

    @Test
    fun undoGoesBackStepByStep() {
        var history = PlanHistory()
        for (p in listOf(adenau, daun, nuerburg)) history = history.change(history.plan.tap(p))
        history = history.undo()
        assertEquals(listOf(adenau, daun), history.plan.points)
        history = history.undo()
        assertEquals(listOf(adenau), history.plan.points)
        history = history.undo()
        assertEquals(emptyList<GeoPoint>(), history.plan.points)
        assertFalse(history.canUndo)
        assertEquals(emptyList<GeoPoint>(), history.undo().plan.points)
    }

    @Test
    fun selectingIsNoStep() {
        val history = PlanHistory(plan).change(plan.select(1))
        assertEquals(1, history.plan.selected)
        assertFalse(history.canUndo)
        // Wählen, verschieben, zurück: ein einziges „Rückgängig“ genügt, und der nächste Tipp verschiebt nicht erneut.
        val undone = history.change(history.plan.tap(hoheAcht)).undo()
        assertEquals(plan.points, undone.plan.points)
        assertEquals(NextTap.ADD_VIA, undone.plan.nextTap)
    }

    @Test
    fun undoneStepIsReplacedByTheNextChange() {
        val history = PlanHistory(plan).change(plan.delete(1)).undo()
        val again = history.change(history.plan.tap(hoheAcht))
        assertEquals(plan.points, again.undo().plan.points)
    }

    @Test
    fun onlyTheLastStepsAreKept() {
        var history = PlanHistory()
        val steps = PlanHistory.LIMIT + 5
        for (i in 1..steps) history = history.change(history.plan.startAt(GeoPoint(50.0 + i / 1000.0, 7.0)))
        var undone = 0
        while (history.canUndo) {
            history = history.undo()
            undone++
        }
        assertEquals(PlanHistory.LIMIT, undone)
        assertEquals(listOf(GeoPoint(50.005, 7.0)), history.plan.points) // die fünf ältesten sind weg
    }

    /** 2 km nach Norden, alle 100 m ein Punkt: 1 km mit 10 % bergauf, dann eben. */
    private fun route(height: (Int) -> Double?) = Route(
        profile = RoutingProfile.HIKING,
        waypoints = listOf(adenau, daun),
        points = (0..20).map { RoutePoint(50.0 + it * 100 / 111_195.08, 7.0, height(it)) },
        lengthM = 2000, durationS = 0, ascentM = 100, hints = emptyList(),
    )

    @Test
    fun elevationProfileShowsTheClimbOfTheRoute() {
        val profile = route { 300.0 + 10 * minOf(it, 10) }.elevationProfile()!!
        assertEquals(2000.0, profile.lengthM, 1.0)
        assertEquals(100.0, profile.ascentM, 0.1)
        assertEquals(0.0, profile.descentM, 0.1)
        assertEquals(300.0, profile.lowest.altitudeM, 0.1)
        assertEquals(400.0, profile.highest.altitudeM, 0.1)
        assertEquals(1000.0, profile.highest.distanceM, 1.0)
    }

    @Test
    fun elevationProfileWithoutHeightsIsMissing() {
        assertNull(route { null }.elevationProfile())
    }
}
