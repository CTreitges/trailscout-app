package de.ctreitges.locuscraft.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

/** Kopf einer Mapsforge-Karte lesen (Gebiet ab Byte 44 in Mikrograd), ohne Mapsforge-Bibliothek. */
class MapsforgeHeaderTest {
    @Test
    fun readsAreaOfOpenAndroMapsHeader() {
        // Werte aus dem Kopf von Germany-Mid_oam.osm.map (OpenAndroMaps, Stand 02.12.2026).
        val bounds = MapsforgeHeader.readBounds(MapsforgeFixture.file())!!
        assertEquals(49.0, bounds.south, 1e-6)
        assertEquals(5.58, bounds.west, 1e-6)
        assertEquals(51.77, bounds.north, 1e-6)
        assertEquals(15.2, bounds.east, 1e-6)
    }

    @Test
    fun recognizesOnlyTheMagic() {
        assertTrue(MapsforgeHeader.isMapsforge(MapsforgeFixture.file()))
        assertFalse(MapsforgeHeader.isMapsforge(PmtilesFixture.file()))
        assertFalse(MapsforgeHeader.isMapsforge("mapsforge".toByteArray()))
        assertNull(MapsforgeHeader.readBounds(PmtilesFixture.file()))
    }

    @Test
    fun shortOrImpossibleHeaderHasNoArea() {
        assertNull(MapsforgeHeader.readBounds(MapsforgeFixture.file().copyOf(50)))
        val broken = MapsforgeFixture.file()
        ByteBuffer.wrap(broken).putInt(44, 95_000_000) // Süden bei 95° N
        assertNull(MapsforgeHeader.readBounds(broken))
        val swapped = MapsforgeFixture.file(MapBounds(west = 15.0, south = 49.0, east = 5.0, north = 51.0))
        assertNull(MapsforgeHeader.readBounds(swapped))
    }

    @Test
    fun unionOfThreeGermanParts() {
        val north = MapBounds(5.7, 50.11, 15.201, 55.1511)
        val mid = MapsforgeFixture.GERMANY_MID
        val south = MapBounds(5.58, 47.2, 14.204978, 50.5)
        assertEquals(MapBounds(5.58, 47.2, 15.201, 55.1511), MapBounds.union(listOf(north, mid, south)))
        assertEquals(mid, MapBounds.union(listOf(mid)))
        assertNull(MapBounds.union(emptyList()))
    }
}
