package de.ctreitges.locuscraft.location

import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.map.CourseFix
import de.ctreitges.locuscraft.map.HeadingSource
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Richtungsquelle für den Kartenmotor (M3b R2 „Modi“): Sensor oder GPS-Kurs je nach Quelle, Sensor nur angemeldet,
 * solange jemand zuhört, und kein alter Kurs nach dem Zurückschalten auf „Fahrtrichtung“ (Review PR #28).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class HeadingEngineTest {
    /** Kompass-Sensor zum Anfassen: merkt sich Zuhörer, [turn] meldet eine Richtung. */
    private class FakeSensor : HeadingSensor {
        val listeners = mutableListOf<HeadingListener>()
        fun turn(deg: Float) = listeners.toList().forEach { it.onHeading(deg) }
        override fun addListener(listener: HeadingListener) { listeners += listener }
        override fun removeListener(listener: HeadingListener) { listeners -= listener }
        override val lastAccuracy: Int = 2
    }

    private val sensor = FakeSensor()
    private val engine = HeadingEngine(sensor)
    private val heard = mutableListOf<Float>()
    private val listener = object : HeadingListener {
        override fun onHeading(heading: Float) { heard += heading }
        override fun onAccuracy(status: Int) = Unit
    }

    private fun moving(second: Int, bearing: Float) =
        CourseFix(GeoPoint(50.0, 7.0), second * 1000L, accuracyM = 5f, speedMps = 1.5f, bearingDeg = bearing)

    @Test
    fun sensorIsPassedThroughAndOnlyListenedToWhileNeeded() {
        assertTrue(sensor.listeners.isEmpty())
        engine.addListener(listener)
        assertEquals(1, sensor.listeners.size)
        sensor.turn(123f)
        assertEquals(listOf(123f), heard)
        assertEquals(123f, engine.lastHeading, 0f)
        engine.removeListener(listener)
        assertTrue(sensor.listeners.isEmpty())
    }

    @Test
    fun courseSourceIgnoresSensorAndFollowsGps() {
        engine.addListener(listener)
        engine.source = HeadingSource.COURSE
        sensor.turn(10f)
        engine.onLocation(moving(0, 90f))
        assertEquals(listOf(90f), heard)
    }

    @Test
    fun sensorSourceIgnoresGpsCourse() {
        engine.addListener(listener)
        engine.onLocation(moving(0, 90f))
        assertTrue(heard.isEmpty())
    }

    @Test
    fun currentHeadingBelongsToTheCurrentSourceOnly() {
        engine.addListener(listener)
        assertNull("noch nichts gemeldet", engine.currentHeading)
        sensor.turn(123f)
        assertEquals(123f, engine.currentHeading)
        engine.source = HeadingSource.COURSE
        assertNull("der Kompass gilt nicht als Kurs", engine.currentHeading)
        engine.onLocation(moving(0, 90f))
        assertEquals(90f, engine.currentHeading)
        engine.source = HeadingSource.SENSOR
        assertNull("der Kurs gilt nicht als Kompass", engine.currentHeading)
        assertEquals("lastHeading bleibt für MapLibre", 90f, engine.lastHeading, 0f)
    }

    /** Prüfer PR #50: nach einer Pause (Sensor abgemeldet) keine Richtung von vorher für „Folgen“. */
    @Test
    fun pauseForgetsTheCurrentHeading() {
        engine.addListener(listener)
        sensor.turn(123f)
        engine.removeListener(listener)
        engine.addListener(listener)
        assertNull(engine.currentHeading)
        sensor.turn(200f)
        assertEquals(200f, engine.currentHeading)
    }

    @Test
    fun switchingBackToCourseStartsFreshWithoutOldCourse() {
        engine.addListener(listener)
        engine.source = HeadingSource.COURSE
        engine.onLocation(moving(0, 90f)) // nach Osten
        engine.source = HeadingSource.SENSOR
        heard.clear()
        engine.source = HeadingSource.COURSE // viel später, inzwischen nach Norden unterwegs
        assertTrue("kein alter Kurs beim Umschalten: $heard", heard.isEmpty())
        engine.onLocation(moving(1800, 0f))
        assertEquals("neuer Kurs ohne Glättung mit dem alten", listOf(0f), heard)
    }
}
