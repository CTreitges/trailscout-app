package de.ctreitges.locuscraft.search

import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Photon-Antwort lesen (Bedrohungsmodell R13). Die ersten drei Treffer sind gekürzt aus der echten Antwort von
 * photon.komoot.io auf „Nürburg“ am 02.12.2026 (Daten © OpenStreetMap-Mitwirkende, ODbL).
 */
class PhotonParserTest {
    private val nuerburg = """
        {"type":"FeatureCollection","features":[
         {"type":"Feature","properties":{"osm_type":"R","osm_id":1060436,"osm_key":"place","osm_value":"village","type":"city","name":"Nürburg","county":"Ahrweiler","state":"Rheinland-Pfalz","country":"Deutschland","countrycode":"DE","extra":{"admin_level":"8"},"extent":[6.9210204,50.3531435,6.9685926,50.3258798]},"geometry":{"type":"Point","coordinates":[6.9519229,50.3413391]}},
         {"type":"Feature","properties":{"osm_type":"W","osm_id":31010481,"osm_key":"tourism","osm_value":"attraction","type":"house","name":"Nürburg (Ruine)","street":"Burgplatz","city":"Nürburg","county":"Ahrweiler","state":"Rheinland-Pfalz","country":"Deutschland","postcode":"53520","countrycode":"DE"},"geometry":{"type":"Point","coordinates":[6.9534891,50.3467315]}},
         {"type":"Feature","properties":{"osm_type":"W","osm_id":186053326,"osm_key":"building","osm_value":"yes","type":"house","housenumber":"29","name":"Nürburg Quelle","street":"Hillesheimer Straße","district":"Dreis","city":"Dreis-Brück","county":"Landkreis Vulkaneifel","state":"Rheinland-Pfalz","country":"Deutschland","postcode":"54552","countrycode":"DE"},"geometry":{"type":"Point","coordinates":[6.7768923,50.2680223]}}
        ]}
    """.trimIndent()

    private fun feature(props: String, coords: String = "[6.95, 50.34]") =
        """{"type":"Feature","properties":{$props},"geometry":{"type":"Point","coordinates":$coords}}"""

    private fun answer(vararg features: String) = """{"type":"FeatureCollection","features":[${features.joinToString(",")}]}"""

    @Test
    fun realAnswerGivesNameAreaAndPoint() {
        assertEquals(
            listOf(
                Place("Nürburg", "Ahrweiler, Rheinland-Pfalz", GeoPoint(50.3413391, 6.9519229), zoom = 13.0),
                Place("Nürburg (Ruine)", "Burgplatz, 53520 Nürburg, Rheinland-Pfalz", GeoPoint(50.3467315, 6.9534891)),
                Place("Nürburg Quelle", "Hillesheimer Straße 29, 54552 Dreis-Brück, Rheinland-Pfalz", GeoPoint(50.2680223, 6.7768923)),
            ),
            PhotonParser.parse(nuerburg),
        )
    }

    @Test
    fun townWithPostcodeShowsPostcodeAndNameInsteadOfABarePostcode() {
        // Container 02.12.: „Daun“ zeigte „54550, Rheinland-Pfalz“. Echte Photon-Antwort auf „Daun“ (gekürzt, © OSM, ODbL).
        val hits = PhotonParser.parse(
            answer(
                """{"type":"Feature","properties":{"osm_key":"place","osm_value":"town","type":"city","name":"Daun","county":"Landkreis Vulkaneifel","state":"Rheinland-Pfalz","country":"Deutschland","postcode":"54550","countrycode":"DE"},"geometry":{"type":"Point","coordinates":[6.8305031,50.1962461]}}""",
                """{"type":"Feature","properties":{"osm_key":"boundary","osm_value":"administrative","type":"city","name":"Daun","county":"Landkreis Vulkaneifel","state":"Rheinland-Pfalz","country":"Deutschland","countrycode":"DE"},"geometry":{"type":"Point","coordinates":[6.8437564,50.1820227]}}""",
            ),
        )
        assertEquals(listOf("54550 Daun, Rheinland-Pfalz", "Landkreis Vulkaneifel, Rheinland-Pfalz"), hits.map { it.area })
    }

