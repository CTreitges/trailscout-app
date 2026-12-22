package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos

/**
 * Glättung des GPS-Kurses (M3b R2 „Glättung“): Tiefpass über den Kreis, Grenzwerte aus [CourseTracker.ALPHA].
 * Erwartete Zahlen per Python-Nachbau nachgerechnet (Entscheidungs-Log 02.12.).
 */
class CourseSmoothingTest {
    private val here = GeoPoint(50.0, 7.0)

    /** Mit Tempo 1,5 m/s (5,4 km/h) und Kurs vom Empfänger. */
    private fun moving(second: Int, bearing: Float) = CourseFix(here, second * 1000L, accuracyM = 5f, speedMps = 1.5f, bearingDeg = bearing)

    @Test
    fun firstCourseIsTakenDirectly() {
        assertEquals(90.0, CourseTracker().update(moving(0, 90f))!!, 1e-9)
    }

    @Test
    fun eachFixMovesByAlphaShare() {
        val t = CourseTracker()
        t.update(moving(0, 0f))
        assertEquals(40.5, t.update(moving(1, 90f))!!, 1e-9)
    }

    @Test
    fun turnIsNinetyPercentDoneAfterFourFixes() {
        val t = CourseTracker()
        t.update(moving(0, 0f))
        val after = (1..4).map { t.update(moving(it, 90f))!! }
        assertTrue("nach 3 s noch unter 90 %: ${after[2]}", after[2] < 81.0)
        assertTrue("nach 4 s mindestens 90 %: ${after[3]}", after[3] >= 81.0)
        assertEquals(81.76, after[3], 0.01)
    }

    @Test
    fun turnAcrossNorthGoesTheShortWay() {
        val t = CourseTracker()
        t.update(moving(0, 350f))
        assertEquals(359.0, t.update(moving(1, 10f))!!, 1e-9)
        val next = t.update(moving(2, 10f))!!
        assertEquals(3.95, next, 1e-9)
        // nie über Süden
        assertTrue(next < 20.0 || next > 340.0)
    }

    @Test
    fun singleOutlierIsDampedAndFadesAway() {
        val t = CourseTracker()
        t.update(moving(0, 0f))
        assertEquals(27.0, t.update(moving(1, 60f))!!, 1e-9)
        val back = (2..4).map { t.update(moving(it, 0f))!! }
        assertTrue("Ausreißer nach 3 s unter 5°: $back", back.last() < 5.0)
    }

    @Test
    fun angleDiffTakesShortestWay() {
        assertEquals(20.0, MapRotation.angleDiff(350.0, 10.0), 1e-9)
        assertEquals(-20.0, MapRotation.angleDiff(10.0, 350.0), 1e-9)
        assertEquals(180.0, MapRotation.angleDiff(0.0, 180.0), 1e-9)
        assertEquals(180.0, MapRotation.angleDiff(180.0, 0.0), 1e-9)
        assertEquals(0.0, MapRotation.angleDiff(90.0, 450.0), 1e-9)
        assertEquals(350.0, MapRotation.normalize(-10.0), 1e-9)
        assertEquals(0.0, MapRotation.normalize(720.0), 1e-9)
    }

    @Test
    fun courseFromPositionsWhenReceiverGivesNoBearing() {
        // Mock-GPS liefert nur Positionen: 15 km/h nach Osten, Genauigkeit 8 m → erster Kurs nach 16 m Weg (4 s).
        val t = CourseTracker()
        val speed = 15 / 3.6
        val heads = (0..8).map { s ->
            val lon = 7.0 + speed * s / (METERS_PER_DEGREE * cos(Math.toRadians(50.0)))
            t.update(CourseFix(GeoPoint(50.0, lon), s * 1000L, accuracyM = 8f))
        }
        assertEquals(listOf(null, null, null, null), heads.take(4))
        assertEquals(90.0, heads[4]!!, 0.01)
        assertEquals(90.0, heads[8]!!, 0.01)
    }

    private companion object {
        /** Meter je Grad Breite (Erdradius 6 371 008,8 m wie TrackStats). */
        const val METERS_PER_DEGREE = 111_195.08
    }
}
