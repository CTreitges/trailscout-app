package de.ctreitges.locuscraft.planner

import de.ctreitges.locuscraft.library.TrackKind
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class SavedLinePointsTest {
    private val line = List(100_000) { GeoPoint(50.0 + it * 0.00001, 7.0 + 0.01 * sin(it / 5_000.0)) }

    @Test
    fun longLineBecomesFewPointsInOrderWithStartAndEnd() {
        val route = plannerPointsOf(line, TrackKind.ROUTE)!!
        assertEquals(20, route.size)
        assertEquals(line.first(), route.first())
        assertEquals(line.last(), route.last())
        assertEquals(route.sortedBy { it.lat }, route)
        assertEquals(10, plannerPointsOf(line, TrackKind.TRACK)!!.size)
    }

    @Test
    fun shortAndEmptyLines() {
        val a = GeoPoint(50.0, 7.0)
        val b = GeoPoint(50.1, 7.0)
        assertEquals(listOf(a, b), plannerPointsOf(listOf(a, a, b, b), TrackKind.TRACK))
        assertNull(plannerPointsOf(listOf(a, a), TrackKind.ROUTE))
        assertTrue(plannerPointsOf(listOf(a, b, a), TrackKind.ROUTE)!!.contains(b)) // Wendepunkt bleibt
    }
}
