package de.ctreitges.locuscraft.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PmtilesHeaderTest {
    private val eifelHeader = PmtilesFixture.eifelHeader

    @Test
    fun readsBoundsOfRealFile() {
        val b = PmtilesHeader.readBounds(eifelHeader)!!
        assertEquals(5.85, b.west, 1e-7)
        assertEquals(49.85, b.south, 1e-7)
        assertEquals(7.45, b.east, 1e-7)
        assertEquals(50.85, b.north, 1e-7)
        assertEquals(50.35, b.centerLat, 1e-7)
        assertEquals(6.65, b.centerLon, 1e-7)
    }

    @Test
    fun rejectsTooShortHeader() {
        assertNull(PmtilesHeader.readBounds(eifelHeader.copyOf(100)))
    }

    @Test
    fun rejectsWrongMagic() {
        val zip = eifelHeader.copyOf().also { it[0] = 'P'.code.toByte(); it[1] = 'K'.code.toByte() }
        assertNull(PmtilesHeader.readBounds(zip))
    }

    @Test
    fun rejectsOtherVersion() {
        val v2 = eifelHeader.copyOf().also { it[7] = 2 }
        assertNull(PmtilesHeader.readBounds(v2))
    }

    @Test
    fun readsNegativeCoordinates() {
        // Westlich von Greenwich und südlich des Äquators: Vorzeichen muss erhalten bleiben
        val h = eifelHeader.copyOf()
        java.nio.ByteBuffer.wrap(h).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .putInt(102, -735_000_000).putInt(106, -125_000_000)
        val b = PmtilesHeader.readBounds(h)!!
        assertEquals(-73.5, b.west, 1e-7)
        assertEquals(-12.5, b.south, 1e-7)
    }

    @Test
    fun readsVectorTileTypeOfRealFile() {
        val info = PmtilesHeader.read(eifelHeader)!!
        assertEquals(PmtilesHeader.TILE_TYPE_MVT, info.tileType)
        assertEquals(true, info.isVector)
        assertEquals(false, PmtilesHeader.read(PmtilesFixture.withTileType(2))!!.isVector)
    }

    // TS-SEC-02: die Größe der ganzen Datei steht im Kopf (Ende der Kacheldaten: 60 746 + 250 785 036 Byte).
    @Test
    fun readsFileSizeOfRealFile() {
        assertEquals(250_845_782L, PmtilesHeader.declaredBytes(eifelHeader))
        // Liegt ein anderer Abschnitt weiter hinten (Abschnitte dürfen umgestellt sein), zählt dessen Ende.
        val metadataLast = eifelHeader.copyOf().also {
            java.nio.ByteBuffer.wrap(it).order(java.nio.ByteOrder.LITTLE_ENDIAN).putLong(24, 300_000_000L).putLong(32, 1_180L)
        }
        assertEquals(300_001_180L, PmtilesHeader.declaredBytes(metadataLast))
    }

    @Test
    fun implausibleSizesGiveNoFileSize() {
        assertNull(PmtilesHeader.declaredBytes(PmtilesFixture.withTileDataLength(-1)))
        assertNull(PmtilesHeader.declaredBytes(PmtilesFixture.withTileDataLength(Long.MAX_VALUE))) // Offset + Länge läuft über
        assertNull(PmtilesHeader.declaredBytes(eifelHeader.copyOf(100)))
    }

    // N1: Karte über die Datumsgrenze (West 170° O, Ost 170° W): Mitte liegt bei 180°, nicht bei 0° (Afrika).
    @Test
    fun centerOfMapCrossingDateLineIsAt180() {
        val b = PmtilesHeader.readBounds(PmtilesFixture.withBounds(170.0, -20.0, -170.0, -10.0))!!
        assertEquals(180.0, kotlin.math.abs(b.centerLon), 1e-7)
        assertEquals(-15.0, b.centerLat, 1e-7)
    }
}
