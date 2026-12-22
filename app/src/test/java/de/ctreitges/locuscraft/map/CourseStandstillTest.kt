package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.cos

/**
 * Stillstand (M3b R2 „Stillstand“): unter ≈ 2 km/h bleibt die Karte stehen, auch wenn die Position springt.
 * Grenzwerte per Python-Nachbau nachgerechnet (2,5 km/h mit 8 m Genauigkeit → erster Kurs nach 24 s).
 */
class CourseStandstillTest {
    private val here = GeoPoint(50.0, 7.0)

    private fun withSpeed(second: Int, speedMps: Float, bearing: Float) =
        CourseFix(here, second * 1000L, accuracyM = 5f, speedMps = speedMps, bearingDeg = bearing)

    /** [meters] nördlich von [here], ohne Tempo und Kurs (wie Mock-GPS). */
    private fun north(second: Int, meters: Double, accuracy: Float = 8f) =
        CourseFix(GeoPoint(here.lat + meters / METERS_PER_DEGREE, here.lon), second * 1000L, accuracyM = accuracy)

    @Test
    fun belowTwoKmhKeepsLastCourse() {
        val t = CourseTracker()
        t.update(withSpeed(0, 1.5f, 90f))
        (1..20).forEach { assertEquals(90.0, t.update(withSpeed(it, 0.4f, 200f))!!, 1e-9) }
    }

    @Test
    fun thresholdIsTwoKmh() {
        assertEquals(2.0 / 3.6, CourseTracker.MIN_SPEED_MPS, 1e-12)
        assertNull("1,98 km/h ist Stillstand", CourseTracker().update(withSpeed(0, 0.55f, 45f)))
        assertEquals("2,02 km/h dreht", 45.0, CourseTracker().update(withSpeed(0, 0.56f, 45f))!!, 1e-9)
    }

    @Test
    fun noCourseBeforeFirstMovement() {
        val t = CourseTracker()
        (0..30).forEach { assertNull(t.update(CourseFix(here, it * 1000L, accuracyM = 8f))) }
    }

    @Test
    fun jumpingPositionWithinAccuracyDoesNotTurn() {
        // Stand mit Zittern um ±4 m bei 8 m Genauigkeit, ohne Tempo vom Empfänger.
        val offsets = listOf(4.0 to 0.0, -4.0 to 0.0, 0.0 to 4.0, 0.0 to -4.0, 3.0 to 3.0, -3.0 to -3.0)
        val t = CourseTracker()
        (0 until 60).forEach { s ->
            val (dn, de) = offsets[s % offsets.size]
            val p = GeoPoint(here.lat + dn / METERS_PER_DEGREE, here.lon + de / (METERS_PER_DEGREE * cos(Math.toRadians(50.0))))
            assertNull("Sekunde $s", t.update(CourseFix(p, s * 1000L, accuracyM = 8f)))
        }
    }

    @Test
    fun slowWalkWithoutReceiverSpeedStaysStill() {
        // 1,5 km/h: der Bezugspunkt rückt nach 10 s nach, der Weg reicht nie für einen Kurs.
        val t = CourseTracker()
        val v = 1.5 / 3.6
        (0..120).forEach { assertNull("Sekunde $it", t.update(north(it, v * it))) }
    }

    @Test
    fun walkJustAboveThresholdTurnsOnceFarEnough() {
        // 2,5 km/h mit 8 m Genauigkeit: 16 m Weg nötig → erster Kurs nach 24 s, nach Norden.
        val t = CourseTracker()
        val v = 2.5 / 3.6
        val heads = (0..30).map { t.update(north(it, v * it)) }
        assertNull(heads[23])
        assertEquals(0.0, heads[24]!!, 1e-6)
    }

    @Test
    fun courseResumesAfterStandstill() {
        val t = CourseTracker()
        t.update(withSpeed(0, 1.5f, 0f))
        (1..10).forEach { t.update(withSpeed(it, 0.1f, 180f)) }
        assertEquals(0.0, t.heading!!, 1e-9)
        assertEquals(81.0, t.update(withSpeed(11, 1.5f, 180f))!!, 1e-9)
    }

    private companion object {
        const val METERS_PER_DEGREE = 111_195.08
    }
}
