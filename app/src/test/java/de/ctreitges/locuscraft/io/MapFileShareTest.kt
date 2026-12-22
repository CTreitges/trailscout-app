package de.ctreitges.locuscraft.io

import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.map.MapsforgeFixture
import de.ctreitges.locuscraft.map.PmtilesFixture
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Review-Befund 4: Eine .pmtiles-Karte per „Teilen“ oder „Öffnen mit“ landete im GPX-Import und hieß „beschädigt“.
 * Erwartet: als Kartendatei erkannt (sie geht an den Karten-Import), nicht als kaputte GPX-Datei.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class MapFileShareTest {
    @Test
    fun pmtilesIsRecognizedAsMapFile() {
        assertEquals(GeoRead.Failed(GeoError.MAP_FILE), GeoFixtures.read(PmtilesFixture.file()))
    }

    @Test
    fun rasterPmtilesIsAMapFileToo() {
        // Ob die Karte taugt, prüft der Karten-Import und meldet es dort.
        assertEquals(GeoRead.Failed(GeoError.MAP_FILE), GeoFixtures.read(PmtilesFixture.file(PmtilesFixture.withTileType(2))))
    }

    // OpenAndroMaps (Mapsforge Teil 2): „Öffnen mit“ einer Karten- oder Stil-ZIP geht an den Karten-Import.
    @Test
    fun openAndroMapsZipIsAMapFile() {
        val zip = GeoFixtures.zip("Germany-North_oam.osm.map" to MapsforgeFixture.file())
        assertEquals(GeoRead.Failed(GeoError.MAP_FILE), GeoFixtures.read(zip))
    }

    @Test
    fun elevateZipIsAMapFileEvenWithManySymbolsFirst() {
        // Elevate 5.7: 500 Symbole in ele-res/ vor Elevate.xml — mehr als GeoLimits.MAX_ZIP_ENTRIES.
        val symbols = (1..GeoLimits.MAX_ZIP_ENTRIES + 50).map { "ele-res/p_$it.svg" to "<svg/>".toByteArray() }
        val zip = GeoFixtures.zip(*(symbols + ("Elevate.xml" to "<rendertheme/>".toByteArray())).toTypedArray())
        assertEquals(GeoRead.Failed(GeoError.MAP_FILE), GeoFixtures.read(zip))
    }

    @Test
    fun looseMapsforgeFileIsAMapFile() {
        assertEquals(GeoRead.Failed(GeoError.MAP_FILE), GeoFixtures.read(MapsforgeFixture.file()))
    }

    @Test
    fun zipWithoutKmlOrMapStaysUnknown() {
        assertEquals(GeoRead.Failed(GeoError.UNKNOWN_FORMAT), GeoFixtures.read(GeoFixtures.zip("liesmich.txt" to "x".toByteArray())))
        assertEquals(false, GeoFileReader.isOpenAndroMapsEntry("doc.kml"))
        assertEquals(false, GeoFileReader.isOpenAndroMapsEntry("images/map.png"))
    }
}