    @Test
    fun zoomFollowsTheKindOfHit() { // /code-review PR #24: Land oder Bundesland sprang auf Straßenebene (Zoom 16)
        val hits = PhotonParser.parse(
            answer(
                feature(""""name":"Deutschland","type":"country""""),
                feature(""""name":"Rheinland-Pfalz","type":"state""""),
                feature(""""name":"Landkreis Vulkaneifel","type":"county""""),
                feature(""""name":"Daun","type":"city""""),
                feature(""""name":"Burgplatz","type":"street""""),
                feature(""""name":"Ruine","type":"house""""),
                feature(""""name":"ohne Typ""""),
            ),
        )
        assertEquals(listOf(5.0, 7.0, 9.0, 13.0, 16.0, 16.0, 16.0), hits.map { it.zoom })
    }

    @Test
    fun invisibleCharactersOutsideTheBmpAndLineSeparatorsAreHandled() { // /code-review PR #24
        val hits = PhotonParser.parse(
            answer(
                feature(""""name":"A󠁁B󠁿","city":"Zeile zwei drei""""),
                feature(""""name":"Familie 👨‍👩","city":"می‌خواهم""""),
            ),
        )
        assertEquals("Tag-Zeichen raus", "AB", hits[0].name)
        assertEquals("Zeilentrenner werden Leerzeichen", "Zeile zwei drei", hits[0].area)
        assertEquals("ZWJ bleibt (Emoji-Folge)", "Familie 👨‍👩", hits[1].name)
        assertEquals("ZWNJ bleibt (Schreibweise)", "می‌خواهم", hits[1].area)
    }

    @Test
    fun emptyAnswerGivesNoHits() {
        assertEquals(emptyList<Place>(), PhotonParser.parse("""{"type":"FeatureCollection","features":[]}"""))
    }

    @Test
    fun addressWithoutNameUsesStreetAndAbroadShowsTheCountry() {
        val hits = PhotonParser.parse(answer(feature(""""street":"Rue X","housenumber":"3","city":"Liège","country":"Belgique","countrycode":"BE"""")))
        assertEquals(listOf(Place("Rue X 3", "Liège, Belgique", GeoPoint(50.34, 6.95))), hits)
    }

    @Test
    fun brokenAnswerAsWholeIsJsonException() {
        for (bad in listOf("<html>Fehler</html>", "[]", """{"features":{}}""", """{"type":"FeatureCollection"}""")) {
            assertThrows(bad, JsonException::class.java) { PhotonParser.parse(bad) }
        }
    }

    @Test
    fun brokenOrImpossibleHitsAreSkipped() {
        val hits = PhotonParser.parse(
            answer(
                "1",
                """{"type":"Feature","properties":{"name":"ohne Geometrie"}}""",
                feature(""""name":"Linie"""").replace("\"Point\"", "\"LineString\""),
                feature(""""name":"Breite 91"""", "[6.9, 91.0]"),
                feature(""""name":"Länge -181"""", "[-181.0, 50.0]"),
                feature(""""name":"Text statt Zahl"""", """["6.9", "50.3"]"""),
                feature(""""name":42"""),
                feature(""""name":"gut""""),
            ),
        )
        assertEquals(listOf("gut"), hits.map { it.name })
    }

    @Test
    fun atMostTenHits() {
        val hits = PhotonParser.parse(answer(*Array(25) { feature(""""name":"Ort $it"""") }))
        assertEquals(PhotonParser.MAX_HITS, hits.size)
        assertEquals("Ort 9", hits.last().name)
    }

    @Test
    fun invisibleFormatCharactersAndBrokenSurrogatesAreRemoved() { // Review PR #24: „Nürburg‏“ sah aus wie „Nürburg“
        val hits = PhotonParser.parse(
            answer(
                feature(""""name":"Nür​burg‏؜﻿⁠","city":"A\uD800B""""),
                feature(""""name":"${"x".repeat(PhotonParser.MAX_TEXT - 2)}🏔🏔""""),
            ),
        )
        assertEquals("Nürburg", hits[0].name)
        assertEquals("einzelnes Surrogat raus", "AB", hits[0].area)
        // Kürzen trennt kein Surrogatpaar: kein einzelnes Surrogat vor dem „…“.
        assertTrue(hits[1].name, hits[1].name.none { Character.isSurrogate(it) } || hits[1].name.dropLast(1).last().isLowSurrogate())
        assertTrue(hits[1].name.endsWith("…"))
    }

    @Test
    fun controlAndDirectionCharactersAreRemovedAndLongTextIsShortened() {
        val evil = "Gut\\u0007ort\\u202E\\nzwei   Leer\\u2066"
        val long = "A".repeat(500)
        val hits = PhotonParser.parse(answer(feature(""""name":"$evil","city":"$long""""), feature(""""name":"   ","city":"Adenau"""")))
        assertEquals("Gutort zwei Leer", hits[0].name)
        assertEquals(PhotonParser.MAX_TEXT, hits[0].area.length)
        assertTrue(hits[0].area.endsWith("…"))
        assertEquals("leerer Name → Ort als Name", "Adenau", hits[1].name)
    }
}
