package de.ctreitges.locuscraft.map.mapsforge

import de.ctreitges.locuscraft.map.MapRotation
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mapsforge.core.model.LatLong
import org.mapsforge.core.model.MapPosition
import org.mapsforge.core.model.Rotation
import org.mapsforge.map.model.DisplayModel
import org.mapsforge.map.model.MapViewPosition
import kotlin.math.abs

/**
 * Kamerafahrten fürs Folgen (Mapsforge Teil 4, L2): die Mitte kommt genau auf der Position an, die Drehung genau auf
 * der Richtung und über den kürzeren Weg, und ein Abbruch (Geste) hält die Karte sofort an. Mit echter
 * [MapViewPosition]; Uhr und Bildtakt stellt der Test.
 */
class LocationCameraTest {
    private val position = MapViewPosition(DisplayModel())
    private var clock = 0L
    private var frames = 0
    private var rests = 0
    private val camera = LocationCamera(
        position = position,
        tileSize = 256,
        pivot = { 540f to 1200f },
        now = { clock },
        requestFrame = { frames++ },
        onRest = { rests++ },
    )
    private val start = LatLong(50.3300, 6.9400)

    @After
    fun stop() = position.destroy()

    private fun at(zoom: Int = 16, degrees: Float = 0f) {
        position.setMapPosition(MapPosition(start, zoom.toByte()), false)
        position.rotation = Rotation(degrees, 540f, 1200f)
    }

    /** Lässt die bestellten Bilder ablaufen, bis keines mehr bestellt ist; gibt die Zahl der Bilder zurück. */
    private fun run(stepMs: Long = LocationCamera.FRAME_MS): Int {
        var n = 0
        while (frames > 0) {
            frames = 0
            clock += stepMs
            camera.onFrame()
            n++
            check(n < 1000) { "Fahrt endet nicht" }
        }
        return n
    }

    @Test
    fun glideArrivesExactlyOnTheFix() {
        at()
        val fix = LatLong(50.3303, 6.9406) // ≈ 54 m weiter
        camera.glideTo(fix)
        assertEquals(1, frames)
        run()
        assertEquals(fix.latitude, position.center.latitude, 0.0)
        assertEquals(fix.longitude, position.center.longitude, 0.0)
        assertEquals(1, rests)
    }

    @Test
    fun glideIsHalfwayAtHalfTime() {
        at()
        camera.glideTo(LatLong(50.3304, 6.9408))
        clock += LocationCamera.CENTER_MS / 2
        camera.onFrame()
        assertEquals(50.3302, position.center.latitude, 1e-9)
        assertEquals(6.9404, position.center.longitude, 1e-9)
        assertEquals(0, rests)
    }

    @Test
    fun newFixDuringTheGlideContinuesFromWhereTheMapIs() {
        at()
        camera.glideTo(LatLong(50.3304, 6.9400))
        clock += LocationCamera.CENTER_MS / 2
        camera.onFrame()
        val second = LatLong(50.3302, 6.9410)
        camera.glideTo(second)
        run()
        assertEquals(second.latitude, position.center.latitude, 0.0)
        assertEquals(second.longitude, position.center.longitude, 0.0)
    }

    @Test
    fun farTargetIsJumpedTo() {
        at()
        val far = LatLong(50.2030, 6.8250) // ≈ 16 km: kein Flug übers Land
        camera.glideTo(far)
        assertEquals(0, frames)
        assertEquals(far.latitude, position.center.latitude, 0.0)
        assertEquals("auch der Sprung meldet das Ankommen (Messzeile)", 1, rests)
    }

    @Test
    fun jitterBelowOnePixelDoesNotMoveTheMap() {
        at()
        camera.glideTo(LatLong(50.3300001, 6.9400001)) // ≈ 1 cm
        assertEquals(0, frames)
        assertEquals(start.latitude, position.center.latitude, 0.0)
    }

    @Test
    fun turnEndsExactlyOnTheHeadingAroundThePivot() {
        at()
        camera.turnTo(73.0)
        run()
        assertEquals(73.0, camera.bearing(), 1e-4)
        // Mapsforge dreht das Kartenbild im Uhrzeigersinn: Peilung 73° = −73° Bilddrehung, um die Bildmitte.
        assertEquals(-73f, position.rotation.degrees, 1e-4f)
        assertEquals(540f, position.rotation.px, 0f)
        assertEquals(1200f, position.rotation.py, 0f)
    }

    @Test
    fun turnTakesTheShortWayAcrossNorth() {
        at(degrees = -350f) // Peilung 350°
        camera.turnTo(10.0)
        assertEquals(10.0, camera.bearingTarget(), 1e-9)
        clock += LocationCamera.TURN_MS / 2
        camera.onFrame()
        assertEquals(0.0, abs(MapRotation.angleDiff(camera.bearing(), 0.0)), 1e-3) // auf halbem Weg bei Norden, nicht bei Süden
        run()
        assertEquals(10.0, camera.bearing(), 1e-4)
    }

    @Test
    fun cancelStopsAtOnce() {
        at()
        camera.glideTo(LatLong(50.3304, 6.9400))
        camera.turnTo(90.0)
        clock += 100
        camera.onFrame()
        val center = position.center
        val bearing = camera.bearing()
        camera.cancel()
        frames = 0
        clock += 100
        camera.onFrame() // das schon bestellte Bild kommt noch
        assertEquals(center.latitude, position.center.latitude, 0.0)
        assertEquals(bearing, camera.bearing(), 0.0)
        assertEquals("nach dem Abbruch wird kein Bild mehr bestellt", 0, frames)
        assertEquals("ein Abbruch ist kein Ankommen", 0, rests)
    }

    @Test
    fun cancelTurnKeepsTheGlide() {
        at()
        val fix = LatLong(50.3304, 6.9400)
        camera.glideTo(fix)
        camera.turnTo(90.0)
        clock += 150
        camera.onFrame()
        val bearing = camera.bearing()
        assertTrue(bearing > 0.0)
        camera.cancelTurn()
        run()
        assertEquals(bearing, camera.bearing(), 0.0)
        assertEquals(fix.latitude, position.center.latitude, 0.0)
    }

    @Test
    fun onlyOneFrameIsOrderedAtATime() {
        at()
        camera.glideTo(LatLong(50.3304, 6.9400))
        camera.turnTo(45.0)
        camera.glideTo(LatLong(50.3305, 6.9400))
        assertEquals(1, frames)
        assertFalse(rests > 0)
    }
}
