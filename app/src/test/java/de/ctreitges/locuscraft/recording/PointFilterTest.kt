package de.ctreitges.locuscraft.recording

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PointFilterTest {
    // Nach Norden: 0,00001° Breite ≈ 1,11 m
    private fun at(northM: Double, timeMs: Long, accuracy: Float? = 5f) =
        Sample(lat = 50.0 + northM / 111_195.0, lon = 7.0, timeMillis = timeMs, accuracyM = accuracy)

    @Test
    fun firstPointIsAlwaysWritten() {
        assertTrue(PointFilter.accept(null, at(0.0, 0), RecordingProfile.WALK))
    }

    @Test
    fun walkNeedsFiveMetresAndThreeSeconds() {
        val last = at(0.0, 0)
        assertTrue(PointFilter.accept(last, at(5.5, 3_000), RecordingProfile.WALK))
        assertFalse("zu nah", PointFilter.accept(last, at(4.0, 10_000), RecordingProfile.WALK))
        assertFalse("zu früh", PointFilter.accept(last, at(20.0, 2_999), RecordingProfile.WALK))
    }

    @Test
    fun bikeNeedsTenMetresAndTwoSeconds() {
        val last = at(0.0, 0)
        assertTrue(PointFilter.accept(last, at(10.5, 2_000), RecordingProfile.BIKE))
        assertFalse("zu nah", PointFilter.accept(last, at(8.0, 5_000), RecordingProfile.BIKE))
        assertFalse("zu früh", PointFilter.accept(last, at(30.0, 1_999), RecordingProfile.BIKE))
    }

    @Test
    fun sameStepPassesWalkButNotBike() {
        val last = at(0.0, 0)
        val next = at(7.0, 3_000)
        assertTrue(PointFilter.accept(last, next, RecordingProfile.WALK))
        assertFalse(PointFilter.accept(last, next, RecordingProfile.BIKE))
    }

    @Test
    fun inaccuratePositionIsDroppedEvenAsFirstPoint() {
        assertFalse(PointFilter.accept(null, at(0.0, 0, accuracy = 80f), RecordingProfile.WALK))
        assertTrue(PointFilter.accept(null, at(0.0, 0, accuracy = PointFilter.MAX_ACCURACY_M), RecordingProfile.WALK))
        assertTrue("ohne Genauigkeitsangabe", PointFilter.accept(null, at(0.0, 0, accuracy = null), RecordingProfile.WALK))
    }

    @Test
    fun standingStillWritesNoPoints() {
        val last = at(0.0, 0)
        assertFalse(PointFilter.accept(last, at(1.0, 600_000), RecordingProfile.WALK))
    }
}
