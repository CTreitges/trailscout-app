package de.ctreitges.locuscraft.io

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

/** Schneller Zeit- und Zahlenweg muss genau dasselbe liefern wie java.time bzw. Double.parseDouble. */
class TimeParseTest {
    @Test
    fun fastPathMatchesInstantParse() {
        listOf(
            "2026-11-30T23:19:35Z",
            "2026-11-30T23:19:35.6Z",
            "2026-11-30T23:19:35.64Z",
            "2026-11-30T23:19:35.647Z",
            "2026-11-30T23:19:35.647891234Z",
            "1970-01-01T00:00:00Z",
            "1969-12-31T23:59:59.999Z",
            "2024-02-29T12:00:00Z",
        ).forEach { s -> assertEquals(s, Instant.parse(s).toEpochMilli(), utcMillis(s)) }
    }

    @Test
    fun fastPathLeavesOtherFormsToJavaTime() {
        listOf(
            "2026-11-30T23:19:35+02:00", "2026-11-30T23:19:35", "2026-02-30T10:00:00Z", "2026-13-01T10:00:00Z",
            "2026-11-30T24:00:00Z", "2026-11-30T23:19:35.Z", "2026-11-30T23:19:35.6xZ", "2026-11-30 23:19:35Z", "kaputt",
            "2026-11-30T23:19:35.6478912345Z",
        ).forEach { s -> assertNull(s, utcMillis(s)) }
        assertNull("wie java.time: mehr als 9 Nachkommastellen", parseTime("2026-11-30T23:19:35.6478912345678Z"))
        assertEquals(Instant.parse("2026-11-30T21:19:35Z").toEpochMilli(), parseTime("2026-11-30T23:19:35+02:00"))
        assertEquals(Instant.parse("2026-11-30T23:19:35Z").toEpochMilli(), parseTime(" 2026-11-30T23:19:35 "))
        assertNull(parseTime("2026-02-30T10:00:00Z"))
    }

    @Test
    fun numbersAreFiniteOrNull() {
        assertEquals(50.9478500, " 50.9478500 ".toFiniteDouble())
        assertEquals(-3.0, "-3".toFiniteDouble())
        assertEquals(1e5, "1e5".toFiniteDouble())
        listOf("NaN", "Infinity", "-Infinity", "1e999", "abc", "", "1,5").forEach { assertNull(it, it.toFiniteDouble()) }
    }
}
