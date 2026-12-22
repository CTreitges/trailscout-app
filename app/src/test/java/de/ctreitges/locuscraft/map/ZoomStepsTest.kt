package de.ctreitges.locuscraft.map

import org.junit.Assert.assertEquals
import org.junit.Test

/** TF-MAPCORE A3: Plus und Minus auf der stufenlosen Karte. */
class ZoomStepsTest {
    private var time = 0L
    private val steps = ZoomSteps(durationMs = 300) { time }

    @Test
    fun oneTapIsOneStep() {
        assertEquals(15.4, steps.next(14.4, 1, 0.0), 1e-9)
        time += 1_000
        assertEquals(14.4, steps.next(15.4, -1, 0.0), 1e-9)
    }

    /** Drei schnelle Tipps, während die Karte noch zoomt: drei Stufen, nicht weniger. */
    @Test
    fun quickTapsAddUp() {
        steps.next(14.0, 1, 0.0)
        time += 100
        steps.next(14.3, 1, 0.0)
        time += 100
        assertEquals(17.0, steps.next(14.7, 1, 0.0), 1e-9)
    }

    @Test
    fun afterTheAnimationTheRealZoomCounts() {
        steps.next(14.0, 1, 0.0)
        time += 300 // danach mit zwei Fingern weit herausgezoomt
        assertEquals(9.0, steps.next(8.0, 1, 0.0), 1e-9)
    }

    @Test
    fun staysWithinTheLimits() {
        assertEquals(MapZoom.MAX, steps.next(18.6, 1, 0.0), 1e-9)
        time += 1_000
        assertEquals(2.0, steps.next(2.5, -1, 2.0), 1e-9)
    }
}
