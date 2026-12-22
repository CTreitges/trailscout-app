package de.ctreitges.locuscraft.map

import org.junit.Assert.assertEquals
import org.junit.Test

class MapFormatTest {
    @Test
    fun sizesInGermanDecimalUnits() {
        assertEquals("1 KB", MapFormat.size(12))
        assertEquals("850 KB", MapFormat.size(850_000))
        assertEquals("7,4 MB", MapFormat.size(7_400_000))
        assertEquals("312 MB", MapFormat.size(312_000_000))
        assertEquals("1,2 GB", MapFormat.size(1_230_000_000))
    }

    @Test
    fun unitBoundariesAfterRounding() {
        assertEquals("999 KB", MapFormat.size(999_499))
        assertEquals("1,0 MB", MapFormat.size(999_700))
        assertEquals("10 MB", MapFormat.size(9_970_000))
        assertEquals("9,9 MB", MapFormat.size(9_940_000))
        assertEquals("1,0 GB", MapFormat.size(999_700_000))
    }

    @Test
    fun areaOfEifelMap() {
        // 5,85–7,45° O, 49,85–50,85° N: 1,6° Länge bei 50,35° N ≈ 113,5 km, 1° Breite ≈ 111,2 km
        assertEquals("ca. 114 × 111 km", MapFormat.area(MapBounds(5.85, 49.85, 7.45, 50.85)))
    }

    @Test
    fun smallAreaWithDecimalAndAcrossDateLine() {
        assertEquals("ca. 4,3 × 5,6 km", MapFormat.area(MapBounds(6.9, 50.3, 6.96, 50.35)))
        // 179° O bis 179° W am Äquator: 2 Längengrade, nicht 358
        assertEquals("ca. 222 × 222 km", MapFormat.area(MapBounds(179.0, -1.0, -179.0, 1.0)))
    }
}
