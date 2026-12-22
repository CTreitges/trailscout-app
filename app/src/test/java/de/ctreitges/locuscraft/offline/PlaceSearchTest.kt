package de.ctreitges.locuscraft.offline

import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Suche in der Ortsliste: Schreibweisen, Reihenfolge, gleiche Namen, Entfernung und Richtung. */
class PlaceSearchTest {
    private val here = GeoPoint(50.3356, 6.9475) // am Nürburgring

    private fun place(name: String, lat: Double, lon: Double, kind: PlaceKind = PlaceKind.VILLAGE) = MapPlace(name, kind, GeoPoint(lat, lon))

    private fun names(places: List<MapPlace>, text: String, from: GeoPoint? = here) = PlaceSearch(places).search(text, from).map { it.place.name }

    @Test
    fun accentsCaseAndHyphensDoNotMatter() {
        val places = listOf(
            place("Nürburg", 50.34, 6.95), place("Weißenthurm", 50.41, 7.45), place("Bad Neuenahr-Ahrweiler", 50.54, 7.11), place("Orléans", 47.9, 1.9),
        )
        for (text in listOf("Nürburg", "nurburg", "NÜRBURG", "  nürb ", "Nu\u0308rburg")) assertEquals(text, listOf("Nürburg"), names(places, text))
        for (text in listOf("weißen", "weissen", "WEISSEN")) assertEquals(text, listOf("Weißenthurm"), names(places, text))
        for (text in listOf("neuenahr ahrweiler", "Bad Neuenahr-A", "ahrweiler")) assertEquals(text, listOf("Bad Neuenahr-Ahrweiler"), names(places, text))
        assertEquals(listOf("Orléans"), names(places, "orleans"))
    }

    @Test
    fun startOfTheNameComesFirstThenDistance() {
        val places = listOf(
            place("Niederadenau", 50.336, 6.948), // steht ganz nah, passt aber nur im Wort
            place("Bad Adenau", 50.337, 6.949),
            place("Adenauer Forst", 50.36, 6.94),
            place("Adenaubach", 50.90, 6.94),
            place("Adenau", 51.50, 6.93, PlaceKind.TOWN),
        )
        assertEquals(listOf("Adenau", "Adenauer Forst", "Adenaubach", "Bad Adenau", "Niederadenau"), names(places, "adenau"))
    }

    @Test
    fun additionInBracketsCountsAsTheSameName() { // echte Karte: das nahe „Neustadt (Wied)“ stand hinter drei fernen
        val places = listOf(place("Neustadt", 49.35, 8.14), place("Neustadt (Wied)", 50.62, 7.43), place("Neustadtl", 50.34, 6.95))
        assertEquals(listOf("Neustadt (Wied)", "Neustadt", "Neustadtl"), names(places, "neustadt"))
        assertEquals(listOf("Neustadt (Wied)"), names(places, "Neustadt (Wied)"))
    }

    @Test
    fun sameNameInTwoPlacesShowsBothWithDistanceAndDirection() {
        val far = place("Neustadt", here.lat, here.lon + 1.0)
        val near = place("Neustadt", here.lat + 0.1, here.lon)
        val hits = PlaceSearch(listOf(far, near)).search("Neustadt", here)
        assertEquals(listOf(near, far), hits.map { it.place })
        assertEquals(11_119.0, hits[0].distanceM!!, 20.0)
        assertEquals("Nord", 0.0, hits[0].bearingDeg!!, 0.1)
        assertEquals(70_970.0, hits[1].distanceM!!, 150.0)
        assertEquals("Ost", 90.0, hits[1].bearingDeg!!, 1.0)
    }

    @Test
    fun bearingCoversAllDirections() {
        val step = 0.01
        fun to(dLat: Double, dLon: Double) = PlaceSearch.bearing(GeoPoint(0.0, 0.0), GeoPoint(dLat, dLon))
        assertEquals(45.0, to(step, step), 0.1)
        assertEquals(135.0, to(-step, step), 0.1)
        assertEquals(180.0, to(-step, 0.0), 0.1)
        assertEquals(225.0, to(-step, -step), 0.1)
        assertEquals(270.0, to(0.0, -step), 0.1)
        assertTrue(to(step, -1e-12) < 360.0)
    }

    @Test
    fun withoutLocationTheLargestComesFirstAndNoDistanceIsClaimed() {
        val hits = PlaceSearch(
            listOf(place("Kirchen", 50.8, 7.88), place("Kirchen", 50.1, 7.0, PlaceKind.HAMLET), place("Kirchen", 50.9, 7.9, PlaceKind.TOWN)),
        ).search("kirchen", null)
        assertEquals(listOf(PlaceKind.TOWN, PlaceKind.VILLAGE, PlaceKind.HAMLET), hits.map { it.place.kind })
        hits.forEach {
            assertNull(it.distanceM)
            assertNull(it.bearingDeg)
        }
    }

    @Test
    fun placeInOverlappingMapPartsIsShownOnce() {
        val places = listOf(place("Kall", 50.5400, 6.5600), place("Kall", 50.54001, 6.56001), place("Kall", 50.60, 6.70))
        assertEquals(2, PlaceSearch(places).search("Kall", here).size)
    }

    @Test
    fun saintAndUmlautSpellingsFindTheSamePlace() { // Prüfer TF-OFFLINE
        val places = listOf(place("Sankt Goar", 50.15, 7.71), place("St. Goarshausen", 50.16, 7.72), place("Nürburg", 50.34, 6.95), place("Stadtkyll", 50.35, 6.53))
        for (text in listOf("St. Goar", "st goar", "Sankt Goar")) assertEquals(text, listOf("Sankt Goar", "St. Goarshausen"), names(places, text))
        for (text in listOf("Nuerburg", "NUERBURG", "Nürburg")) assertEquals(text, listOf("Nürburg"), names(places, text))
        assertEquals("„St“ allein ist noch kein Sankt", listOf("Stadtkyll"), names(places, "st"))
        assertEquals("echtes „ue“ bleibt", listOf("Bad Neuenahr"), names(listOf(place("Bad Neuenahr", 50.54, 7.11)), "neuenahr"))
    }

    @Test
    fun townAndItsCentreOfTheSameNameAreOneHit() { // echte Karte: „Siegen“ und „Groß-Gerau“ standen doppelt da
        val places = listOf(place("Siegen", 50.8750, 8.0200, PlaceKind.SUBURB), place("Siegen", 50.8830, 8.0200, PlaceKind.TOWN), place("Siegen", 50.95, 8.02))
        val hits = PlaceSearch(places).search("Siegen", here)
        assertEquals("der größere Ort bleibt, das ferne gleichnamige Dorf auch", listOf(PlaceKind.TOWN, PlaceKind.VILLAGE), hits.map { it.place.kind })
    }

    @Test
    fun emptyShortOrUnknownTextGivesNothing() {
        val places = listOf(place("Au", 50.7, 7.6), place("Adenau", 50.38, 6.93))
        for (text in listOf("", "  ", "a", "-", "()", "xqzj")) assertEquals(text, emptyList<String>(), names(places, text))
        assertEquals(listOf("Au", "Adenau"), names(places, "Au"))
        assertEquals(emptyList<String>(), names(emptyList(), "Adenau"))
    }

    @Test
    fun atMostTwentyHits() {
        val places = List(100) { place("Dorf $it", 50.0 + it * 0.01, 7.0) }
        assertEquals(PlaceSearch.MAX_HITS, names(places, "dorf").size)
        assertEquals(3, PlaceSearch(places).search("dorf", here, limit = 3).size)
    }
}
