package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.LiveSpeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Tempo für den Kompass-Bildschirm (M3b Teil 2): vom Empfänger, sonst aus dem Weg (Mock-GPS liefert kein Tempo);
 * im Stand kein Schein-Tempo aus springenden Positionen, nach längerem Stand 0.
 */
class CourseSpeedTest {
    private companion object {
        const val METERS_PER_DEGREE = 111_195.08
    }

    private val here = GeoPoint(50.0, 7.0)

    private fun north(second: Int, meters: Double, accuracy: Float = 8f, speed: Float? = null) = CourseFix(
        GeoPoint(here.lat + meters / METERS_PER_DEGREE, here.lon),
        second * 1000L,
        accuracyM = accuracy,
        speedMps = speed,
    )

    @Test
    fun unknownBeforeMovement() {
        val t = LiveSpeed()
        t.update(north(0, 0.0))
        assertNull(t.at(0))
    }

    @Test
    fun receiverSpeedWins() {
        val t = LiveSpeed()
        t.update(north(0, 0.0, speed = 3.2f))
        assertEquals(3.2, t.at(0)!!, 1e-6)
    }

    @Test
    fun computedFromWayAtFifteenKmh() {
        val t = LiveSpeed()
        val v = 15 / 3.6
        (0..10).forEach { t.update(north(it, v * it)) }
        assertEquals(v, t.at(10_000)!!, 0.05)
    }

    @Test
    fun jitterInStandDoesNotShowSpeed() {
        val t = LiveSpeed()
        // Position springt ±6 m (unter 2 × 8 m Genauigkeit): kein Tempo, nach > 20 s Stand 0.
        (0..30).forEach { t.update(north(it, if (it % 2 == 0) 0.0 else 6.0)) }
        assertEquals(0.0, t.at(30_000)!!, 1e-9)
    }

    @Test
    fun receiverSpeedDoesNotLingerWhenFixesLoseIt() {
        // Review PR #29: Rad mit 15 km/h (Empfänger-Tempo), dann Positionen ohne Tempo im Stand.
        val t = LiveSpeed()
        t.update(north(0, 0.0, speed = 4.2f))
        t.update(north(1, 0.0))
        assertNull(t.at(1_000))
    }

    @Test
    fun stoppingDropsToZero() {
        val t = LiveSpeed()
        val v = 15 / 3.6
        (0..10).forEach { t.update(north(it, v * it)) }
        (11..60).forEach {
            t.update(north(it, v * 10))
            // Spätestens 30 s nach dem Halt ist das Fahrtempo weg, bis zur 0 darf „unbekannt“ dastehen.
            if (it > 40) assertEquals("nach $it s", 0.0, t.at(it * 1000L) ?: 0.0, 1e-9)
        }
        assertEquals(0.0, t.at(60_000)!!, 1e-9)
    }
}
