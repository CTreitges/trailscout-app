package de.ctreitges.locuscraft.map

import org.junit.Assert.assertEquals
import org.junit.Test

/** Planerpunkte antippen wie bei MapLibre: Kreis (14 bzw. 19 dp) samt 3 dp Rand plus Tippbereich. */
class OverlayStyleTest {
    @Test
    fun plannerHitRadiusIsCircleStrokeAndTapArea() {
        val density = 2.625f
        val hitPx = 24 * density // MainActivity.PLANNER_HIT_DP
        assertEquals((24 + 14 + 3) * 2.625, OverlayStyle.planPointHitRadiusPx(selected = false, hitPx = hitPx, density = density), 1e-4)
        assertEquals((24 + 19 + 3) * 2.625, OverlayStyle.planPointHitRadiusPx(selected = true, hitPx = hitPx, density = density), 1e-4)
        assertEquals(14f, OverlayStyle.planPointRadiusDp(false), 0f)
        assertEquals(19f, OverlayStyle.planPointRadiusDp(true), 0f)
    }
}
