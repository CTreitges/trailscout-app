package de.ctreitges.locuscraft.ui

import de.ctreitges.locuscraft.map.CourseFix
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Kein altes Tempo: Ein Tempo gilt höchstens 30 s ab seiner letzten Messung, egal wie frisch die Position ist.
 * Wie oft eine falsche Zahl dasteht, misst [LiveSpeedErrorTest].
 */
class LiveSpeedTest {
    private fun fix(meters: Double, ms: Long, accuracyM: Float = 5f, speedMps: Float? = null) =
        CourseFix(GeoPoint(50.2 + meters / METERS_PER_DEGREE, 6.8), ms, accuracyM, speedMps, speedMps?.let { 0f })

    /** Fährt 7 m/s bis [stopAt], GPS mit Tempo bis [gpsUntil], danach Netzwerk-Positionen ohne Tempo. Gezeigtes Tempo je Sekunde. */
    private fun ride(accuracyM: Float, jitterM: Double, everyS: Int, stopAt: Int, end: Int = 720, gpsUntil: Int = 60): List<Double?> {
        val speed = LiveSpeed()
        var network = 0
        return (0..end).map { t ->
            val along = 7.0 * minOf(t, stopAt)
            if (t <= gpsUntil) {
                speed.update(fix(along, t * 1000L, speedMps = 7f))
            } else if (t >= gpsUntil + 10 && (t - gpsUntil - 10) % everyS == 0) {
                val noise = if (network++ % 2 == 0) jitterM / 2 else -jitterM / 2
                speed.update(fix(along + noise, t * 1000L, accuracyM))
            }
            speed.at(t * 1000L)
        }
    }

    /**
     * Probe des Prüfers (TF-RIDE, Runde 2): 25 km/h, GPS weg nach 60 s, dann Halt; WLAN- und Funkzellen-Positionen laufen
     * weiter. Vorher blieb das Tempo im Stand 39 s bis über 11 min stehen. Aus so ungenauen Positionen wird nichts gerechnet:
     * Nach dem letzten GPS-Tempo steht höchstens 30 s eine Zahl da.
     */
    @Test
    fun noOldSpeedAfterGpsLossAndStop() {
        val tooOld = mutableListOf<String>()
        for ((accuracy, jitter) in listOf(20f to 10.0, 50f to 30.0, 150f to 100.0, 500f to 200.0)) for (every in listOf(10, 20)) for (stop in listOf(60, 120, 180, 240)) {
            val shown = ride(accuracy, jitter, every, stop)
            val old = shown.indices.filter { t -> t > 90 && shown[t] != null }
            if (old.isNotEmpty()) tooOld += "$accuracy m alle $every s, Halt nach $stop s: ${shown[old.last()]} m/s noch ${old.last() - stop} s nach dem Halt"
        }
        assertEquals(emptyList<String>(), tooOld)
    }

    @Test
    fun speedLastsExactlyThirtySeconds() {
        val speed = LiveSpeed()
        speed.update(fix(0.0, 1_000, speedMps = 7f))
        assertEquals(7.0, speed.at(1_000)!!, 1e-6)
        assertEquals(7.0, speed.at(31_000)!!, 1e-6)
        assertNull(speed.at(31_001))
    }

    /** Dieselbe Grenze für ein aus dem Weg gerechnetes Tempo; weitere Positionen ohne neues Tempo verlängern sie nicht. */
    @Test
    fun positionsWithoutSpeedDoNotExtendTheDeadline() {
        val speed = LiveSpeed()
        speed.update(fix(0.0, 0, accuracyM = 8f))
        speed.update(fix(140.0, 20_000, accuracyM = 8f))
        for (second in 25..50 step 5) speed.update(fix(155.0, second * 1000L, accuracyM = 8f))
        assertEquals(7.0, speed.at(50_000)!!, 0.05)
        assertNull(speed.at(50_001))
    }

    /** Ein Schnitt über mehr als 30 s ist kein Tempo von jetzt. */
    @Test
    fun averageOverMoreThanThirtySecondsIsNoMeasurement() {
        fun after(ms: Long) = LiveSpeed().run {
            update(fix(0.0, 0, accuracyM = 8f))
            update(fix(20.0, 15_000, accuracyM = 8f))
            update(fix(210.0, ms, accuracyM = 8f))
            at(ms)
        }
        assertEquals(7.0, after(30_000)!!, 0.05)
        assertNull(after(30_001))
    }

    /** Nur „ungefähr“ erlaubt: alle 10 min eine Position, 5,6 km weiter. */
    @Test
    fun approximatePositionsNeverGiveASpeed() {
        val speed = LiveSpeed()
        for (i in 0..5) {
            speed.update(fix(i * 5_600.0, i * 600_000L, accuracyM = 2_000f))
            for (later in listOf(0L, 10_000L, 599_000L)) assertNull(speed.at(i * 600_000L + later))
        }
    }

