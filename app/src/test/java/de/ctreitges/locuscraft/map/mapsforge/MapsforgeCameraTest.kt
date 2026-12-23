package de.ctreitges.locuscraft.map.mapsforge

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.mapsforge.core.model.LatLong
import org.mapsforge.core.model.MapPosition
import org.mapsforge.core.model.Rotation
import org.mapsforge.map.model.DisplayModel
import org.mapsforge.map.model.MapViewPosition
import kotlin.math.pow

/**
 * Container 08.12. (Teil 3): „Koordinaten → Auf Karte zeigen“ auf OpenAndroMaps landete weit neben dem Ziel, die
 * Zielscheibe war nicht im Bild. Mapsforge rechnet das Ziel der Gleitbewegung mit der Zoomstufe beim Start
 * (`Animator.startAnimationMove`) — mit echter [MapViewPosition] und ihrem Animations-Thread geprüft.
 */
class MapsforgeCameraTest {
    private val position = MapViewPosition(DisplayModel())

    @After
    fun stop() = position.destroy()

    private fun easeAndWait(from: LatLong, fromZoom: Byte, to: LatLong, zoom: Byte): LatLong {
        position.setMapPosition(MapPosition(from, fromZoom), false)
        position.easeTo(to, zoom)
        Thread.sleep(1500) // 25 Schritte à 15 ms Gleiten, 250 ms Zoom
        return position.center
    }

    @Test
    fun easeWithZoomInLandsOnTheTarget() {
        val target = LatLong(50.38611, 7.01111)
        val center = easeAndWait(LatLong(50.6, 6.4), 9, target, 17)
        assertEquals(17, position.zoomLevel.toInt())
        assertEquals(target.latitude, center.latitude, 1e-5)
        assertEquals(target.longitude, center.longitude, 1e-5)
    }

    @Test
    fun easeWithZoomOutLandsOnTheTarget() {
        val target = LatLong(50.2030, 6.8250)
        val center = easeAndWait(LatLong(50.33, 6.94), 16, target, 12)
        assertEquals(target.latitude, center.latitude, 1e-5)
        assertEquals(target.longitude, center.longitude, 1e-5)
    }

    /** TF-MAPCORE A3: Plus/Minus ändern nur die Stufe; die Mitte bleibt, darum folgt die Karte dem Standort weiter. */
    @Test
    fun zoomButtonsKeepTheCenterAndAddUp() {
        val center = LatLong(50.3356, 6.9475)
        position.setMapPosition(MapPosition(center, 14), false)
        repeat(3) { position.zoomBy(1) }
        assertEquals(17, position.zoomLevel.toInt())
        position.zoomBy(-1)
        Thread.sleep(500) // 250 ms Vergrößerung
        assertEquals(16, position.zoomLevel.toInt())
        assertEquals(65_536.0, position.scaleFactor, 1e-6) // 2^16
        assertEquals(center.latitude, position.center.latitude, 1e-9)
        assertEquals(center.longitude, position.center.longitude, 1e-9)
    }

    @Test
    fun zoomButtonsStopAtTheLimits() {
        position.zoomLevelMax = 20
        position.zoomLevelMin = 3
        position.setMapPosition(MapPosition(LatLong(50.3356, 6.9475), 19), false)
        position.zoomBy(200)
        assertEquals(20, position.zoomLevel.toInt())
        position.zoomBy(-200)
        assertEquals(3, position.zoomLevel.toInt())
    }

    private val eifel = LatLong(50.3356, 6.9475)

    /** Lage gesetzt; nach höchstens einer Sekunde läuft nichts mehr nach und die Karte darf wieder zeichnen. */
    private fun assertSettlesAt(target: LatLong, zoom: Int) {
        Thread.sleep(1_000)
        assertEquals("Maßstab passt zur Stufe", 2.0.pow(zoom), position.scaleFactor, 0.0)
        assertEquals(zoom, position.zoomLevel.toInt())
        assertFalse("hält das Bild zurück", position.animationInProgress())
        assertEquals(target.latitude, position.center.latitude, 1e-9)
        assertEquals(target.longitude, position.center.longitude, 1e-9)
    }

    /** TF-BLANKMAP: Folgen zoomt von Stufe 0 der neuen Karte, dann kommt die gemerkte Lage. */
    @Test
    fun placingTheMapDuringAZoomEndsTheZoom() {
        position.setZoomLevel(16, true)
        Thread.sleep(60)
        val rotation = Rotation(-40f, 540f, 1000f)
        position.place(MapPosition(eifel, 18.0, rotation), gliding = false)
        assertSettlesAt(eifel, 18)
        assertEquals(rotation, position.rotation)
        assertNull("zoomt wieder um die Bildmitte", position.pivot)
    }

    @Test
    fun placingTheMapDuringAGlideEndsTheGlide() {
        position.setMapPosition(MapPosition(eifel, 14), false)
        position.easeTo(LatLong(50.3500, 6.9900), 16)
        Thread.sleep(60)
        position.place(MapPosition(eifel, 13), gliding = true)
        assertSettlesAt(eifel, 13)
    }

    /** Lage genau dann gesetzt, wenn der letzte Schritt der alten Animation läuft: viele Karten, um 250 ms gestreut. */
    @Test
    fun placingTheMapAtTheLastStepOfAZoomFitsToo() {
        val maps = List(40) { MapViewPosition(DisplayModel()) }
        try {
            maps.forEach { it.setZoomLevel(16, true) }
            val start = System.nanoTime()
            maps.forEachIndexed { i, map ->
                while (System.nanoTime() - start < 235_000_000L + i * 1_000_000L) Thread.onSpinWait()
                map.place(MapPosition(eifel, 18), gliding = false)
            }
            Thread.sleep(1_000)
            assertEquals("Karten, die leer blieben", 0, maps.count { it.animationInProgress() || it.scaleFactor != 2.0.pow(18) })
        } finally {
            maps.forEach { it.destroy() }
        }
    }
}
