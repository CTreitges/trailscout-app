package de.ctreitges.locuscraft.coordinates

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sperre vor der Internet-Suche (R9): jede Schreibweise einer Position bleibt da, gewöhnliche Suchtexte gehen weiter. */
class CoordinateGuardTest {
    @Test
    fun everyTextWithAPositionIsHeldBack() =
        assertEquals("ginge ins Internet", emptyList<String>(), (PositionTexts.READABLE + PositionTexts.UNREADABLE).filterNot(CoordinateGuard::mayHoldPosition))

    @Test
    fun ordinarySearchesAreNotHeldBack() {
        assertEquals("zu Unrecht gesperrt", emptyList<String>(), PositionTexts.SEARCHES.filter(CoordinateGuard::mayHoldPosition))
        assertEquals("keine Koordinate", emptyList<String>(), PositionTexts.SEARCHES.filter { CoordinateGuard.read(it) != null })
    }

    @Test
    fun aClearCoordinateIsReadInSpiteOfAdditions() {
        for (text in PositionTexts.READABLE) {
            val point = CoordinateGuard.read(text) ?: throw AssertionError("nicht gelesen: $text")
            assertEquals("Breite aus $text", PositionTexts.HERE.lat, point.lat, 0.00002)
            assertEquals("Länge aus $text", PositionTexts.HERE.lon, point.lon, 0.00002)
        }
    }

    @Test
    fun anUnclearCoordinateIsNeverGuessed() {
        for (text in PositionTexts.UNREADABLE) assertNull(text, CoordinateGuard.read(text))
    }

    @Test
    fun aPastedDocumentIsHeldBackWithoutReadingIt() {
        val text = "Adenau ".repeat(200) + "50.3467, 6.9534"
        assertTrue(CoordinateGuard.mayHoldPosition(text))
        assertNull(CoordinateGuard.read(text))
    }

    @Test
    fun southAndWestKeepTheirSign() {
        for (text in listOf("geo:-33.8568,-70.6693", "lat=-33.8568&lon=-70.6693", "33.8568 Süd, 70.6693 West", "Punkt -33.8568, -70.6693")) {
            val point = CoordinateGuard.read(text) ?: throw AssertionError("nicht gelesen: $text")
            assertEquals(text, -33.8568, point.lat, 1e-6)
            assertEquals(text, -70.6693, point.lon, 1e-6)
        }
    }
}
