package de.ctreitges.locuscraft.location

import android.location.Location
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.location.MapLocation.Companion.toCourseFix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Android-Position → Kurs-Eingabe (M3b R2 „Stillstand“): Tempo und Kurs nur, wenn der Empfänger sie liefert — sonst
 * rechnet [de.ctreitges.locuscraft.map.CourseTracker] aus dem Weg (Mock-GPS liefert keine).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class CourseFixTest {
    @Test
    fun mockPositionWithoutSpeedLeavesSpeedAndBearingOpen() {
        val l = Location("gps").apply {
            latitude = 50.3
            longitude = 6.9
            accuracy = 8f
            elapsedRealtimeNanos = 12_000_000_000
        }
        val fix = l.toCourseFix()
        assertEquals(50.3, fix.point.lat, 0.0)
        assertEquals(6.9, fix.point.lon, 0.0)
        assertEquals(12_000L, fix.timeMs)
        assertEquals(8f, fix.accuracyM!!, 0f)
        assertNull(fix.speedMps)
        assertNull(fix.bearingDeg)
    }

    @Test
    fun receiverSpeedAndBearingAreTaken() {
        val l = Location("gps").apply {
            latitude = 50.3
            longitude = 6.9
            speed = 1.2f
            bearing = 135f
        }
        val fix = l.toCourseFix()
        assertEquals(1.2f, fix.speedMps!!, 0f)
        assertEquals(135f, fix.bearingDeg!!, 0f)
        assertNull(fix.accuracyM)
    }
}
