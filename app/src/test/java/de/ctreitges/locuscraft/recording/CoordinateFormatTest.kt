package de.ctreitges.locuscraft.recording

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale
import kotlin.random.Random

/** Schnelles Koordinaten-Format ohne Formatter (Todo 01a23666-ce34): gleiche Ausgabe wie `%.7f`. */
class CoordinateFormatTest {
    private fun fast(value: Double) = StringBuilder().also { TrackGeoJson.appendFixed7(it, value) }.toString()
    private fun formatter(value: Double) = String.format(Locale.ROOT, "%.7f", value)

    @Test
    fun edgeCasesMatchFormatter() {
        val values = listOf(
            0.0, -0.0, 7.0, 50.1, -50.1, 180.0, -180.0, 90.0, 0.00000004, -0.00000004, 0.0000001,
            6.99999999, -6.99999999, 50.12345678, 7.123456749, 123.4567891, -0.5,
        )
        for (v in values) assertEquals("Wert $v", formatter(v), fast(v))
    }

    @Test
    fun randomCoordinatesMatchFormatter() {
        val random = Random(42)
        repeat(200_000) {
            val v = random.nextDouble(-180.0, 180.0)
            assertEquals("Wert $v", formatter(v), fast(v))
        }
    }

    @Test
    fun coordinateIsLonLatPair() {
        val out = StringBuilder()
        TrackGeoJson.appendCoordinate(out, 7.1, 50.1)
        assertEquals("[7.1000000,50.1000000]", out.toString())
    }
}
