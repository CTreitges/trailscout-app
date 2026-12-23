package de.ctreitges.locuscraft.map.mapsforge

import android.Manifest
import android.app.Application
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.location.HeadingListener
import de.ctreitges.locuscraft.location.HeadingSensor
import de.ctreitges.locuscraft.location.LocationState
import de.ctreitges.locuscraft.map.MapRotation
import de.ctreitges.locuscraft.map.RotationMode
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mapsforge.core.model.LatLong
import org.mapsforge.core.model.MapPosition
import org.mapsforge.core.model.Rotation
import org.mapsforge.map.model.DisplayModel
import org.mapsforge.map.model.MapViewPosition
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.time.Duration
import kotlin.math.abs

/**
 * Standort auf der OpenAndroMaps-Karte (Mapsforge Teil 4): Die Karte folgt den Positionen des Standortdienstes, dreht
 * nach GPS-Kurs oder Kompass, Verschieben beendet das Folgen, die Zwei-Finger-Drehung macht „frei gedreht“. Mit echter
 * Mapsforge-Kameraposition; Positionen kommen über den (gefälschten) Standortdienst von Android, die Zeit läuft über
 * die Hauptschleife.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class MapsforgeLocationTest {
    /** Kompass-Sensor zum Anfassen: [turn] meldet eine Richtung. */
    private class FakeSensor : HeadingSensor {
        val listeners = mutableListOf<HeadingListener>()
        fun turn(deg: Float) = listeners.toList().forEach { it.onHeading(deg) }
        override fun addListener(listener: HeadingListener) { listeners += listener }
        override fun removeListener(listener: HeadingListener) { listeners -= listener }
        override val lastAccuracy: Int = 3
    }

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val position = MapViewPosition(DisplayModel())
    private val overlay = LocationOverlay(1f)
    private val sensor = FakeSensor()
    private val fixes = mutableListOf<Location>()
    private var flingStops = 0
    private val location = MapsforgeLocation(
        context = app,
        position = position,
        overlay = overlay,
        tileSize = 256,
        pivot = { 540f to 1200f },
        zoomOffset = { 1.0 },
        sensor = sensor,
        onFix = { fixes += it },
        stopFling = { flingStops++ },
    )
    private val following = mutableListOf<Boolean>()
    private val modes = mutableListOf<RotationMode>()
    private val start = GeoPoint(50.3300, 6.9400)

    @Before
    fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        val manager = shadowOf(app.getSystemService(LocationManager::class.java))
        manager.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        manager.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        position.setMapPosition(MapPosition(LatLong(50.3200, 6.9000), 16.toByte()), false)
    }

    @After
    fun tearDown() {
        location.release()
        position.destroy()
    }

    private fun turnOn(mode: RotationMode = RotationMode.NORTH_UP) {
        location.connect(mode, { modes += it }, { following += it })
        location.attach()
        location.setStarted(true)
        location.setEnabled(true, LocationState.STALE_AFTER_MS)
    }

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** Eine Position über den Standortdienst; [bearing] und [speed] wie vom GPS-Empfänger, null = ohne (Mock-GPS). */
    private fun fix(p: GeoPoint, provider: String = LocationManager.GPS_PROVIDER, bearing: Float? = null, speed: Float? = null, accuracy: Float = 5f) {
        val fix = Location(provider).apply {
            latitude = p.lat
            longitude = p.lon
            this.accuracy = accuracy
            time = System.currentTimeMillis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            bearing?.let { this.bearing = it }
            speed?.let { this.speed = it }
        }
        shadowOf(app.getSystemService(LocationManager::class.java)).simulateLocation(fix)
        pass(1100) // gut eine Sekunde bis zur nächsten Position: Gleiten (800 ms) und Drehen (300 ms) sind fertig
    }

    private fun center() = position.center.let { GeoPoint(it.latitude, it.longitude) }

    private fun bearing() = MapRotation.normalize(-position.rotation.degrees.toDouble())

    private fun assertBearing(expected: Double) {
        assertTrue("Karte bei ${bearing()}°, erwartet $expected°", abs(MapRotation.angleDiff(bearing(), expected)) < 0.01)
    }

    @Test
    fun attachedOnlyAfterTheMapIsShown() {
        assertFalse(location.isAttached)
        location.attach()
        assertTrue(location.isAttached)
    }

    @Test
    fun arrowShowsPositionAndAccuracyWithoutFollowing() {
        turnOn()
        val before = center()
        fix(start, accuracy = 12f)
        assertEquals(LocationOverlay.Marker(start.lat, start.lon, 12f, null, false), overlay.marker)
        assertEquals(start, location.lastPosition())
        assertNotNull(location.lastFixNanos())
        assertEquals(12f, location.lastFix()?.accuracyM)
        assertEquals("ohne Folgen bleibt die Karte stehen", before, center())
        assertEquals(1, fixes.size)
    }

    @Test
    fun followMovesTheMapOntoEveryFix() {
        turnOn()
        fix(start)
        location.follow()
        pass(1000)
        assertEquals(listOf(true), following)
        assertEquals(start, center())
        val next = GeoPoint(50.3303, 6.9406)
        fix(next)
        assertEquals(next, center())
    }

    @Test
    fun followWithoutFixWaitsForTheFirstOne() {
        turnOn()
        val before = center()
        location.follow()
        pass(1000)
        assertEquals(before, center())
        fix(start)
        assertEquals(start, center())
    }

    @Test
    fun followFromFarOutZoomsToHikingView() {
        position.setMapPosition(MapPosition(LatLong(51.0, 10.0), 7.toByte()), false) // App-Zoom 6: Deutschland
        turnOn()
        fix(start)
        location.follow()
        pass(1000)
        assertEquals("App-Zoom 15 = Mapsforge 16", 16, position.zoomLevel.toInt())
        assertEquals(start, center())
    }

    @Test
    fun followKeepsACloseZoom() {
        position.setMapPosition(MapPosition(LatLong(50.3200, 6.9000), 18.toByte()), false)
        turnOn()
        fix(start)
        location.follow()
        pass(1000)
        assertEquals(18, position.zoomLevel.toInt())
    }

    @Test
    fun panGestureEndsFollowing() {
        turnOn()
        fix(start)
        location.follow()
        pass(1000)
        location.onPanGesture()
        assertEquals(listOf(true, false), following)
        val moved = LatLong(50.3350, 6.9500)
        position.setCenter(moved) // der Finger hat die Karte verschoben
        fix(GeoPoint(50.3303, 6.9406))
        assertEquals("die nächste Position zieht die Karte nicht zurück", GeoPoint(moved.latitude, moved.longitude), center())
        assertEquals(GeoPoint(50.3303, 6.9406), location.lastPosition())
    }

    /** /code-review PR #42: der Schwung eines Wischers lief nach „Folgen“ weiter und zog die Karte wieder weg. */
    @Test
    fun followStopsTheFlingOfAPreviousSwipe() {
        turnOn()
        fix(start)
        location.follow()
        assertEquals(1, flingStops)
        location.onPanGesture()
        location.setRotation(RotationMode.COURSE_UP) // schaltet das Folgen wieder ein
        assertEquals(2, flingStops)
    }

    /** /code-review PR #42: die Messzeilen mit der Kartenmitte (= Standort) stehen nur auf Anforderung im Log. */
    @Test
    fun measurementLinesOnlyOnRequest() {
        turnOn()
        fix(start)
        location.follow()
        pass(1000)
        fix(GeoPoint(50.3303, 6.9406))
        location.onPanGesture()
        fix(GeoPoint(50.3306, 6.9412))
        assertEquals(emptyList<String>(), ShadowLog.getLogsForTag("TsFollow").map { it.msg })

        ShadowLog.setLoggable("TsFollow", Log.VERBOSE) // wie `adb shell setprop log.tag.TsFollow VERBOSE`
        location.follow()
        fix(GeoPoint(50.3309, 6.9418))
        val lines = ShadowLog.getLogsForTag("TsFollow").map { it.msg }
        assertTrue(lines.toString(), lines.any { it == "Folgen an" })
        assertTrue(lines.toString(), lines.any { it.startsWith("Kamera 50.3309000 6.9418000 ") })
    }

    @Test
    fun panGestureStopsARunningGlide() {
        turnOn()
        fix(start)
        location.follow()
        pass(200) // mitten im Gleiten
        location.onPanGesture()
        val stopped = center()
        pass(1000)
        assertEquals(stopped, center())
    }

    @Test
    fun courseUpTurnsTheMapWithTheGpsCourse() {
        turnOn(RotationMode.COURSE_UP)
        fix(start, bearing = 90f, speed = 1.5f)
        location.follow()
        pass(1000)
        fix(GeoPoint(50.3300, 6.9403), bearing = 90f, speed = 1.5f)
        assertBearing(90.0)
        assertEquals(GeoPoint(50.3300, 6.9403), center())
        assertEquals("Pfeil zeigt den Kurs", 90f, overlay.marker?.heading)
    }

    @Test
    fun courseFromMockGpsWithoutBearingComesFromTheTrack() {
        turnOn(RotationMode.COURSE_UP)
        location.follow()
        // Mock-GPS im Container liefert weder Tempo noch Kurs: 30 m je Sekunde genau nach Norden.
        for (i in 0..4) fix(GeoPoint(50.3300 + i * 0.00027, 6.9400))
        assertBearing(0.0)
        for (i in 1..6) fix(GeoPoint(50.3300 + 4 * 0.00027, 6.9400 + i * 0.00042)) // dann nach Osten
        assertTrue("Karte dreht dem Kurs nach Osten nach: ${bearing()}°", abs(MapRotation.angleDiff(bearing(), 90.0)) < 5.0)
    }

    /** Prüfer Runde 1: Erlaubnis wechselt bei sichtbarer App von „ungefähr“ auf „genau“ (Systemdialog, kein onStop). */
    @Test
    fun courseUpWorksAfterThePermissionBecomesPrecise() {
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        turnOn(RotationMode.COURSE_UP)
        location.follow()
        fix(start, bearing = 90f, speed = 1.5f)
        assertBearing(0.0) // nur „ungefähr“: vergröberte Positionen taugen nicht für den Kurs
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        location.setEnabled(true, LocationState.STALE_AFTER_MS) // LocationController.refreshAccess nach dem Dialog
        fix(GeoPoint(50.3300, 6.9403), bearing = 90f, speed = 1.5f)
        fix(GeoPoint(50.3300, 6.9406), bearing = 90f, speed = 1.5f)
        assertBearing(90.0)
        assertEquals(GeoPoint(50.3300, 6.9406), center())
    }

    @Test
    fun startsWithTheNewerOfTheLastKnownPositions() {
        val manager = shadowOf(app.getSystemService(LocationManager::class.java))
        val now = SystemClock.elapsedRealtimeNanos()
        fun known(provider: String, p: GeoPoint, ageS: Long) = Location(provider).apply {
            latitude = p.lat
            longitude = p.lon
            elapsedRealtimeNanos = now - ageS * 1_000_000_000L
        }
        val recent = GeoPoint(50.3400, 6.9600)
        manager.setLastKnownLocation(LocationManager.GPS_PROVIDER, known(LocationManager.GPS_PROVIDER, start, 600))
        manager.setLastKnownLocation(LocationManager.NETWORK_PROVIDER, known(LocationManager.NETWORK_PROVIDER, recent, 5))
        turnOn()
        assertEquals(recent, location.lastPosition())
        assertEquals("frisch genug fürs erste Folgen", false, overlay.marker?.stale)
    }

    @Test
    fun compassTurnsTheMapWithTheSensor() {
        turnOn(RotationMode.COMPASS)
        fix(start)
        location.follow()
        sensor.turn(135f)
        pass(500)
        assertBearing(135.0)
        assertEquals(135f, overlay.marker?.heading)
        sensor.turn(350f)
        pass(500)
        assertBearing(350.0)
    }

    @Test
    fun followTurnsAtOnceToTheKnownCompassHeading() {
        turnOn(RotationMode.COMPASS)
        fix(start)
        sensor.turn(135f) // ohne Folgen: die Karte bleibt, die Richtung ist bekannt
        pass(500)
        assertBearing(0.0)
        location.follow()
        pass(500) // kein neuer Sensorwert
        assertBearing(135.0)
    }

    @Test
    fun followTurnsAtOnceToTheKnownCourse() {
        turnOn(RotationMode.COURSE_UP)
        fix(start, bearing = 90f, speed = 1.5f) // ohne Folgen: der Kurs ist bekannt
        assertBearing(0.0)
        location.follow()
        pass(500) // keine neue Position
        assertBearing(90.0)
    }

    @Test
    fun choosingCourseUpWaitsForANewCourseInsteadOfTheCompass() {
        turnOn()
        fix(start)
        sensor.turn(135f) // Kompass bekannt, aber „Fahrtrichtung“ nimmt nur den neuen GPS-Kurs (PR #28)
        pass(500)
        location.setRotation(RotationMode.COURSE_UP)
        pass(1000)
        assertEquals(listOf(true), following)
        assertBearing(0.0)
    }

    @Test
    fun northUpShowsTheHeadingOnTheArrowButKeepsTheMap() {
        turnOn()
        fix(start)
        location.follow()
        sensor.turn(135f)
        pass(500)
        assertBearing(0.0)
        assertEquals(135f, overlay.marker?.heading)
    }

    @Test
    fun smallSensorJitterDoesNotRedraw() {
        turnOn(RotationMode.COMPASS)
        fix(start)
        location.follow()
        sensor.turn(100f)
        pass(500)
        sensor.turn(100.6f) // unter 1° (Karte) und unter 2° (Pfeil)
        pass(500)
        assertBearing(100.0)
        assertEquals(100f, overlay.marker?.heading)
    }

    @Test
    fun withoutFollowingTheSensorDoesNotTurnTheMap() {
        turnOn(RotationMode.COMPASS)
        fix(start)
        location.follow()
        pass(1000)
        location.stopFollowing()
        sensor.turn(135f)
        pass(500)
        assertBearing(0.0)
    }

    @Test
    fun rotateGestureMakesFreeAndKeepsFollowingThePosition() {
        turnOn(RotationMode.COMPASS)
        fix(start)
        location.follow()
        sensor.turn(135f)
        pass(500)
        location.onRotateGesture()
        assertEquals(RotationMode.FREE, location.rotation)
        assertEquals(listOf(RotationMode.FREE), modes)
        sensor.turn(200f)
        pass(500)
        assertBearing(135.0) // die Drehung gehört jetzt dem Nutzer
        val next = GeoPoint(50.3303, 6.9406)
        fix(next)
        assertEquals("die Position folgt weiter", next, center())
        assertEquals(listOf(true), following)
    }

    @Test
    fun northUpTurnsTheMapBack() {
        turnOn(RotationMode.COMPASS)
        fix(start)
        location.follow()
        sensor.turn(135f)
        pass(500)
        location.setRotation(RotationMode.NORTH_UP)
        pass(500)
        assertBearing(0.0)
        assertEquals(listOf(RotationMode.NORTH_UP), modes)
        sensor.turn(200f)
        pass(500)
        assertBearing(0.0)
    }

    /** „Norden oben“ gilt schon, die Karte liegt trotzdem schief: Die erneute Wahl richtet sie aus. */
    @Test
    fun northUpChosenAgainTurnsTheMapBack() {
        turnOn(RotationMode.NORTH_UP)
        position.rotation = Rotation(-40f, 0f, 0f)
        assertBearing(40.0)
        location.setRotation(RotationMode.NORTH_UP)
        pass(500)
        assertBearing(0.0)
    }

    @Test
    fun choosingCourseUpStartsFollowing() {
        turnOn()
        fix(start)
        location.setRotation(RotationMode.COURSE_UP)
        pass(1000)
        assertEquals(listOf(true), following)
        assertEquals(start, center())
    }

    @Test
    fun cameraSetToNorthLeavesFreeMode() {
        turnOn(RotationMode.FREE)
        location.onCameraNorthUp()
        assertEquals(RotationMode.NORTH_UP, location.rotation)
    }

    @Test
    fun touchEndBringsThePositionBackWhileFollowing() {
        turnOn()
        fix(start)
        location.follow()
        pass(1000)
        position.setCenter(LatLong(50.3301, 6.9402)) // Zoomen um zwei Finger hat die Mitte verschoben
        location.onTouchEnd()
        pass(1000)
        assertEquals(start, center())
    }

    @Test
    fun arrowTurnsGreyWithoutNewFixes() {
        turnOn()
        fix(start)
        assertEquals(false, overlay.marker?.stale)
        pass(LocationState.STALE_AFTER_MS)
        assertEquals(true, overlay.marker?.stale)
        fix(start)
        assertEquals(false, overlay.marker?.stale)
    }

    @Test
    fun gpsWinsOverNetworkPositions() {
        turnOn()
        fix(start)
        val coarse = GeoPoint(50.3400, 6.9600)
        fix(coarse, provider = LocationManager.NETWORK_PROVIDER, accuracy = 800f)
        assertEquals("Netzwerk-Position kurz nach GPS zählt nicht", start, location.lastPosition())
        pass(10_000)
        fix(coarse, provider = LocationManager.NETWORK_PROVIDER, accuracy = 800f)
        assertEquals(coarse, location.lastPosition())
    }

    @Test
    fun switchedOffThereIsNoArrowAndNoPosition() {
        turnOn()
        fix(start)
        location.follow()
        pass(1000)
        location.setEnabled(false, LocationState.STALE_AFTER_MS)
        assertNull(overlay.marker)
        assertNull(location.lastPosition())
        assertNull(location.lastFixNanos())
        assertEquals(listOf(true, false), following)
        location.follow()
        assertEquals("ohne Erlaubnis kein Folgen", listOf(true, false), following)
    }

    @Test
    fun inTheBackgroundNoPositionsArrive() {
        turnOn()
        fix(start)
        location.setStarted(false)
        assertTrue("Sensor abgemeldet", sensor.listeners.isEmpty())
        fix(GeoPoint(50.3303, 6.9406))
        assertEquals(start, location.lastPosition())
        location.setStarted(true)
        fix(GeoPoint(50.3303, 6.9406))
        assertEquals(GeoPoint(50.3303, 6.9406), location.lastPosition())
    }

    @Test
    fun positionsOutsideTheEarthAreIgnored() {
        turnOn()
        fix(start)
        location.follow()
        pass(1000)
        fix(GeoPoint(95.0, 6.94))
        assertEquals(start, location.lastPosition())
        assertEquals(start, center())
    }

    @Test
    fun accuracyCircleRadiusInPixels() {
        // Am Äquator ist die Welt 40 075 km breit: bei so vielen Bildpunkten wie Metern ist 1 m = 1 Bildpunkt.
        assertEquals(25f, LocationOverlay.accuracyRadiusPx(25f, 0.0, 40_075_016.686), 1e-3f)
        // Bei 60° Breite streckt Web-Mercator um den Faktor 2.
        assertEquals(50f, LocationOverlay.accuracyRadiusPx(25f, 60.0, 40_075_016.686), 1e-3f)
    }

    /**
     * Teil 5, Heap-Dump 08.12.: LocationManager hält angemeldete Zuhörer nach removeUpdates noch fest (Binder), und
     * über sie hing je Kartenwechsel eine beendete MainActivity. Nach release() erreicht ein festgehaltener Zuhörer
     * diesen Standort nicht mehr.
     */
    @Test
    fun releasedLocationIsForgottenByItsListeners() {
        turnOn()
        val manager = shadowOf(app.getSystemService(LocationManager::class.java))
        @Suppress("DEPRECATION") // Robolectric rät zu simulateLocation; hier geht es gerade um den festgehaltenen Zuhörer
        val held = manager.getLocationUpdateListeners(LocationManager.GPS_PROVIDER) +
            manager.getLocationUpdateListeners(LocationManager.NETWORK_PROVIDER)
        assertEquals(2, held.size)
        location.release()
        val before = fixes.size
        val late = Location(LocationManager.GPS_PROVIDER).apply {
            latitude = 50.4
            longitude = 7.0
            accuracy = 5f
            time = System.currentTimeMillis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        }
        held.forEach { it.onLocationChanged(late) }
        pass(100)
        assertEquals(before, fixes.size)
        assertNotEquals(GeoPoint(50.4, 7.0), location.lastPosition())
    }
}
