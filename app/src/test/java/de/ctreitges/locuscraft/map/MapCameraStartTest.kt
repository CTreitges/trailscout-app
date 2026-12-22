package de.ctreitges.locuscraft.map

import android.Manifest
import android.app.Application
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.view.View
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.location.LocationController
import de.ctreitges.locuscraft.location.MapLocation
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.lang.reflect.Proxy

/**
 * TF-MAPCORE M3: Kaltstart über [MapCamera] — die Karte geht dort auf, wo der Nutzer zuletzt war, sonst an der letzten
 * bekannten Position; ein Kartenwechsel danach folgt weiter der Sprung-Regel. Der Kartenmotor ist eine Attrappe, die
 * sich nur die Kamera merkt.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class MapCameraStartTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).create().get()
    private val eifel = MapSource.Pmtiles(File("eifel.pmtiles"), MapBounds(west = 5.85, south = 49.85, east = 7.45, north = 50.85))
    private val harz = MapSource.Pmtiles(File("harz.pmtiles"), MapBounds(west = 10.0, south = 51.5, east = 11.4, north = 52.0))
    private val summit = GeoPoint(50.38611, 7.01111)
    private val nuerburg = GeoPoint(50.3356, 6.9475)

    /** Ansicht des Kartenmotors; frisch gestartet auf 0°/0°. */
    private var view = MapPosition(GeoPoint(0.0, 0.0), 0.0)

    /** false = die Karte lädt noch (`onMapLoaded` kommt nicht). */
    private var loads = true

    private inline fun <reified T> fake(crossinline answer: (String, Array<Any?>) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
            answer(method.name, args ?: emptyArray()) ?: if (method.returnType == Boolean::class.javaPrimitiveType) false else null
        } as T

    private val mapLocation = fake<MapLocation> { _, _ -> null }

    @Suppress("UNCHECKED_CAST")
    private fun engine() = fake<MapEngine> { name, args ->
        when (name) {
            "getView" -> View(app)
            "getLocation" -> mapLocation
            "getKind" -> MapKind.PMTILES
            "position" -> view
            "moveTo" -> { view = MapPosition(args[0] as GeoPoint, args[1] as Double); null }
            "setPosition" -> { view = args[0] as MapPosition; null }
            "showMap" -> { if (loads) (args[1] as () -> Unit)(); null }
            else -> null
        }
    }

    /** Wie ein neuer Prozess: Kamera auf 0°/0°, neue Kartenansicht. */
    private fun coldStart(): MapCamera {
        view = MapPosition(GeoPoint(0.0, 0.0), 0.0)
        val engine = engine()
        return MapCamera(activity, engine, LocationController(activity, engine, null) { null })
    }

    private fun lastKnown(point: GeoPoint) {
        val manager = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        shadowOf(manager).setLastKnownLocation(
            LocationManager.GPS_PROVIDER,
            Location(LocationManager.GPS_PROVIDER).apply { latitude = point.lat; longitude = point.lon; elapsedRealtimeNanos = 1 },
        )
    }

    @Before
    fun grantLocation() = shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)

    @Test
    fun mapOpensWhereTheUserLeftIt() {
        coldStart().apply {
            showMap(eifel, moveCamera = true)
            view = MapPosition(summit, 16.0, bearing = 40.0) // dorthin geschoben und gedreht
            saveView()
        }
        lastKnown(nuerburg)
        coldStart().showMap(eifel, moveCamera = true)
        assertEquals(MapPosition(summit, 16.0), view)
    }

    @Test
    fun firstStartOpensAtTheLastKnownPosition() {
        lastKnown(nuerburg)
        coldStart().showMap(eifel, moveCamera = true)
        assertEquals(MapPosition(nuerburg, 15.0), view)
    }

    /** Kartenwechsel im laufenden Betrieb: die gemerkte Ansicht von früher zählt nicht mehr. */
    @Test
    fun laterMapChangeStillJumpsToTheNewMap() {
        LastMapView.save(app, MapPosition(summit, 16.0))
        val camera = coldStart()
        camera.showMap(eifel, moveCamera = true)
        camera.showMap(harz, moveCamera = true)
        assertEquals(10.7, view.center!!.lon, 1e-6)
        camera.showMap(eifel, moveCamera = true)
        assertEquals(6.65, view.center!!.lon, 1e-6)
    }

    /** Neuaufbau nach dem Drehen: die Ansicht kommt aus dem Bundle, nicht aus den Einstellungen. */
    @Test
    fun rebuildKeepsTheRestoredView() {
        LastMapView.save(app, MapPosition(summit, 16.0))
        val restored = MapPosition(nuerburg, 14.0, bearing = 30.0)
        coldStart().showMap(eifel, moveCamera = false, restore = restored)
        assertEquals(restored, view)
    }

    /** App sofort wieder weg, bevor die Karte steht: 0°/0° darf die gemerkte Ansicht nicht überschreiben. */
    @Test
    fun leavingBeforeTheMapIsLoadedKeepsTheSavedView() {
        LastMapView.save(app, MapPosition(summit, 16.0))
        loads = false
        coldStart().apply { showMap(eifel, moveCamera = true); saveView() }
        assertEquals(MapPosition(summit, 16.0), LastMapView.load(app))
    }

    @Test
    fun withoutAMapNothingIsSaved() {
        coldStart().saveView()
        assertNull(LastMapView.load(app))
    }
}
