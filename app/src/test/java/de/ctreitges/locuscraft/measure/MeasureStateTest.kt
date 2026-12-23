package de.ctreitges.locuscraft.measure

import de.ctreitges.locuscraft.planner.OffRoad
import de.ctreitges.locuscraft.planner.PlanFormat
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Strecke messen mit keinem, einem und mehreren Punkten. */
class MeasureStateTest {
    // 0,01° Breite = 1112 m
    private val a = GeoPoint(50.00, 7.0)
    private val b = GeoPoint(50.01, 7.0)
    private val c = GeoPoint(50.03, 7.0)

    private fun text(state: MeasureState) = PlanFormat.distance(state.lengthM)

    @Test
    fun withoutPointsNothingIsMeasured() {
        val state = MeasureState()
        assertEquals("0\u00A0m", text(state))
        assertEquals(emptyList<OffRoad>(), state.lines)
        assertFalse(state.canUndo)
        assertEquals(state, state.undo())
    }

    @Test
    fun onePointIsNoDistanceYet() {
        val state = MeasureState().tap(a)
        assertEquals("0\u00A0m", text(state))
        assertEquals(emptyList<OffRoad>(), state.lines)
        assertTrue(state.canUndo)
        assertEquals(MeasureState(), state.undo())
    }

    @Test
    fun distanceIsTheSumOfAllLegs() {
        val two = MeasureState().tap(a).tap(b)
        assertEquals(1112, two.lengthM)
        assertEquals("1,1\u00A0km", text(two))
        val three = two.tap(c)
        assertEquals(3336, three.lengthM)
        assertEquals("3,3\u00A0km", text(three))
        assertEquals(listOf(OffRoad(a, b), OffRoad(b, c)), three.lines)
        // Hin und zurück zählt doppelt, nicht 0.
        assertEquals(2224, two.tap(a).lengthM)
    }

    @Test
    fun undoTakesBackTheLastPoint() {
        val state = MeasureState().tap(a).tap(b).tap(c).undo()
        assertEquals(listOf(a, b), state.points)
        assertEquals("1,1\u00A0km", text(state))
    }
}
