package de.ctreitges.locuscraft.share

import de.ctreitges.locuscraft.coordinates.CoordinateStyle
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.ZoneId

/**
 * Teilen-Text für „Standort teilen“ (M2a Teil 4, D1): Koordinaten dezimal und in Grad/Minuten, Genauigkeit, Uhrzeit,
 * OSM-Link, geo:-Link — mit der echten Vorlage aus strings.xml.
 */
class LocationShareTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private val measured = Instant.parse("2026-12-01T17:32:10Z").toEpochMilli()
    private val fix = LocationFix(GeoPoint(50.38611, 7.01111), 7.6f, measured)

    /** Vorlage wie in der App (strings.xml), Escapes aufgelöst. */
    private val template: String = Regex("""<string name="share_location_text">(.*?)</string>""")
        .find(File("src/main/res/values/strings.xml").readText())!!.groupValues[1]
        .replace("\\n", "\n").replace("\\'", "'").replace("\\\"", "\"")

    @Test
    fun textHasAllPartsInOrder() {
        assertEquals(
            """
            Mein Standort:
            50.38611, 7.01111
            N 50° 23,167' O 7° 0,667'
            Genauigkeit ± 8 m, gemessen 01.12.2026 18:32
            Karte: https://www.openstreetmap.org/?mlat=50.38611&mlon=7.01111#map=17/50.38611/7.01111
            geo:50.38611,7.01111?q=50.38611,7.01111
            """.trimIndent(),
            LocationShare.text(fix, template, "unbekannt", berlin),
        )
    }

    /** M3b Teil 3: zweite Zeile im gewählten Format, die erste bleibt dezimal (Links, andere Apps). */
    @Test
    fun textFollowsTheChosenStyleButKeepsDecimal() {
        val dms = LocationShare.text(fix, template, "unbekannt", berlin, CoordinateStyle.DEGREES_MINUTES_SECONDS)
        assertTrue(dms, dms.startsWith("Mein Standort:\n50.38611, 7.01111\nN 50° 23' 10,0\" O 7° 0' 40,0\"\n"))
        assertTrue(dms, dms.contains("geo:50.38611,7.01111?q=50.38611,7.01111"))
        val dm = LocationShare.text(fix, template, "unbekannt", berlin, CoordinateStyle.DEGREES_MINUTES)
        assertEquals(LocationShare.text(fix, template, "unbekannt", berlin), dm)
    }

    @Test
    fun textWithoutAccuracySaysUnknown() {
        val text = LocationShare.text(fix.copy(accuracyM = null), template, "unbekannt", berlin)
        assertTrue(text, text.contains("Genauigkeit unbekannt, gemessen"))
    }

    @Test
    fun accuracyRoundsToWholeMetres() {
        assertEquals("± 7 m", LocationShare.accuracy(7.4f, "?"))
        assertEquals("± 1500 m", LocationShare.accuracy(1500f, "?")) // „ungefährer“ Standort
        assertEquals("?", LocationShare.accuracy(null, "?"))
        assertEquals("?", LocationShare.accuracy(Float.NaN, "?"))
        assertEquals("?", LocationShare.accuracy(-1f, "?"))
    }

    @Test
    fun linksUsePointAndMinusWhateverTheDeviceLanguage() {
        val south = GeoPoint(-33.8568, -70.6693)
        assertEquals("geo:-33.85680,-70.66930?q=-33.85680,-70.66930", LocationShare.geoUri(south)) // Review PR #16: mit Markierung
        assertEquals(
            "https://www.openstreetmap.org/?mlat=-33.85680&mlon=-70.66930#map=17/-33.85680/-70.66930",
            LocationShare.osmLink(south),
        )
    }

    @Test
    fun timeIsLocalTwentyFourHours() {
        assertEquals("01.12.2026 18:32", LocationShare.time(measured, berlin))
        assertEquals("01.07.2026 19:05", LocationShare.time(Instant.parse("2026-07-01T17:05:00Z").toEpochMilli(), berlin)) // Sommerzeit
    }

    @Test
    fun ageInFullMinutesNeverNegative() {
        assertEquals(0, LocationShare.ageMinutes(fix, measured + 59_000))
        assertEquals(2, LocationShare.ageMinutes(fix, measured + 150_000))
        assertEquals(0, LocationShare.ageMinutes(fix, measured - 60_000)) // Uhr der Messung geht vor
    }

    /** Notfall-Seite (Prüfer TF-SAFE): Eine stehengebliebene Karten-Position verdeckte die neue eigene. */
    @Test
    fun theNewerPositionCountsUnlessItIsOnlyARoughOneFromJustNow() {
        val old = LocationFix(GeoPoint(50.1, 6.8), 5f, 1_000_000L)
        val new = LocationFix(GeoPoint(50.2, 6.9), 400f, 1_031_000L)
        assertEquals(new, LocationFix.better(old, new))
        assertEquals(new, LocationFix.better(new, old))
        val rough = new.copy(timeMillis = 1_002_000L)
        assertEquals("GPS von eben schlägt grobes Netz", old, LocationFix.better(old, rough))
        assertEquals(old, LocationFix.better(rough, old))
        assertEquals("unbekannt genau ist nicht genauer", rough, LocationFix.better(old.copy(accuracyM = null), rough))
        val similar = rough.copy(accuracyM = 6f)
        assertEquals("kaum ungenauer: die neuere", similar, LocationFix.better(old, similar))
        assertEquals(old, LocationFix.better(old, null))
        assertEquals(old, LocationFix.better(null, old))
        assertEquals(null, LocationFix.better(null, null))
    }
}
