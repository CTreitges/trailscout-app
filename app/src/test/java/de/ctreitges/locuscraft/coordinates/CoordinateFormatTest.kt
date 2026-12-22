package de.ctreitges.locuscraft.coordinates

import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Koordinaten als Text (M2a Teil 4): deutsch zum Vorlesen, maschinenlesbar für Links — und wieder einlesbar. */
class CoordinateFormatTest {
    private val hoheAcht = GeoPoint(50.38611, 7.01111) // Gipfel
    private val santiago = GeoPoint(-33.8568, -70.6693)

    @Test
    fun decimalUsesPointAndFiveDigits() {
        assertEquals("50.38611, 7.01111", CoordinateFormat.decimal(GeoPoint(50.38611, 7.01111)))
        assertEquals("-33.85680, -70.66930", CoordinateFormat.decimal(santiago))
    }

    @Test
    fun bigLinesAreGermanWithHemisphere() {
        assertEquals("N 50,38611°", CoordinateFormat.latitude(GeoPoint(50.38611, 7.01111)))
        assertEquals("O 7,01111°", CoordinateFormat.longitude(GeoPoint(50.38611, 7.01111)))
        assertEquals("S 33,85680°", CoordinateFormat.latitude(santiago))
        assertEquals("W 70,66930°", CoordinateFormat.longitude(santiago))
    }

    @Test
    fun degreesMinutes() {
        assertEquals("N 50° 23,167' O 7° 0,667'", CoordinateFormat.degreesMinutes(hoheAcht))
        assertEquals("S 33° 51,408' W 70° 40,158'", CoordinateFormat.degreesMinutes(santiago))
        assertEquals("N 50° 5,250' O 6° 0,000'", CoordinateFormat.degreesMinutes(GeoPoint(50 + 5.25 / 60, 6.0)))
    }

    @Test
    fun minutesNeverShowSixty() {
        assertEquals("N 51° 0,000' O 7° 0,000'", CoordinateFormat.degreesMinutes(GeoPoint(50.99999999, 6.99999999)))
    }

    @Test
    fun degreesMinutesSecondsOnTenthOfASecond() {
        assertEquals("N 50° 23' 10,0\" O 7° 0' 40,0\"", CoordinateFormat.degreesMinutesSeconds(hoheAcht))
        assertEquals("S 33° 51' 24,5\" W 70° 40' 9,5\"", CoordinateFormat.degreesMinutesSeconds(santiago))
    }

    @Test
    fun secondsNeverShowSixty() {
        assertEquals("N 51° 0' 0,0\" O 7° 0' 0,0\"", CoordinateFormat.degreesMinutesSeconds(GeoPoint(50.99999999, 6.99999999)))
        assertEquals("N 50° 1' 0,0\" O 6° 0' 0,0\"", CoordinateFormat.degreesMinutesSeconds(GeoPoint(50 + 59.99 / 3600, 6.0)))
    }

    /** Einstellung „Koordinatenformat“ (M3b Teil 3): jede Anzeige-Zeile im gewählten Stil, Vorgabe dezimal wie bisher. */
    @Test
    fun lineFollowsTheChosenStyle() {
        assertEquals(CoordinateFormat.line(hoheAcht), CoordinateFormat.line(hoheAcht, CoordinateStyle.DECIMAL))
        assertEquals("N 50° 23,167' O 7° 0,667'", CoordinateFormat.line(hoheAcht, CoordinateStyle.DEGREES_MINUTES))
        assertEquals("N 50° 23' 10,0\" O 7° 0' 40,0\"", CoordinateFormat.line(hoheAcht, CoordinateStyle.DEGREES_MINUTES_SECONDS))
        assertEquals("N 50° 23' 10,0\"", CoordinateFormat.latitude(hoheAcht, CoordinateStyle.DEGREES_MINUTES_SECONDS))
        assertEquals("W 70° 40,158'", CoordinateFormat.longitude(santiago, CoordinateStyle.DEGREES_MINUTES))
        assertEquals("N 50,38611°", CoordinateFormat.latitude(GeoPoint(50.38611, 7.01111), CoordinateStyle.DECIMAL))
    }

    /** Zweite, kleine Zeile: immer ein anderes Format als die große — dezimal → Grad/Minuten, sonst dezimal. */
    @Test
    fun secondLineIsAlwaysAnotherFormat() {
        for (style in CoordinateStyle.entries) {
            val first = CoordinateFormat.line(hoheAcht, style)
            val second = CoordinateFormat.secondLine(hoheAcht, style)
            assertTrue("$style: $first / $second", first != second)
        }
        assertEquals(CoordinateFormat.line(hoheAcht), CoordinateFormat.secondLine(hoheAcht, CoordinateStyle.DEGREES_MINUTES_SECONDS))
    }

    @Test
    fun storedStyleNamesAreReadBackAndUnknownFallsBackToDecimal() {
        for (style in CoordinateStyle.entries) assertEquals(style, CoordinateStyle.fromName(style.name))
        assertEquals(CoordinateStyle.DECIMAL, CoordinateStyle.fromName(null))
        assertEquals(CoordinateStyle.DECIMAL, CoordinateStyle.fromName("UTM"))
    }

