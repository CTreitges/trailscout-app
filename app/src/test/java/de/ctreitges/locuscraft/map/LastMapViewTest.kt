package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** TF-MAPCORE M3: Nach dem Kaltstart zeigt die Karte den letzten Ort statt ganz Deutschland. */
class LastMapViewTest {
    // Kopf der Karte Germany (OpenAndroMaps), gerundet.
    private val germany = MapBounds(west = 5.5, south = 47.2, east = 15.1, north = 55.1)
    private val summit = GeoPoint(50.38611, 7.01111)
    private val nuerburg = GeoPoint(50.3356, 6.9475)
    private val paris = GeoPoint(48.8566, 2.3522)
    private val saved = MapPosition(summit, 16.0)

    private fun start(saved: MapPosition?, location: GeoPoint?, map: MapBounds? = germany) = MapSwitch.startView(map, saved, location, 15.0)

    /** So war es: Ohne Startansicht greift die Sprung-Regel und zeigt das ganze Kartengebiet. */
    @Test
    fun jumpRuleAloneShowsTheWholeMapArea() {
        val fresh = CameraView(GeoPoint(0.0, 0.0), 0.0, widthDp = 411.0, heightDp = 850.0)
        val jump = MapSwitch.camera(germany, fresh, following = false, location = null) as SwitchCamera.Jump
        assertTrue("Zoom ${jump.zoom}", jump.zoom < 8.0)
    }

    @Test
    fun coldStartShowsTheLastViewEvenIfTheLocationIsKnown() {
        assertEquals(saved, start(saved, nuerburg))
    }

    @Test
    fun withoutASavedViewTheLastKnownPositionCountsAtHikingZoom() {
        assertEquals(MapPosition(nuerburg, 15.0), start(null, nuerburg))
    }

    /** Andere Karte als beim letzten Mal: eine Ansicht im Grauen hilft nicht. */
    @Test
    fun viewOutsideTheMapIsSkipped() {
        assertEquals(MapPosition(nuerburg, 15.0), start(MapPosition(paris, 16.0), nuerburg))
        assertNull(start(MapPosition(paris, 16.0), paris))
        assertNull(start(null, null))
    }

    @Test
    fun unknownMapAreaTakesTheSavedView() {
        assertEquals(saved, start(saved, null, map = null))
    }

    @Test
    fun savedViewSurvivesTheRestart() {
        assertEquals(saved, LastMapView.decode(LastMapView.encode(saved)))
        val south = MapPosition(GeoPoint(-33.8688, -70.123456789), 12.345)
        assertEquals(south, LastMapView.decode(LastMapView.encode(south)))
    }

    /** Die Drehung wird nicht gemerkt: „Norden oben“ zeigte sonst nach dem Start eine gedrehte Karte. */
    @Test
    fun rotationIsNotKept() {
        assertEquals(saved, LastMapView.decode(LastMapView.encode(saved.copy(bearing = 90.0))))
    }

    /** Pixel 9 (Dichte 2,625): Mapsforge-Stufe 20 ist App-Zoom 19,067. Die Ansicht ging dadurch beim nächsten Start verloren. */
    @Test
    fun largestZoomLevelSurvivesTheRestart() {
        assertEquals(MapPosition(summit, 19.0), LastMapView.decode(LastMapView.encode(MapPosition(summit, 19.067114195858537))))
        assertEquals(MapPosition(summit, 0.0), LastMapView.decode(LastMapView.encode(MapPosition(summit, -0.067))))
    }

    @Test
    fun damagedValuesAreIgnored() {
        for (text in listOf(null, "", "50.3", "50.3;7.1", "50.3;7.1;x", "NaN;7.1;15", "91;7.1;15", "50.3;181;15", "50.3;7.1;Infinity", "50.3;7.1;NaN", "50.3;7.1;15;0")) {
            assertNull("$text", LastMapView.decode(text))
        }
        assertNull(LastMapView.encode(MapPosition(null, 3.0)))
    }
}
