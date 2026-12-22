package de.ctreitges.locuscraft.coordinates

import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Koordinaten-Eingabe (M2a Teil 4, D1): Dezimal, Grad/Minuten, Grad/Minuten/Sekunden, Komma/Punkt, N/S/O/E/W,
 * ungültige Eingaben mit Grund. Referenz: Gipfel der Hohen Acht N 50° 23,167' O 7° 0,667' = 50.386117, 7.011117.
 */
class CoordinateParserTest {
    private fun ok(input: String): GeoPoint = when (val r = CoordinateParser.parse(input)) {
        is CoordinateResult.Valid -> r.point
        is CoordinateResult.Invalid -> throw AssertionError("„$input“ abgelehnt: ${r.error}")
    }

    private fun bad(input: String): CoordinateError = when (val r = CoordinateParser.parse(input)) {
        is CoordinateResult.Valid -> throw AssertionError("„$input“ angenommen: ${r.point}")
        is CoordinateResult.Invalid -> r.error
    }

    private fun assertPoint(lat: Double, lon: Double, input: String, delta: Double = 1e-6) {
        val p = ok(input)
        assertEquals("Breite aus „$input“", lat, p.lat, delta)
        assertEquals("Länge aus „$input“", lon, p.lon, delta)
    }

    // Dezimal

    @Test
    fun decimalWithPointAndComma() {
        assertPoint(50.38611, 7.01111, "50.38611, 7.01111")
        assertPoint(50.38611, 7.01111, "50.38611,7.01111")
        assertPoint(50.38611, 7.01111, "  50.38611   7.01111 ")
        assertPoint(50.38611, 7.01111, "50.38611;7.01111")
        assertPoint(50.38611, 7.01111, "50.38611 / 7.01111")
    }

    @Test
    fun decimalWithGermanComma() {
        assertPoint(50.38611, 7.01111, "50,38611 7,01111")
        assertPoint(50.38611, 7.01111, "50,38611, 7,01111")
        assertPoint(50.38611, 7.01111, "50,38611; 7,01111")
    }

    @Test
    fun decimalWithMinusAndWithHemispheres() {
        assertPoint(-33.8568, 151.2153, "-33.8568, 151.2153")
        assertPoint(40.7128, -74.006, "40.7128 -74.006")
        assertPoint(40.7128, -74.006, "40.7128, −74.006") // typografisches Minus
        assertPoint(50.38611, 7.01111, "N 50.38611 E 7.01111")
        assertPoint(50.38611, 7.01111, "50.38611N 7.01111O")
        assertPoint(50.38611, 7.01111, "50.38611° N, 7.01111° E")
        assertPoint(-33.8568, -70.6693, "S 33.8568 W 70.6693")
        assertPoint(50.38611, 7.01111, "n50.38611 o7.01111") // klein geschrieben
    }

    /** Review PR #16: Strich mit Leerzeichen trennt die Werte; nur ein Minus direkt an der Zahl ist ein Vorzeichen. */
    @Test
    fun dashWithSpacesSeparatesInsteadOfNegating() {
        assertPoint(50.38611, 7.01111, "50.38611 - 7.01111")
        assertPoint(50.38611, 7.01111, "N 50.38611 - E 7.01111")
        assertPoint(40.7128, -74.006, "40.7128 - -74.006")
        assertPoint(40.7128, -74.006, "40.7128 -74.006")
    }

    @Test
    fun longitudeFirstOnlyWithHemispheres() {
        assertPoint(50.38611, 7.01111, "E 7.01111 N 50.38611")
        assertPoint(50.38611, 7.01111, "7.01111 O, 50.38611 N")
    }

    @Test
    fun decimalWithDegreeSignOnly() {
        assertPoint(50.38611, 7.01111, "50.38611° 7.01111°")
    }

    // Grad/Minuten

    @Test
    fun degreesMinutes() {
        val lat = 50 + 23.167 / 60
        val lon = 7 + 0.667 / 60
        assertPoint(lat, lon, "N 50° 23.167' E 7° 0.667'")
        assertPoint(lat, lon, "N 50° 23,167' O 7° 0,667'")
        assertPoint(lat, lon, "N50 23.167 E7 0.667")
        assertPoint(lat, lon, "N 050° 23.167 E 007° 00.667") // Geocaching mit führenden Nullen
        assertPoint(lat, lon, "50°23.167'N 7°0.667'E")
        assertPoint(lat, lon, "50 23,167 7 0,667") // ohne Zeichen: 4 Zahlen = 2 + 2
        assertPoint(lat, lon, "50°23.167′ 7°0.667′") // ohne Richtung, Trennung am zweiten Gradzeichen
        assertPoint(-(33 + 51.408 / 60), -(70 + 40.158 / 60), "S 33° 51.408' W 70° 40.158'")
        assertPoint(-(33 + 51.408 / 60), 151 + 12.918 / 60, "-33 51.408, 151 12.918")
    }

    // Grad/Minuten/Sekunden