    /** Was die App anzeigt oder teilt, lässt sich wieder eingeben (z. B. vom Empfänger der SMS in dieser App). */
    @Test
    fun everyShownFormatParsesBack() {
        for (p in listOf(hoheAcht, santiago, GeoPoint(0.0, 0.0), GeoPoint(-0.5, 179.99), GeoPoint(89.9, -179.9))) {
            val texts = mapOf(
                CoordinateFormat.decimal(p) to 1e-5,
                "${CoordinateFormat.latitude(p)} ${CoordinateFormat.longitude(p)}" to 1e-5,
                CoordinateFormat.degreesMinutes(p) to 2e-5, // 0,001' ≈ 1,7e-5°
                CoordinateFormat.degreesMinutesSeconds(p) to 3e-5, // 0,1" ≈ 2,8e-5°
                "${CoordinateFormat.latitude(p, CoordinateStyle.DEGREES_MINUTES_SECONDS)} " +
                    CoordinateFormat.longitude(p, CoordinateStyle.DEGREES_MINUTES_SECONDS) to 3e-5,
            )
            for ((text, delta) in texts) {
                val r = CoordinateParser.parse(text) as? CoordinateResult.Valid ?: throw AssertionError("„$text“ nicht lesbar")
                assertEquals(text, p.lat, r.point.lat, delta)
                assertEquals(text, p.lon, r.point.lon, delta)
            }
        }
    }

    /**
     * Garmin-Leitplanke: Koordinaten- und Teilen-Kern ohne Android, damit sie später auch außerhalb der App laufen;
     * ohne Netz-Klassen, damit der Standort von hier aus nicht verschickt werden kann (Bedrohungsmodell R9).
     */
    @Test
    fun coordinatesAndShareCoreHaveNoAndroidOrNetwork() {
        val files = listOf("coordinates", "share").flatMap { pkg ->
            File("src/main/java/de/ctreitges/locuscraft/$pkg").listFiles { f -> f.extension == "kt" }!!.toList()
        }
        assertTrue(files.size >= 3)
        val token = Regex("""(?<![\w.])(android|androidx|java\.net|okhttp3)\.""")
        for (f in files) {
            val bad = f.readLines().filter { token.containsMatchIn(it.substringBefore("//")) && !it.trimStart().startsWith("*") }
            assertTrue("${f.name}: $bad", bad.isEmpty())
        }
    }

    /**
     * Bedrohungsmodell R9: Der Standort verlässt das Gerät nur über „Teilen …“ auf „Mein Standort“ — der Teilen-Intent
     * wird genau an einer Stelle gebaut (Definition) und an genau einer Stelle gestartet (MainActivity.shareLocation,
     * einziger Verweis im Knopf in MainOverlays). Zweiter Weg: „Standort per SMS teilen“ auf der Notfall-Seite, ohne SMS-App
     * als normales Teilen; auch er beginnt an genau einem Knopf.
     */
    @Test
    fun locationLeavesTheDeviceOnlyViaTheShareButton() {
        fun usesOf(call: String) = File("src/main/java").walkTopDown().filter { it.extension == "kt" }
            .flatMap { f -> f.readLines().filter { call in it }.map { f.name to it.trim() } }.toList().sortedBy { it.first }
        val uses = usesOf("shareLocationIntent(")
        assertEquals(uses.toString(), listOf("EmergencyController.kt", "LocationShareScreen.kt", "MainActivity.kt"), uses.map { it.first })
        assertTrue(uses.toString(), uses.single { it.first == "MainActivity.kt" }.second.startsWith("startActivity(shareLocationIntent("))
        // Seit dem Zerlegen (Todo 01a23197-02b7): Definition in MainActivity, der Knopf im Bildschirm darüber.
        val main = listOf("MainActivity.kt", "MainOverlays.kt")
            .joinToString("\n") { File("src/main/java/de/ctreitges/locuscraft/$it").readText() }
        assertTrue("nur aus dem Knopf: onShare = ::shareLocation", main.contains("onShare = ::shareLocation"))
        assertEquals("Verweise auf shareLocation", 1, Regex("""::shareLocation\b""").findAll(main).count())
        assertEquals("direkte Aufrufe von shareLocation", 0, Regex("""(?<!fun )\bshareLocation\(""").findAll(main).count())
        // Notfall-Seite: Definition und genau ein Aufruf, der nur am SMS-Knopf hängt.
        // Auch Verweise wie ::openLocationSms zählen.
        fun mentionsOf(name: String) = usesOf(name).filterNot { it.second.startsWith("import ") }
        val sms = mentionsOf("openLocationSms")
        assertEquals(sms.toString(), listOf("EmergencyController.kt", "SafeOverlays.kt"), sms.map { it.first })
        assertTrue(sms.toString(), sms.last().second.startsWith("onSms = { openLocationSms("))
        val pressed = usesOf("actions.onSms(")
        assertEquals(pressed.toString(), listOf("EmergencyScreen.kt"), pressed.map { it.first })
        assertTrue(pressed.toString(), pressed.single().second.startsWith("TsSecondaryButton(stringResource(R.string.safe_sms), {"))
        assertEquals("Text nur für Teilen und SMS", listOf("EmergencyController.kt", "LocationShareScreen.kt", "LocationShareScreen.kt"), usesOf("locationText(").map { it.first })
        assertEquals("nirgends sonst gebaut", listOf("EmergencyController.kt", "EmergencyController.kt"), mentionsOf("locationSmsIntent").map { it.first })
    }
}
