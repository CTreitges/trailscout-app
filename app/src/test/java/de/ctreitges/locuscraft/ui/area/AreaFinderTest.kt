package de.ctreitges.locuscraft.ui.area

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import de.ctreitges.locuscraft.area.AreaRegion
import de.ctreitges.locuscraft.map.MapPosition
import de.ctreitges.locuscraft.map.VisibleBox
import de.ctreitges.locuscraft.track.GeoPoint
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/** Welche Gegend das Blatt meint, und dass „Näher heran“ immer ankommt. */
@OptIn(ExperimentalCoroutinesApi::class)
class AreaFinderTest {
    /** Eine Karte, [wholeSteps] wie OpenAndroMaps nur mit ganzen Zoomstufen, sonst stufenlos. */
    private inner class FakeMap(var view: MapPosition, val wholeSteps: Boolean = false, val width: Int = 1080, val height: Int = 1900) {
        var shown = true
        var ready by mutableStateOf(true)
        fun box() = view.center?.takeIf { shown && ready }?.let { VisibleBox.of(it, width, height, view.bearing, 256 * 2.0.pow(view.zoom)) }
        fun place(next: MapPosition) {
            view = if (wholeSteps) next.copy(zoom = next.zoom.roundToInt().toDouble()) else next
        }
        fun finder(here: GeoPoint? = null) = AreaFinder({ shown }, { ready }, ::box, { view }, ::place, { here })
    }

    private val gerolstein = GeoPoint(50.22, 6.66)
    private val dresden = GeoPoint(51.05, 13.74)
    private fun edge(region: AreaRegion) = maxOf(region.box.north - region.box.south, region.box.lonSpan)

    @Test
    fun theVisibleMapWinsOverTheOwnLocation() = runTest {
        val region = FakeMap(MapPosition(gerolstein, 12.0)).finder(here = dresden).find()!!
        assertEquals(gerolstein.lat, region.centerLat, 0.01)
        assertEquals(gerolstein.lon, region.centerLon, 0.01)
    }

    @Test
    fun withoutAMapTheOwnLocationCountsAndWithoutBothNothing() = runTest {
        val map = FakeMap(MapPosition(gerolstein, 12.0)).apply { shown = false }
        val region = map.finder(here = dresden).find()!!
        assertEquals(dresden.lat, region.centerLat, 1e-6)
        assertEquals(0.5, edge(region), 1e-6)
        assertNull(map.finder(here = null).find())
    }

    @Test
    fun aMapThatIsStillLoadingIsAwaitedButNotForever() = runTest {
        val map = FakeMap(MapPosition(gerolstein, 12.0)).apply { ready = false }
        val found = async { map.finder(here = dresden).find() }
        testScheduler.advanceTimeBy(500)
        assertFalse("die Karte steht noch nicht", found.isCompleted)
        map.ready = true
        Snapshot.sendApplyNotifications()
        assertEquals(gerolstein.lat, found.await()!!.centerLat, 0.01)

        map.ready = false
        val before = currentTime
        assertEquals("dann eben der Standort", dresden.lat, map.finder(here = dresden).find()!!.centerLat, 1e-6)
        assertEquals(3_000, currentTime - before)
    }

    @Test
    fun closerAlwaysEndsWithAnAreaThatCanBeLoaded() = runTest {
        for (whole in listOf(false, true)) for (zoom in listOf(3.0, 7.0, 8.0, 9.0)) for (bearing in listOf(0.0, 40.0)) for (portrait in listOf(true, false)) {
            val map = FakeMap(MapPosition(gerolstein, zoom, bearing), whole, if (portrait) 1080 else 1900, if (portrait) 1900 else 1080)
            val name = "Zoom $zoom, $bearing°, ganze Stufen: $whole, hoch: $portrait"
            val before = map.finder().find()!!
            assertTrue(name, before.isTooLarge)
            val region = map.finder().closer(before)
            assertFalse("$name: Kante ${edge(region)}", region.isTooLarge)
            assertTrue("$name: unnötig nah, Kante ${edge(region)}", edge(region) > if (whole) 0.45 else 0.9)
            assertEquals("$name: die Mitte bleibt", gerolstein, map.view.center)
            assertEquals("$name: die Drehung bleibt", bearing, map.view.bearing, 0.0)
            assertTrue("$name: das Blatt zeigt, was die Karte zeigt", abs(edge(region) - edge(map.finder().find()!!)) < 1e-9)
        }
    }

    @Test
    fun closerWorksEvenWhenTheMapIsGoneOrRefuses() = runTest {
        val map = FakeMap(MapPosition(gerolstein, 7.0))
        val before = map.finder().find()!!
        val stubborn = AreaFinder({ true }, { true }, map::box, { map.view }, setPosition = {}, here = { null })
        map.shown = false
        for ((name, finder) in listOf("weg" to map.finder(), "fest" to stubborn)) {
            if (name == "fest") map.shown = true
            val region = finder.closer(before)
            assertFalse(name, region.isTooLarge)
            assertEquals(name, before.centerLat, region.centerLat, 1e-6)
        }
    }
}
