package de.ctreitges.locuscraft.map.mapsforge

import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mapsforge.core.model.LatLong
import org.mapsforge.map.layer.Layer

/**
 * Absturz im Container (08.12., Teil 3): Mapsforge `TouchGestureHandler` übergibt für Ebenen ohne Position
 * `layerXY = null` (toPixels(null)). Die Tipp-Ebene darf daran nicht scheitern — Aufruf wie Mapsforge über den
 * Java-Typ [Layer].
 */
class TapLayerTest {
    private val stelle = LatLong(50.38611, 7.01111)

    @Test
    fun longPressWithoutLayerPositionReachesTheApp() {
        var got: GeoPoint? = null
        val layer: Layer = TapLayer(onTap = { false }, onLongPress = { got = it; true })
        assertTrue(layer.onLongPress(stelle, null, null))
        assertEquals(GeoPoint(50.38611, 7.01111), got)
    }

    @Test
    fun tapWithoutLayerPositionReachesTheApp() {
        val taps = mutableListOf<GeoPoint>()
        val layer: Layer = TapLayer(onTap = { taps += it; false }, onLongPress = { true })
        assertFalse(layer.onTap(stelle, null, null)) // nicht verbraucht → Mapsforge fragt die Ebenen darunter
        assertEquals(listOf(GeoPoint(50.38611, 7.01111)), taps)
    }
}
