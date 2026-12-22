package de.ctreitges.locuscraft.location

import android.hardware.SensorManager
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Kompass-Sensor der App als Richtungsgeber für Kartenmotoren ohne eigenen Kompass (Mapsforge Teil 4): läuft nur,
 * solange jemand zuhört, reicht Richtung und „ungenau“ weiter.
 */
class CompassHeadingSensorTest {
    private var onReading: ((Double, Boolean) -> Unit)? = null
    private var starts = 0
    private var stops = 0
    private val sensor = CompassHeadingSensor(
        start = {
            starts++
            onReading = it
        },
        stop = {
            stops++
            onReading = null
        },
    )

    private class Heard : HeadingListener {
        val headings = mutableListOf<Float>()
        val accuracies = mutableListOf<Int>()
        override fun onHeading(heading: Float) { headings += heading }
        override fun onAccuracy(status: Int) { accuracies += status }
    }

    @Test
    fun sensorRunsOnlyWhileSomeoneListens() {
        val a = Heard()
        val b = Heard()
        sensor.addListener(a)
        sensor.addListener(b)
        sensor.addListener(a) // doppelt angemeldet zählt einmal
        assertEquals(1, starts)
        sensor.removeListener(a)
        assertEquals(0, stops)
        sensor.removeListener(a) // schon abgemeldet
        assertEquals(0, stops)
        sensor.removeListener(b)
        assertEquals(1, stops)
    }

    @Test
    fun headingReachesEveryListener() {
        val a = Heard()
        val b = Heard()
        sensor.addListener(a)
        sensor.addListener(b)
        onReading?.invoke(123.5, false)
        assertEquals(listOf(123.5f), a.headings)
        assertEquals(listOf(123.5f), b.headings)
        assertEquals("genau ist der Ausgangswert und wird nicht eigens gemeldet", emptyList<Int>(), a.accuracies)
    }

    @Test
    fun unreliableIsReportedOnceWhenItChanges() {
        val a = Heard()
        sensor.addListener(a)
        onReading?.invoke(10.0, true)
        onReading?.invoke(11.0, true)
        assertEquals(listOf(SensorManager.SENSOR_STATUS_UNRELIABLE), a.accuracies)
        assertEquals(SensorManager.SENSOR_STATUS_UNRELIABLE, sensor.lastAccuracy)
        onReading?.invoke(12.0, false)
        assertEquals(listOf(SensorManager.SENSOR_STATUS_UNRELIABLE, SensorManager.SENSOR_STATUS_ACCURACY_HIGH), a.accuracies)
        assertEquals(listOf(10f, 11f, 12f), a.headings)
    }
}
