package de.ctreitges.locuscraft.map.maplibre

import de.ctreitges.locuscraft.map.MapPosition
import de.ctreitges.locuscraft.map.VisibleBox
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.area.AreaFinder
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.maplibre.android.location.modes.CameraMode
import kotlin.math.pow

/**
 * P2-AREAFIX: „Näher heran“ lässt das Folgen an. Die Karte hier verhält sich wie MapLibre laut Regel in [MapLibreLocation]:
 * Jede Kamerafahrt der App beendet das Folgen. Den echten Motor prüft die Abnahme am Gerät.
 */
class MapLibreFollowingTest {
    private class FakeMap(var mode: Int) {
        var at = MapPosition(GeoPoint(50.22, 6.66), 6.0)
        fun box() = VisibleBox.of(at.center!!, 1080, 1900, at.bearing, 256 * 2.0.pow(at.zoom))
        fun setPosition(next: MapPosition) = MapLibreLocation.keepMode({ mode }, { mode = it }) {
            at = next
            mode = CameraMode.NONE
        }
    }

    private suspend fun modeAfterCloser(mode: Int): Int {
        val map = FakeMap(mode)
        val finder = AreaFinder({ true }, { true }, map::box, { map.at }, map::setPosition, here = { null })
        val before = finder.find()!!
        assertTrue(before.isTooLarge)
        assertFalse("die Karte ist näher heran", finder.closer(before).isTooLarge)
        return map.mode
    }

    @Test
    fun closerKeepsFollowingInTheSameMode() = runTest {
        for (mode in listOf(CameraMode.TRACKING, CameraMode.TRACKING_COMPASS)) assertEquals(mode, modeAfterCloser(mode))
    }

    @Test
    fun aMapThatDoesNotFollowStaysFree() = runTest { assertEquals(CameraMode.NONE, modeAfterCloser(CameraMode.NONE)) }
}
