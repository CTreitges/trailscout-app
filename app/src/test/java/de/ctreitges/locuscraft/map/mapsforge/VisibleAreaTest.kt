package de.ctreitges.locuscraft.map.mapsforge

import android.Manifest
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.area.AreaRegion
import de.ctreitges.locuscraft.map.MapPosition
import de.ctreitges.locuscraft.map.RotationMode
import de.ctreitges.locuscraft.map.WebMercator
import de.ctreitges.locuscraft.share.GeoBox
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.area.AreaFinder
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mapsforge.core.model.LatLong
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** P2-AREASHEET: Sichtbarer Ausschnitt und „Näher heran“ mit dem echten Mapsforge-Motor; wo etwas liegt, sagt Mapsforge selbst. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h923dp-xxhdpi")
class VisibleAreaTest {
    private val here = GeoPoint(50.3356, 6.9475)
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val engine = MapsforgeEngine(activity, MapsforgeStage.ICON_PX, 72f)
    private val view = engine.view as GestureMapView

    @After
    fun close() = engine.onDestroy()

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun show(zoom: Double, bearing: Double = 0.0) {
        view.model.displayModel.setFixedTileSize(256) // je JVM gemerkt, sonst zählt die Reihenfolge der Testklassen (N20)
        if (view.parent == null) activity.setContentView(view)
        idle()
        engine.setPosition(MapPosition(here, zoom, bearing))
        idle()
    }

    private fun spot(lat: Double, lon: Double) = view.mapViewProjection.toPixels(LatLong(lat, lon), true)

    /** Punkte auf den vier Seiten von [box], in Weltkoordinaten gleichmäßig verteilt, Seite für Seite. */
    private fun sides(box: GeoBox): List<List<Pair<Double, Double>>> {
        val (west, east) = WebMercator.x(box.west) to WebMercator.x(box.east)
        val (north, south) = WebMercator.y(box.north) to WebMercator.y(box.south)
        val steps = (0..2_000).map { it / 2_000.0 }
        return listOf(
            steps.map { west + (east - west) * it to north }, steps.map { west + (east - west) * it to south },
            steps.map { west to north + (south - north) * it }, steps.map { east to north + (south - north) * it },
        )
    }

    @Test
    fun theBoxTouchesTheScreenOnAllFourSidesAndCutsNothingOff() {
        for (bearing in listOf(0.0, 40.0, 90.0, 200.0)) {
            show(12.0, bearing)
            val box = engine.visibleBox()!!
            sides(box).forEachIndexed { side, points ->
                val outside = points.map { (x, y) ->
                    val spot = spot(WebMercator.lat(y), WebMercator.lon(x))
                    maxOf(-spot.x, spot.x - view.width, -spot.y, spot.y - view.height)
                }
                // Mapsforge rundet Drehung und Ecke auf ganze Bildpunkte.
                assertTrue("$bearing°, Seite $side schneidet ab: ${outside.min()}", outside.min() > -4)
                assertTrue("$bearing°, Seite $side liegt zu weit außen: ${outside.min()}", outside.min() < 4)
            }
        }
    }

    @Test
    fun beforeTheFirstLayoutThereIsNoArea() = assertNull(engine.visibleBox())

    @Test
    fun closerReachesAnAreaThatCanBeLoadedFromFarOut() = runTest {
        for (zoom in listOf(4.0, 6.0, 7.0, 8.0)) {
            show(zoom, bearing = 40.0)
            val finder = AreaFinder({ true }, { true }, engine::visibleBox, engine::position, engine::setPosition, here = { null })
            val before = finder.find()!!
            assertTrue("Zoom $zoom", before.isTooLarge)
            val region = finder.closer(before)
            idle()
            assertFalse("Zoom $zoom: ${region.box}", region.isTooLarge)
            assertEquals("die Karte zeigt dasselbe wie das Blatt", AreaRegion.visible(engine.visibleBox()!!).box, region.box)
            assertEquals(here.lat, region.centerLat, 0.01)
            assertEquals(40.0, engine.position()!!.bearing, 0.1)
        }
    }

    @Test
    fun closerKeepsFollowingAndLeavesAFreeMapFree() = runTest {
        shadowOf(activity.application).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        for (follows in listOf(true, false)) {
            var following = false
            show(6.0)
            engine.location.connect(RotationMode.NORTH_UP, {}, { following = it })
            engine.location.setEnabled(true, 30_000)
            if (follows) engine.location.follow()
            show(6.0)
            assertEquals("vorher", follows, following)
            val finder = AreaFinder({ true }, { true }, engine::visibleBox, engine::position, engine::setPosition, here = { null })

            assertFalse(finder.closer(finder.find()!!).isTooLarge)
            idle()

            assertEquals("nach „Näher heran“", follows, following)
            engine.location.stopFollowing()
        }
    }
}
