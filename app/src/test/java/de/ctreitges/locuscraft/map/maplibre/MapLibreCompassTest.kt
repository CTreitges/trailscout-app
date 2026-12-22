package de.ctreitges.locuscraft.map.maplibre

import android.hardware.SensorManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.location.HeadingEngine
import de.ctreitges.locuscraft.map.CourseFix
import de.ctreitges.locuscraft.map.HeadingSource
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.location.CompassEngine
import org.maplibre.android.location.CompassListener
import org.robolectric.annotation.Config

/**
 * Kette für MapLibres Standort-Komponente (Mapsforge Teil 1): MapLibres Kompass → [MapLibreCompassSensor] →
 * [HeadingEngine] → [HeadingCompass] → Zuhörer von MapLibre. Vorher war die HeadingEngine selbst MapLibres
 * CompassEngine; das Verhalten bleibt gleich.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class MapLibreCompassTest {
    /** MapLibres Kompass zum Anfassen: merkt sich Zuhörer, [turn] meldet eine Richtung. */
    private class FakeCompass : CompassEngine {
        val listeners = mutableListOf<CompassListener>()
        fun turn(deg: Float) = listeners.toList().forEach { it.onCompassChanged(deg) }
        fun accuracy(status: Int) = listeners.toList().forEach { it.onCompassAccuracyChange(status) }
        override fun addCompassListener(compassListener: CompassListener) { listeners += compassListener }
        override fun removeCompassListener(compassListener: CompassListener) { listeners -= compassListener }
        override fun getLastHeading(): Float = 0f
        override fun getLastAccuracySensorStatus(): Int = SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM
    }

    private val compass = FakeCompass()
    private val engine = HeadingEngine(MapLibreCompassSensor(compass))
    private val forMapLibre = HeadingCompass(engine)
    private val heard = mutableListOf<Float>()
    private val statuses = mutableListOf<Int>()
    private val listener = object : CompassListener {
        override fun onCompassChanged(userHeading: Float) { heard += userHeading }
        override fun onCompassAccuracyChange(compassStatus: Int) { statuses += compassStatus }
    }

    @Test
    fun sensorHeadingReachesMapLibreAndSensorIsOnlyUsedWhileNeeded() {
        assertTrue(compass.listeners.isEmpty())
        forMapLibre.addCompassListener(listener)
        assertEquals(1, compass.listeners.size)
        compass.turn(123f)
        compass.accuracy(SensorManager.SENSOR_STATUS_ACCURACY_LOW)
        assertEquals(listOf(123f), heard)
        assertEquals(listOf(SensorManager.SENSOR_STATUS_ACCURACY_LOW), statuses)
        assertEquals(123f, forMapLibre.lastHeading, 0f)
        assertEquals(SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM, forMapLibre.lastAccuracySensorStatus)
        forMapLibre.removeCompassListener(listener)
        assertTrue("ohne Zuhörer kein Sensor", compass.listeners.isEmpty())
        compass.turn(200f)
        assertEquals(listOf(123f), heard)
    }

    @Test
    fun courseSourceReachesMapLibreInsteadOfTheSensor() {
        forMapLibre.addCompassListener(listener)
        engine.source = HeadingSource.COURSE
        compass.turn(10f)
        engine.onLocation(CourseFix(GeoPoint(50.0, 7.0), 0L, accuracyM = 5f, speedMps = 1.5f, bearingDeg = 90f))
        assertEquals(listOf(90f), heard)
        assertEquals("GPS-Kurs gilt als genau", SensorManager.SENSOR_STATUS_ACCURACY_HIGH, forMapLibre.lastAccuracySensorStatus)
    }

    @Test
    fun removingAnUnknownListenerDoesNothing() {
        forMapLibre.removeCompassListener(listener)
        assertTrue(compass.listeners.isEmpty())
    }

    /** Review PR #39: derselbe Zuhörer zweimal angemeldet ließ eine Hülle hängen (Sensor lief nach dem Abmelden weiter). */
    @Test
    fun registeringTheSameListenerTwiceKeepsOneWrapper() {
        forMapLibre.addCompassListener(listener)
        forMapLibre.addCompassListener(listener)
        compass.turn(42f)
        assertEquals("nur einmal gemeldet", listOf(42f), heard)
        forMapLibre.removeCompassListener(listener)
        assertTrue("nach einmal Abmelden kein Sensor mehr", compass.listeners.isEmpty())
    }

    @Test
    fun sensorAdapterKeepsOneWrapperPerListener() {
        val sensor = MapLibreCompassSensor(compass)
        val headings = mutableListOf<Float>()
        val heading = object : de.ctreitges.locuscraft.location.HeadingListener {
            override fun onHeading(heading: Float) { headings += heading }
            override fun onAccuracy(status: Int) = Unit
        }
        sensor.addListener(heading)
        sensor.addListener(heading)
        assertEquals(1, compass.listeners.size)
        sensor.removeListener(heading)
        assertTrue(compass.listeners.isEmpty())
    }
}