    /** Tunnel: Das Tempo verschwindet nach 30 s und ist mit dem ersten GPS-Tempo sofort wieder da. */
    @Test
    fun tunnelHidesTheSpeedUntilGpsReturns() {
        val speed = LiveSpeed()
        for (s in 0L..10L) speed.update(fix(7.0 * s, s * 1000, speedMps = 7f))
        assertEquals(7.0, speed.at(40_000)!!, 1e-6)
        assertNull(speed.at(41_000))
        speed.update(fix(700.0, 100_000, accuracyM = 30f))
        assertNull("Schnitt über den Tunnel", speed.at(100_000))
        speed.update(fix(705.0, 101_000, speedMps = 5f))
        assertEquals(5.0, speed.at(101_000)!!, 1e-6)
    }

    /** Ohne Tempo vom Empfänger, 3,6 km/h bei 5 m Genauigkeit: Nach dem ersten Stück Weg steht immer ein Tempo da. */
    @Test
    fun slowWalkingWithoutReceiverSpeedKeepsASpeed() {
        val speed = LiveSpeed()
        for (s in 0L..300L) {
            speed.update(fix(1.0 * s, s * 1000))
            if (s >= 18) assertEquals("nach $s s", 1.0, speed.at(s * 1000)!!, 0.1)
        }
    }

    @Test
    fun standingShowsZeroWhileMeasured() {
        val receiver = LiveSpeed()
        for (s in 0L..120L) {
            receiver.update(fix(0.0, s * 1000, speedMps = 0f))
            assertEquals(0.0, receiver.at(s * 1000)!!, 1e-9)
        }
        assertNull("ohne neue Messung gilt auch die 0 nicht weiter", receiver.at(150_001))
        val computed = LiveSpeed()
        for (s in 0L..120L) {
            computed.update(fix(if (s % 2 == 0L) 2.0 else 0.0, s * 1000))
            if (s >= 14) assertEquals("nach $s s", 0.0, computed.at(s * 1000)!!, 1e-9)
        }
    }

    /** Funkzellen-Positionen zwischen genauen Positionen ändern die Zahl nicht. */
    @Test
    fun poorPositionsInBetweenAreIgnored() {
        val speed = LiveSpeed()
        for (s in 0L..120L) {
            speed.update(fix(7.0 * s, s * 1000))
            if (s % 5 == 0L) speed.update(fix(7.0 * s + 400, s * 1000 + 500, accuracyM = 150f))
            if (s >= 5) assertEquals("nach $s s", 7.0, speed.at(s * 1000 + 500)!!, 0.05)
        }
    }

    /** Befund aus TF-RIDEFIX: Das Netz meldet beim Fahren 30 s lang dieselbe Stelle. Das ist kein Stand. */
    @Test
    fun sameNetworkSpotWhileRidingIsNoZero() {
        val speed = LiveSpeed()
        for (t in 0L..300L) {
            if (t <= 60) {
                speed.update(fix(7.0 * t, t * 1000, speedMps = 7f))
            } else if (t % 4 == 0L) {
                speed.update(fix(7.0 * (t / 30 * 30), t * 1000, accuracyM = 20f))
            }
            assertNotEquals("nach $t s", "0", LiveSpeed.number(speed.at(t * 1000)))
        }
    }

    /** Grenze: 8 m zählen, darüber und ohne Angabe nicht. */
    @Test
    fun onlyPrecisePositionsCount() {
        fun after(accuracyM: Float?) = LiveSpeed().run {
            for (s in 0L..10L) update(fix(7.0 * s, s * 1000).copy(accuracyM = accuracyM))
            at(10_000)
        }
        assertEquals(7.0, after(8f)!!, 0.05)
        assertNull(after(8.1f))
        assertNull(after(null))
    }

    /** Zwei Positionen im Abstand von 10 min ergeben ein Mittel über 10 min, kein Tempo von jetzt. */
    @Test
    fun speedAcrossALongGapIsUnknown() {
        val speed = LiveSpeed()
        speed.update(fix(0.0, 0))
        speed.update(fix(5_560.0, 600_000))
        assertNull(speed.at(600_000))
        speed.update(fix(5_560.0, 601_000))
        assertNull(speed.at(601_000))
        speed.update(fix(5_582.2, 606_000))
        assertEquals(3.7, speed.at(606_000)!!, 0.1)
    }

    /** Die Zahl für beide Seiten; unbrauchbare Werte gelten als unbekannt. */
    @Test
    fun numberIsTheSameForEveryScreen() {
        assertEquals(listOf("0", "1,0", "9,9", "10", "25"), listOf(0.94, 1.01, 9.94, 9.96, 25.2).map { LiveSpeed.number(it / 3.6) })
        for (unusable in listOf(null, Double.NaN, Double.POSITIVE_INFINITY, -1.0)) assertNull(LiveSpeed.number(unusable))
    }

    private companion object {
        const val METERS_PER_DEGREE = 111_195.0
    }
}
