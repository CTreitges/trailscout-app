package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.map.maplibre.MapLibreLayers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Review-Befund 2: Nach einem Kartenwechsel stehen die Ebenen des Standort-Pfeils schon im neuen Stil, wenn die
 * eigenen Ebenen (Tracks, Aufzeichnung, Punkte) dazukommen; obenauf gelegt, verdeckten sie den Pfeil.
 * Ebenen-Namen wie in MapLibre 13.8 (LocationComponentConstants, aus dem APK gelesen).
 */
class OverlayOrderTest {
    private val base = listOf("background", "water", "roads", "places")
    private val location = listOf(
        "mapbox-location-shadow-layer",
        "mapbox-location-background-layer",
        "mapbox-location-foreground-layer",
        "mapbox-location-bearing-layer",
        "mapbox-location-accuracy-layer",
        "mapbox-location-pulsing-circle-layer",
    )

    @Test
    fun firstStyleWithoutArrowLayersGoesOnTop() {
        assertNull(MapLibreLayers.belowLocation(base))
    }

    @Test
    fun afterMapSwitchOverlaysGoBelowTheArrow() {
        assertEquals("mapbox-location-shadow-layer", MapLibreLayers.belowLocation(base + location))
    }

    @Test
    fun lowestArrowLayerCountsWhateverItsName() {
        val ids = base + listOf("mapbox-location-accuracy-layer") + location.filter { it != "mapbox-location-accuracy-layer" }
        assertEquals("mapbox-location-accuracy-layer", MapLibreLayers.belowLocation(ids))
    }
}
