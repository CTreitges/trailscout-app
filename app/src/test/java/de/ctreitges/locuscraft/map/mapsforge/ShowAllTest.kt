package de.ctreitges.locuscraft.map.mapsforge

import android.Manifest
import android.app.Application
import android.os.Bundle
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.location.LocationController
import de.ctreitges.locuscraft.map.MapArea
import de.ctreitges.locuscraft.map.MapCamera
import de.ctreitges.locuscraft.map.MapPosition
import de.ctreitges.locuscraft.map.MapSource
import de.ctreitges.locuscraft.map.MapZoom
import de.ctreitges.locuscraft.map.RotationMode
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mapsforge.core.model.LatLong
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import kotlin.math.abs

/**
 * P2-ROUTEFIT: [MapCamera.showAll] mit dem echten Mapsforge-Motor. Wo die Linie danach liegt, sagt Mapsforge selbst
 * (`mapViewProjection`), nicht die eigene Rechnung.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h923dp-xxhdpi")
class ShowAllTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val here = GeoPoint(50.3356, 6.9475)
    private val loop = listOf(here, GeoPoint(50.38, 6.93), GeoPoint(50.39, 7.02), GeoPoint(50.35, 7.05), here)
    private lateinit var engine: MapsforgeEngine
    private lateinit var location: LocationController
    private lateinit var camera: MapCamera
    private val view get() = engine.view as GestureMapView

    @Before
    fun grantLocation() =
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    @After
    fun close() = engine.onDestroy()

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun build(bearing: Double = 0.0) {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        engine = MapsforgeEngine(activity, MapsforgeStage.ICON_PX, 72f)
        view.model.displayModel.setFixedTileSize(256) // je JVM gemerkt, sonst zählt die Reihenfolge der Testklassen (N20)
        val saved = Bundle().apply {
            putBoolean(LocationController.KEY_FOLLOWING, true)
            if (bearing != 0.0) putString(LocationController.KEY_ROTATION, RotationMode.FREE.name) // sonst dreht Folgen nach Norden
        }
        location = LocationController(activity, engine, saved) { null }
        camera = MapCamera(activity, engine, location)
        camera.showMap(MapSource.OpenAndroMaps(emptyList(), theme = null), moveCamera = false, restore = MapPosition(here, 15.0, bearing))
        activity.setContentView(view)
    }

    /** Gleiten und Zoomen laufen in einem eigenen Thread von Mapsforge (höchstens 800 ms). */
    private fun settle() {
        idle()
        Thread.sleep(1_200)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
    }

    /** Bildschirmpunkte von [points], mit Drehung. */
    private fun spots(points: List<GeoPoint>) =
        points.map { view.mapViewProjection.toPixels(LatLong(it.lat, it.lon), true) }.map { it.x to it.y }

    private fun assertInside(area: MapArea, name: String) {
        val spots = spots(loop)
        val where = "$name: $spots in $area, Karte ${view.width} × ${view.height}, ${engine.position()}"
        // Mapsforge rundet Drehung und Ecke auf ganze Bildpunkte.
        assertTrue(where, spots.all { (x, y) -> x >= area.left - 3 && x <= area.right + 3 && y >= area.top - 3 && y <= area.bottom + 3 })
        val used = maxOf(
            (spots.maxOf { it.first } - spots.minOf { it.first }) / (area.right - area.left),
            (spots.maxOf { it.second } - spots.minOf { it.second }) / (area.bottom - area.top),
        )
        assertTrue("unnötig klein, nutzt $used: $where", used > 0.49)
    }

    @Test
    fun theWholeLineLiesInTheFreeAreaAlsoOnATurnedMap() {
        for (bearing in listOf(0.0, 40.0, 200.0)) {
            build(bearing)
            settle()
            assertEquals("gedreht", bearing, engine.position()!!.bearing, 0.1)
            val area = MapArea(72, 350, view.width - 240, view.height - 700)
            camera.lineArea = area
            camera.showAll(loop)
            settle()
            assertInside(area, "$bearing°")
            assertEquals("Drehung bleibt", bearing, engine.position()!!.bearing, 0.1)
            assertFalse("Folgen zöge die Karte wieder weg", location.following)
            if (bearing != 200.0) engine.onDestroy()
        }
    }

    /** Ändert sich der Platz noch, bis die Karte losfährt, zählt der letzte Stand. */
    @Test
    fun theAreaIsReadWhenTheRideStarts() {
        build()
        settle()
        camera.lineArea = MapArea(0, 0, view.width, view.height)
        camera.showAll(loop)
        val late = MapArea(72, 900, view.width - 240, view.height - 72)
        camera.lineArea = late
        settle()
        assertInside(late, "zuletzt gemeldet")
    }

    @Test
    fun aShortLineStopsAtTheUsualZoom() {
        val short = listOf(here, GeoPoint(here.lat + 0.0002, here.lon + 0.0002))
        build()
        settle()
        camera.lineArea = MapArea(72, 350, view.width - 240, view.height - 700)
        camera.showAll(short)
        settle()
        val zoom = engine.position()!!.zoom
        assertTrue("Stufe $zoom", abs(zoom - MapCamera.JUMP_ZOOM) <= 0.5)
        // Gespeicherte Tour: weiter wie bisher so nah, wie die Karte kann.
        camera.showAll(short, closest = MapZoom.MAX)
        settle()
        val position = view.model.mapViewPosition
        assertEquals("Tour", position.zoomLevelMax, position.zoomLevel)
        assertTrue("näher als eine Route", engine.position()!!.zoom > zoom)
    }

    /** Noch nichts gemessen: Rand rundum wie bisher. */
    @Test
    fun withoutAMeasuredAreaTheEdgeCounts() {
        build()
        settle()
        camera.showAll(loop)
        settle()
        val edge = (MapCamera.CAMERA_PADDING_DP * app.resources.displayMetrics.density).toInt()
        assertInside(MapArea(edge, edge, view.width - edge, view.height - edge), "ohne Messung")
    }

    @Test
    fun theCameraIsReadyOnceTheMapIsPlaced() {
        build()
        assertFalse("lädt noch", camera.ready)
        idle()
        assertTrue("steht", camera.ready)
        camera.showMap(MapSource.OpenAndroMaps(emptyList(), theme = null), moveCamera = false)
        assertFalse("nächste Karte lädt", camera.ready)
        idle()
        assertTrue("steht wieder", camera.ready)
    }
}
