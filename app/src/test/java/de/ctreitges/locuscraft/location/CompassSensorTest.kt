package de.ctreitges.locuscraft.location

import android.view.Surface
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.map.MapRotation
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Richtung aus dem Rotationsvektor (M3b Teil 2), mit der echten Mathematik von SensorManager: flach zählt die Oberkante,
 * aufrecht gehalten die Blickrichtung der Rückseite (Review PR #29: vorher sprang der Wert aufrecht).
 * Welt: X Ost, Y Nord, Z oben. Rotationsvektor = Quaternion (x, y, z, w) Gerät → Welt.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class CompassSensorTest {
    private data class Q(val w: Double, val x: Double, val y: Double, val z: Double) {
        operator fun times(o: Q) = Q(
            w * o.w - x * o.x - y * o.y - z * o.z,
            w * o.x + x * o.w + y * o.z - z * o.y,
            w * o.y - x * o.z + y * o.w + z * o.x,
            w * o.z + x * o.y - y * o.x + z * o.w,
        )

        fun vector() = floatArrayOf(x.toFloat(), y.toFloat(), z.toFloat(), w.toFloat())
    }

    /** Drehung um die Welt-Hochachse: Gerät zeigt nach [headingDeg] (im Uhrzeigersinn, also negativer Winkel um Z). */
    private fun yaw(headingDeg: Double): Q {
        val h = Math.toRadians(-headingDeg) / 2
        return Q(cos(h), 0.0, 0.0, sin(h))
    }

    /** Kippen um die Geräte-X-Achse: 90° = aufrecht, Oberkante nach oben, Rückseite nach vorn. */
    private fun pitchUp(deg: Double): Q {
        val h = Math.toRadians(deg) / 2
        return Q(cos(h), sin(h), 0.0, 0.0)
    }

    private fun assertAngle(expected: Double, actual: Double) {
        assertEquals("Winkel $actual statt $expected", 0.0, abs(MapRotation.angleDiff(expected, actual)), 1.0)
    }

    @Test
    fun flatTopPointsNorthAndEast() {
        assertAngle(0.0, CompassSensor.azimuth(yaw(0.0).vector(), Surface.ROTATION_0).degrees)
        assertAngle(90.0, CompassSensor.azimuth(yaw(90.0).vector(), Surface.ROTATION_0).degrees)
        assertAngle(225.0, CompassSensor.azimuth(yaw(225.0).vector(), Surface.ROTATION_0).degrees)
    }

    @Test
    fun uprightUsesTheBackOfThePhone() {
        // Aufrecht vor sich gehalten, Blick nach Osten bzw. Süden: die Rückseite zeigt dorthin.
        assertAngle(90.0, CompassSensor.azimuth((yaw(90.0) * pitchUp(90.0)).vector(), Surface.ROTATION_0).degrees)
        assertAngle(180.0, CompassSensor.azimuth((yaw(180.0) * pitchUp(85.0)).vector(), Surface.ROTATION_0).degrees)
    }

    @Test
    fun noJumpAroundTheUprightThreshold() {
        val below = CompassSensor.azimuth((yaw(40.0) * pitchUp(CompassSensor.UPRIGHT_PITCH_DEG - 1)).vector(), Surface.ROTATION_0).degrees
        val above = CompassSensor.azimuth((yaw(40.0) * pitchUp(CompassSensor.UPRIGHT_PITCH_DEG + 1)).vector(), Surface.ROTATION_0).degrees
        assertAngle(40.0, below)
        assertAngle(40.0, above)
    }

    @Test
    fun uprightWithSideTiltStillPointsAhead() {
        // Review PR #29, nachgerechnet: nur mit der Oberkante kam hier 26° bzw. 147° statt 90° heraus.
        val q1 = yaw(90.0) * pitchUp(85.0) * screenTilt(10.0)
        val q2 = yaw(90.0) * pitchUp(80.0) * screenTilt(-15.0)
        assertAngle(90.0, CompassSensor.azimuth(q1.vector(), Surface.ROTATION_0).degrees)
        assertAngle(90.0, CompassSensor.azimuth(q2.vector(), Surface.ROTATION_0).degrees)
    }

    @Test
    fun uprightSwitchHasHysteresis() {
        val at60 = (yaw(0.0) * pitchUp(60.0)).vector()
        assertEquals(false, CompassSensor.azimuth(at60, Surface.ROTATION_0, wasUpright = false).upright)
        assertEquals(true, CompassSensor.azimuth(at60, Surface.ROTATION_0, wasUpright = true).upright)
        val at50 = (yaw(0.0) * pitchUp(50.0)).vector()
        assertEquals(false, CompassSensor.azimuth(at50, Surface.ROTATION_0, wasUpright = true).upright)
    }

    /** Seitenneigung in der Bildschirmebene (um die Geräte-Z-Achse). */
    private fun screenTilt(deg: Double): Q {
        val h = Math.toRadians(deg) / 2
        return Q(cos(h), 0.0, 0.0, sin(h))
    }
}
