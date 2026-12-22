package de.ctreitges.locuscraft.ui

import de.ctreitges.locuscraft.map.CourseFix
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.Random

/**
 * Wie oft steht eine falsche Zahl da? Zufallsfahrten mit unabhängigem Fehler je Position (68 % im Kreis der gemeldeten
 * Genauigkeit), gezählt je Sekunde am gezeigten Text. Probe des Prüfers aus TF-RIDEFIX, dazu die Gegenrichtung.
 */
class LiveSpeedErrorTest {
    /** Anteile in Prozent der Sekunden. */
    private class Share(val zero: Double, val moving: Double, val dash: Double)

    private class Case(
        val mps: Double,
        val accuracyM: Float,
        val everyS: IntRange,
        /** GPS mit Tempo bis zu dieser Sekunde, danach Positionen ohne Tempo. */
        val gpsUntil: Int = 60,
        val stopAt: Int = Int.MAX_VALUE,
        val countFrom: Int = 121,
    )

    private fun measure(name: String, case: Case): Share {
        val random = Random(5)
        var zero = 0
        var moving = 0
        var dash = 0
        repeat(RIDES) {
            val speed = LiveSpeed()
            var next = if (case.gpsUntil < 0) 0 else case.gpsUntil + 10
            for (t in 0..END_S) {
                val along = case.mps * minOf(t, case.stopAt)
                if (t <= case.gpsUntil) {
                    val now = if (t < case.stopAt) case.mps.toFloat() else 0f
                    speed.update(fix(along, 0.0, t, 5f, now))
                } else if (t >= next) {
                    next = t + case.everyS.first + random.nextInt(case.everyS.last - case.everyS.first + 1)
                    val sigma = case.accuracyM / 1.51
                    speed.update(fix(along + random.nextGaussian() * sigma, random.nextGaussian() * sigma, t, case.accuracyM, null))
                }
                if (t >= case.countFrom) when (LiveSpeed.number(speed.at(t * 1000L))) {
                    null -> dash++
                    "0" -> zero++
                    else -> moving++
                }
            }
        }
        fun percent(n: Int) = 100.0 * n / (zero + moving + dash)
        val share = Share(percent(zero), percent(moving), percent(dash))
        println(String.format(Locale.GERMANY, "%nMESSWERT %s: Tempo %.2f %%, 0 %.2f %%, – %.2f %% der Sekunden (%d Fahrten)", name, share.moving, share.zero, share.dash, RIDES))
        return share
    }

    private fun fix(north: Double, east: Double, second: Int, accuracyM: Float, speedMps: Float?) = CourseFix(
        GeoPoint(50.2 + north / METERS_PER_DEGREE, 6.8 + east / METERS_PER_DEGREE / 0.64),
        second * 1000L, accuracyM, speedMps, speedMps?.takeIf { it > 0 }?.let { 0f },
    )

    private fun atMostOnePercent(wrong: Map<String, Double>) =
        assertEquals("über 1 % der Sekunden falsch", emptyMap<String, Double>(), wrong.filterValues { it > 1.0 })

    /** Ziel 1: Halt nach 60 s, ab 60 s danach gezählt. */
    @Test
    fun standingAfterGpsLossShowsNoSpeed() = atMostOnePercent(
        listOf(20f, 50f, 150f).associate { m ->
            "$m m" to measure("Stand ohne GPS, ${m.toInt()} m", Case(7.0, m, 10..20, stopAt = 60)).moving
        },
    )

    /** Ziel 2: 25 km/h, das GPS fällt nach 60 s aus. */
    @Test
    fun ridingShowsNoZero() = atMostOnePercent(
        listOf(20f, 50f, 150f).associate { m ->
            "$m m" to measure("Fahrt 25 km/h, ${m.toInt()} m", Case(7.0, m, 10..20)).zero
        },
    )

    /** Auch wo gerechnet wird, stimmt die Zahl: gute Positionen ohne Tempo vom Empfänger, selten und jede Sekunde. */
    @Test
    fun goodPositionsGiveNoWrongNumber() {
        val wrong = mutableMapOf<String, Double>()
        for (m in listOf(5f, 8f, 10f)) for (every in listOf(1..1, 10..20)) {
            val where = "${m.toInt()} m alle ${every.first}–${every.last} s"
            wrong["Stand $where"] = measure("Stand, $where", Case(7.0, m, every, stopAt = 60)).moving
            wrong["Gehen $where"] = measure("Gehen 1,2 m/s, $where", Case(1.2, m, every)).zero
            wrong["Fahrt $where"] = measure("Fahrt 25 km/h, $where", Case(7.0, m, every)).zero
        }
        atMostOnePercent(wrong)
    }

    /** Gegenrichtung: Mit Tempo vom Empfänger steht immer eines da, im Stand immer die 0. */
    @Test
    fun receiverSpeedIsAlwaysShown() {
        for ((name, mps) in listOf("Rad 25 km/h" to 7.0, "Gehen 1,2 m/s" to 1.2)) {
            val share = measure("$name mit Empfänger-Tempo", Case(mps, 5f, 1..1, gpsUntil = END_S, countFrom = 0))
            assertEquals(name, 100.0, share.moving, 0.0)
        }
        val standing = measure("Stand mit Empfänger-Tempo", Case(7.0, 5f, 1..1, gpsUntil = END_S, stopAt = 60, countFrom = 60))
        assertEquals(100.0, standing.zero, 0.0)
    }

    /** Gegenrichtung: Gehen ohne Tempo vom Empfänger bei 5 m Genauigkeit, ab 30 s nach der ersten Position. */
    @Test
    fun walkingWithoutReceiverSpeedStillShowsASpeed() {
        val share = measure("Gehen 1,2 m/s ohne Empfänger-Tempo, 5 m jede Sekunde", Case(1.2, 5f, 1..1, gpsUntil = -1, countFrom = 30))
        assertTrue("Tempo nur in ${share.moving} % der Sekunden", share.moving >= 99.0)
    }

    private companion object {
        const val RIDES = 1500
        const val END_S = 660
        const val METERS_PER_DEGREE = 111_195.0
    }
}
