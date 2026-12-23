package de.ctreitges.locuscraft.recording

import de.ctreitges.locuscraft.library.TrackPointEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.DateFormat
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class LiveValuesTest {
    private fun p(northM: Double, segment: Int) =
        TrackPointEntity(trackId = 1, lat = 50.0 + northM / 111_195.0, lon = 7.0, timeMillis = 0, altitudeM = null, segment = segment)

    @Test
    fun distanceCountsOnlyWithinSegments() {
        // Abschnitt 0: 0 → 100 m, Pause, Abschnitt 1: 500 → 600 m (der Weg 100 → 500 während der Pause zählt nicht)
        val points = listOf(p(0.0, 0), p(100.0, 0), p(500.0, 1), p(600.0, 1))
        assertEquals(200.0, LiveValues.distanceMeters(points), 0.5)
        assertEquals(2, LiveValues.segments(points).size)
    }

    @Test
    fun emptyOrSinglePointIsZero() {
        assertEquals(0.0, LiveValues.distanceMeters(emptyList()), 0.0)
        assertEquals(0.0, LiveValues.distanceMeters(listOf(p(0.0, 0))), 0.0)
    }

    /** Bergauf für die große Anzeige: 100 m Anstieg zählen, der Sprung während der Pause nicht. */
    @Test
    fun ascentCountsClimbingWithinSegments() {
        val climb = (0..50).map { p(it * 20.0, 0).copy(altitudeM = 300.0 + it * 2) }
        val afterPause = (0..50).map { p(5_000.0 + it * 20.0, 1).copy(altitudeM = 900.0) }
        assertEquals(100.0, LiveValues.ascentMeters(climb + afterPause)!!, 5.0)
        assertEquals(0.0, LiveValues.ascentMeters(climb.reversed().mapIndexed { i, q -> p(i * 20.0, 0).copy(altitudeM = q.altitudeM) })!!, 0.5)
    }

    @Test
    fun ascentIsUnknownWithoutHeights() {
        assertNull(LiveValues.ascentMeters(emptyList()))
        assertNull(LiveValues.ascentMeters(listOf(p(0.0, 0), p(100.0, 0))))
    }

    @Test
    fun speedFromDistanceAndMovingTime() {
        assertEquals(4.8, LiveValues(durationMillis = 30 * 60_000, distanceM = 2_400.0).speedKmh, 1e-9)
        assertEquals(0.0, LiveValues(durationMillis = 0, distanceM = 50.0).speedKmh, 0.0)
    }

    @Test
    fun germanDisplayFormats() {
        assertEquals("0:05:07", LiveFormat.duration(307_000))
        assertEquals("2:00:00", LiveFormat.duration(7_200_000))
        assertEquals("850\u00A0m", LiveFormat.distance(850.4))
        assertEquals("2,35\u00A0km", LiveFormat.distance(2_349.0))
        assertEquals("4,8\u00A0km/h", LiveFormat.speed(4.8))
    }

    /**
     * N3: Der Standardname zeigte im englischen Container „22:50 AM“-Stil (DateFormat nach Geräte-Locale).
     * Mit englischer Geräte-Locale muss das neue Format trotzdem deutsch und 24 h sein.
     */
    @Test
    fun dateTimeIsAlways24HourGermanEvenWithEnglishDeviceLocale() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            val millis = ZonedDateTime.of(2026, 12, 1, 22, 50, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()
            // Gegenprobe: das alte Format (Teil 2) zeigt in dieser Lage AM/PM — genau der Fehler aus N3.
            val old = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }.format(Date(millis))
            assertTrue(old, old.contains("PM"))

            assertEquals("01.12.2026 22:50", LiveFormat.dateTime(millis, ZoneOffset.UTC))
            assertEquals("02.12.2026 07:05", LiveFormat.dateTime(millis + (8 * 60 + 15) * 60_000L, ZoneOffset.UTC))
        } finally {
            Locale.setDefault(before)
        }
    }
}
