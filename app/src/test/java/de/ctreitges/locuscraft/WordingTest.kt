package de.ctreitges.locuscraft

import de.ctreitges.locuscraft.navigation.AnnouncementTexts
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wortliste der App (Audit S19): ein Wort je Sache, kein „bitte“, keine Fachwörter und keine Kachelnamen. Liest strings.xml wie der
 * Nutzer sie sieht und läuft ohne Android.
 */
class WordingTest {
    private val strings: Map<String, String> = Regex("<string name=\"([^\"]+)\">(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
        .findAll(xml()).associate { it.groupValues[1] to it.groupValues[2] } +
        Regex("<plurals name=\"([^\"]+)\">(.*?)</plurals>", RegexOption.DOT_MATCHES_ALL)
            .findAll(xml()).associate { it.groupValues[1] to it.groupValues[2].replace(Regex("<[^>]*>"), " ") }

    private fun xml() = listOf(File(PATH), File("app/$PATH")).first { it.exists() }.readText()

    private fun assertNowhere(pattern: String, instead: String, except: (String) -> Boolean = { false }) {
        val found = strings.filter { (name, text) -> !except(name) && Regex(pattern).containsMatchIn(text) }
        assertTrue("„$pattern“, stattdessen: $instead\n" + found.entries.joinToString("\n") { "${it.key}: ${it.value}" }, found.isEmpty())
    }

    @Test
    fun noTextBegs() = assertNowhere("""(?i)\bbitte\b""", "direkt sagen, was zu tun ist")

    /** Kachelnamen wie E10_N50 oder N50E006 sagen dem Nutzer nichts; Gebiete heißen nach Orten. */
    @Test
    fun noTextShowsTileNames() = assertNowhere("""\b[EWNS]\d{1,3}_?[EWNS]\d{1,3}\b""", "Orte des Gebiets")

    @Test
    fun noTechnicalWords() = assertNowhere(
        """(?i)pmtiles|\bMVT\b|kachel|vektorkarte|rasterkarte|doctype|unzulässige pfade|\(\.map\)|elevate-(zip|stil)""", "Alltagswort",
    )

    @Test
    fun oneWordPerThing() {
        WORDS.forEach { (pattern, instead) -> assertNowhere(pattern, instead) }
        assertFalse(AnnouncementTexts.NO_ROUTING_DATA, "Routing-Daten" in AnnouncementTexts.NO_ROUTING_DATA)
        // Bei Koordinaten ist „Länge“ das richtige Wort.
        assertNowhere("""\bLänge\b""", "Strecke") { it.startsWith("coordinates_") }
    }

    /** Die App duzt, auch in den Ansagen. „Sie“ am Satzanfang meint eine Sache („Sie ersetzt die Karte“) und bleibt erlaubt. */
    @Test
    fun theAppSaysDu() {
        assertNowhere(FORMAL, "du, dein")
        val spoken = listOf(
            AnnouncementTexts.ARRIVED, AnnouncementTexts.OFF_ROUTE, AnnouncementTexts.BACK_ON_ROUTE, AnnouncementTexts.REROUTING,
            AnnouncementTexts.NO_ROUTING_DATA, AnnouncementTexts.NO_NEW_ROUTE, AnnouncementTexts.TRACK_BACK, AnnouncementTexts.TRACK_END,
            AnnouncementTexts.start(1500.0), AnnouncementTexts.newRoute(1500.0), AnnouncementTexts.destinationAhead(120.0),
            AnnouncementTexts.trackStart(1500.0), AnnouncementTexts.trackLeft(50.0),
        )
        assertEquals(emptyList<String>(), spoken.filter { Regex(FORMAL).containsMatchIn(it) })
        assertEquals("Du hast das Ziel erreicht.", AnnouncementTexts.ARRIVED)
        assertEquals("Du hast die Route verlassen.", AnnouncementTexts.OFF_ROUTE)
        assertEquals("In 120 Metern erreichst du das Ziel.", AnnouncementTexts.destinationAhead(120.0))
        assertEquals("Achtung, du hast den Track verlassen. Abstand 50 Meter.", AnnouncementTexts.trackLeft(50.0))
        assertEquals("Offline-Routen fehlen. Folge der Richtung zur Route.", AnnouncementTexts.NO_ROUTING_DATA)
        assertEquals("Keine neue Route gefunden. Folge der Richtung zur Route.", AnnouncementTexts.NO_NEW_ROUTE)
    }

    /** „Weiter“ allein fragt nach der Erlaubnis; eine angehaltene Aufzeichnung wird überall fortgesetzt. */
    @Test
    fun continueAndResumeAreDifferentWords() {
        assertEquals("Fortsetzen", strings["recording_resume"])
        assertEquals(strings["recording_resume"], strings["rec_action_resume"])
        assertEquals(setOf("location_continue"), strings.filterValues { it == "Weiter" }.keys)
    }

    /** Dieselbe Zahl heißt auf jedem Bildschirm gleich: Aufzeichnung, große Anzeige, geteiltes Bild. */
    @Test
    fun valuesHaveTheSameNameEverywhere() {
        fun same(word: String, vararg names: String) = names.forEach { assertEquals(it, word, strings[it]) }
        same("Strecke", "recording_distance", "ride_distance", "share_image_distance", "rtui_length", "library_sort_length")
        same("Dauer", "recording_duration", "ride_time", "share_image_duration")
        same("Bergauf", "ride_ascent", "share_image_ascent")
        same("Bergab", "share_image_descent")
        same("Auf der Karte zeigen", "library_show_on_map", "find_show", "coordinates_show")
    }

    private companion object {
        const val PATH = "src/main/res/values/strings.xml"

        /** „Sie haben“ am Satzanfang, sonst jedes großgeschriebene „Sie“, „Ihnen“, „Ihr…“ mitten im Satz. */
        const val FORMAL = """\bSie (haben|sind|können|müssen|möchten|wollen)\b|(?<=[\p{L}\d,] )(Sie|Ihnen|Ihr(e[mnrs]?)?)\b"""

        val WORDS = mapOf(
            """Routing-?[Dd]aten""" to "Offline-Routen",
            """\bDistanz\b""" to "Strecke",
            """\b(Aufstieg|Anstieg)\b""" to "bergauf",
            """\bAbstieg\b""" to "bergab",
            """(?i)\b(übernehmen|übernommen|übernahme)\b""" to "hinzufügen",
            """\bPosition\b""" to "Standort",
            """\bFührung\b""" to "Navigation",
            """\bSchnellpunkt\b""" to "Punkt",
            """Verbindung zum Internet""" to "Internetverbindung",
            """(?<!Karten)\bStil\b""" to "Kartenstil",
            """\berneut\b""" to "noch einmal",
        )
    }
}