    @Test
    fun degreesMinutesSeconds() {
        // Gut 10 m neben dem Gipfel: so haben beide Werte Zehntel und die Breite eine einstellige Sekunde.
        val lat = 50 + 23 / 60.0 + 9.6 / 3600
        val lon = 7 + 0 / 60.0 + 40.4 / 3600
        assertPoint(lat, lon, "50°23'9.6\"N 7°0'40.4\"E")
        assertPoint(lat, lon, "50°23'09,6\"N 7°0'40,4\"O")
        assertPoint(lat, lon, "N 50° 23′ 9.6″ E 7° 0′ 40.4″") // typografische Striche
        assertPoint(lat, lon, "50°23'9.6''N 7°0'40.4''E") // zwei Apostrophe = Sekunden
        assertPoint(lat, lon, "50º23’9.6”N 7º0’40.4”E") // Ordinal-º und Anführungszeichen aus Texten
        assertPoint(lat, lon, "50 23 9.6 7 0 40.4") // 6 Zahlen = 3 + 3
        assertPoint(lat, lon, "50 23 9,6, 7 0 40,4")
        // Minuten der Länge ungleich null
        assertPoint(-(33 + 51 / 60.0 + 24.5 / 3600), -(70 + 40 / 60.0 + 9.5 / 3600), "33°51'24.5\"S 70°40'9.5\"W")
        assertPoint(-(33 + 51 / 60.0 + 24.5 / 3600), 151 + 12 / 60.0 + 55.1 / 3600, "-33 51 24.5 151 12 55.1")
    }

    @Test
    fun wholeDegreesWithSecondsWithoutFraction() {
        assertPoint(50 + 23 / 60.0 + 10 / 3600.0, 7 + 40 / 3600.0, "50°23'10\"N 7°0'40\"E")
    }

    @Test
    fun boundaries() {
        assertPoint(90.0, 180.0, "90, 180")
        assertPoint(-90.0, -180.0, "S 90 W 180")
        assertPoint(0.0, 0.0, "0 0")
    }

    // Ungültig

    @Test
    fun emptyInput() {
        assertEquals(CoordinateError.EMPTY, bad(""))
        assertEquals(CoordinateError.EMPTY, bad("   "))
    }

    @Test
    fun unknownCharacters() {
        assertEquals(CoordinateError.UNKNOWN_CHARACTER, bad("Nürburg"))
        assertEquals(CoordinateError.UNKNOWN_CHARACTER, bad("50.3 6.9 X"))
        assertEquals(CoordinateError.UNKNOWN_CHARACTER, bad("50.3.4 6.9"))
    }

    @Test
    fun notTwoValues() {
        assertEquals(CoordinateError.NOT_TWO_VALUES, bad("50.38611"))
        assertEquals(CoordinateError.NOT_TWO_VALUES, bad("50,6")) // ein Wert mit Dezimalkomma
        assertEquals(CoordinateError.NOT_TWO_VALUES, bad("50 23 7.0")) // drei Zahlen sind mehrdeutig
        assertEquals(CoordinateError.NOT_TWO_VALUES, bad("50.3,"))
    }

    @Test
    fun badFormat() {
        assertEquals(CoordinateError.BAD_FORMAT, bad("50.5 23 7 1")) // Nachkommastellen nur im letzten Wert
        assertEquals(CoordinateError.BAD_FORMAT, bad("50' 23° 7° 1'")) // Zeichen in falscher Reihenfolge
        assertEquals(CoordinateError.BAD_FORMAT, bad("50.3; 6.9; 7.1"))
        assertEquals(CoordinateError.BAD_FORMAT, bad("50.3N 6.9E 7")) // etwas hinter der letzten Richtung
        assertEquals(CoordinateError.BAD_FORMAT, bad("N 50 1 2 3 E 6"))
    }

    @Test
    fun minutesAndSecondsBelowSixty() {
        assertEquals(CoordinateError.MINUTES, bad("N 50° 60.000' E 7° 0.667'"))
        assertEquals(CoordinateError.SECONDS, bad("50°23'60\"N 7°0'40\"E"))
    }

    @Test
    fun hemispheresMustFit() {
        assertEquals(CoordinateError.HEMISPHERE, bad("N 50.3 N 6.9"))
        assertEquals(CoordinateError.HEMISPHERE, bad("E 50.3 W 6.9"))
        assertEquals(CoordinateError.HEMISPHERE, bad("N 50.3 6.9"))
        assertEquals(CoordinateError.HEMISPHERE, bad("N 50.3 E 6.9 W"))
        assertEquals(CoordinateError.HEMISPHERE, bad("N -50.3 E 6.9")) // Minus und Richtung zugleich
    }

    @Test
    fun rangeOfLatitudeAndLongitude() {
        assertEquals(CoordinateError.LATITUDE, bad("91, 6.9"))
        assertEquals(CoordinateError.LATITUDE, bad("-90.00001 6.9"))
        assertEquals(CoordinateError.LONGITUDE, bad("50.3, 181"))
        assertEquals(CoordinateError.LONGITUDE, bad("N 50 W 180 0.1")) // Grad/Minuten: 180° 0,1' liegt über 180°
    }

    @Test
    fun swappedValuesWithoutHemispheresAreCaughtByRange() {
        assertEquals(CoordinateError.LATITUDE, bad("151.2153, -33.8568"))
    }
}
