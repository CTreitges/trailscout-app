package de.ctreitges.locuscraft.ui

import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.search.Place
import de.ctreitges.locuscraft.search.SearchResult
import de.ctreitges.locuscraft.track.GeoPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Zweiter Schritt der Ortssuche, das Internet (M2b Teil 3): nur auf Knopf und ab 3 Zeichen, gleiche Suche nicht doppelt
 * (R16), klare Meldungen ohne Netz und bei Fehlern (R17), Treffer mit Entfernung, Zustand übersteht Drehen. Den ersten
 * Schritt auf der Karte prüft [FindScreenTest]. Die Suche selbst ist ein Platzhalter, der den übergebenen Text mitschreibt — so ist belegt, dass nur der
 * Suchtext weitergeht (R9).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SearchUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val ruine = Place("Nürburg (Ruine)", "Burgplatz, 53520 Nürburg, Rheinland-Pfalz", GeoPoint(50.3467315, 6.9534891))
    private val quelle = Place("Nürburg Quelle", "Hillesheimer Straße 29, 54552 Dreis-Brück, Rheinland-Pfalz", GeoPoint(50.2680223, 6.7768923))
    private val sent = mutableListOf<String>()

    /** Netzstatus des Geräts, wie ihn der Controller beim Fehler abfragt (TS-INTERNET). */
    private var online = false

    private fun controller(answer: SearchResult = SearchResult.Hits(listOf(ruine, quelle))) =
        SearchController(CoroutineScope(Dispatchers.Unconfined), { query ->
            sent += query
            answer
        }, online = { online }, io = Dispatchers.Unconfined, places = fakeMapPlaces()).apply { openSearch() }

    @Composable
    private fun Screen(search: SearchController, here: GeoPoint? = null, onShow: (Place) -> Unit = {}) =
        SearchScreen(search, { here }, PlaceActions(onShow, {}, {}), onNearby = {}, onEnterCoordinates = {})

    /** Beide Schritte: erst die Karte (hier keine auf dem Handy), dann das Internet. */
    private fun searchOnline() {
        rule.onNodeWithText("Suchen").performClick()
        rule.onNodeWithText("Im Internet suchen").performClick()
    }

    private fun SearchController.bothSteps() {
        submit()
        submitOnline()
    }

    @Test
    fun hitsShowNameAreaAndDistance() {
        val search = controller()
        val chosen = mutableListOf<Place>()
        rule.setContent { Screen(search, GeoPoint(50.3413391, 6.9519229), onShow = { chosen += it }) }
        rule.onNodeWithText("Ort, Adresse oder Koordinaten").performTextReplacement("  Nürburg   Ruine ")
        searchOnline()
        rule.waitForIdle()
        assertEquals("nur der Suchtext, aufgeräumt", listOf("Nürburg Ruine"), sent)
        rule.onNodeWithText("2 Treffer", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Burgplatz, 53520 Nürburg, Rheinland-Pfalz").assertIsDisplayed()
        rule.onNodeWithText("609\u00A0m entfernt, Richtung Nord").assertIsDisplayed() // lokal gerechnet (Haversine 609,8 m)
        rule.onNodeWithText("Nürburg (Ruine)").performClick()
        rule.onNodeWithText("Auf der Karte zeigen").performClick()
        assertEquals(listOf(ruine), chosen)
    }

    @Test
    fun enterKeyAsksOnlyTheMap() { // TF-FIND: Enter schickt nichts mehr ab, erst „Im Internet suchen“
        val search = controller()
        rule.setContent { Screen(search) }
        rule.onNodeWithText("Ort, Adresse oder Koordinaten").performTextReplacement("Nürburg")
        rule.onNodeWithText("Ort, Adresse oder Koordinaten").performImeAction()
        rule.waitForIdle()
        assertTrue(sent.isEmpty())
        rule.onNodeWithText("Im Internet suchen").performClick()
        assertEquals(listOf("Nürburg"), sent)
        rule.onNodeWithText("Nürburg Quelle").assertIsDisplayed()
    }

    @Test
    fun tooShortTextShowsHintAndSendsNothing() {
        val search = controller()
        rule.setContent { Screen(search) }
        rule.onNodeWithText("Ort, Adresse oder Koordinaten").performTextReplacement(" a b ")
        searchOnline()
        // /code-review PR #24: Zahl aus SearchQuery.MIN_CHARS, und Leerzeichen zählen nicht — das sagt der Text jetzt.
        rule.onNodeWithText("Bitte mindestens 3 Zeichen (ohne Leerzeichen) eingeben.").assertIsDisplayed()
        assertTrue(sent.isEmpty())
        search.edit("abc")
        assertEquals("Tippen nimmt den Hinweis weg", SearchStatus.IDLE, search.status)
    }

    @Test
    fun withoutNetworkTheMessageIsClear() {
        val search = controller(SearchResult.NoConnection("UnknownHostException"))
        rule.setContent { Screen(search) }
        rule.onNodeWithText("Ort, Adresse oder Koordinaten").performTextReplacement("Nürburg")
        searchOnline()
        rule.onNodeWithText("Keine Internetverbindung", substring = true).assertIsDisplayed()
        assertTrue(search.open)
        assertTrue(search.hits.isEmpty())
    }

    @Test
    fun slowServiceWithWorkingNetworkIsNotNoInternet() { // TS-INTERNET: photon brauchte am 09.12. ≈ 30 s
        online = true
        val search = controller(SearchResult.Timeout("SocketTimeoutException: Read timed out"))
        rule.setContent { Screen(search) }
        rule.onNodeWithText("Ort, Adresse oder Koordinaten").performTextReplacement("Nürburg")
        searchOnline()
        assertEquals(SearchStatus.SLOW, search.status)
        rule.onNodeWithText("Der Suchdienst antwortet gerade sehr langsam", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Keine Internetverbindung", substring = true).assertDoesNotExist()
    }

    @Test
    fun unreachableServiceWithWorkingNetworkIsNotNoInternet() { // TS-INTERNET: z. B. TLS-Fehler, Verbindung abgewiesen
        online = true
        val search = controller(SearchResult.NoConnection("ConnectException")).apply { edit("Nürburg") }
        search.bothSteps()
        assertEquals(SearchStatus.FAILED, search.status)
    }

    @Test
    fun withoutNetworkEveryNetworkErrorSaysNoInternet() { // TS-INTERNET: auch eine Zeitüberschreitung ohne Netz
        for (answer in listOf(SearchResult.NoConnection("UnknownHostException"), SearchResult.Timeout("x"))) {
            val search = controller(answer).apply { edit("Nürburg") }
            search.bothSteps()
            assertEquals(answer.toString(), SearchStatus.NO_CONNECTION, search.status)
        }
    }

    @Test
    fun networkStateIsReadAtEachFailure() { // TS-INTERNET: nicht einmal beim Start, sondern bei jedem Fehler neu
        val search = controller(SearchResult.NoConnection("UnknownHostException")).apply { edit("Nürburg") }
        search.bothSteps()
        assertEquals(SearchStatus.NO_CONNECTION, search.status)
        online = true // WLAN wieder da, Suchdienst aber nicht erreichbar
        search.bothSteps()
        assertEquals(SearchStatus.FAILED, search.status)
    }

    @Test
    fun serverErrorsAndBrokenAnswersSayTheServiceIsNotAnswering() {
        for (answer in listOf(SearchResult.ServerError(503), SearchResult.BadResponse("kaputt"))) {
            val search = controller(answer).apply { edit("Nürburg") }
            search.bothSteps()
            assertEquals(answer.toString(), SearchStatus.FAILED, search.status)
        }
        rule.setContent { Screen(controller(SearchResult.ServerError(503)).apply { edit("Nürburg"); bothSteps() }) }
        rule.onNodeWithText("Der Suchdienst antwortet gerade nicht richtig", substring = true).assertIsDisplayed()
    }

    @Test
    fun emptyAnswerSaysNothingFound() {
        val search = controller(SearchResult.Hits(emptyList()))
        rule.setContent { Screen(search) }
        rule.onNodeWithText("Ort, Adresse oder Koordinaten").performTextReplacement("xqzjvwqk")
        searchOnline()
        rule.onNodeWithText("Nichts gefunden", substring = true).assertIsDisplayed()
        assertEquals(SearchStatus.EMPTY, search.status)
    }

    @Test
    fun sameSearchTwiceSendsOnlyOnce() { // R16: den öffentlichen Dienst schonen
        val search = controller().apply { edit("Nürburg") }
        search.bothSteps()
        search.submitOnline()
        search.edit("Nürburg ")
        search.submitOnline()
        assertEquals(listOf("Nürburg"), sent)
        search.edit("Adenau")
        search.bothSteps()
        assertEquals(listOf("Nürburg", "Adenau"), sent)
    }

    @Test
    fun oldHitsDisappearWhenANewSearchStarts() { // /code-review PR #24: Nürburg-Treffer standen unter „Adenau“
        val io = StandardTestDispatcher()
        val search = SearchController(CoroutineScope(Dispatchers.Unconfined), { query ->
            sent += query
            SearchResult.Hits(listOf(ruine, quelle))
        }, io = io, places = fakeMapPlaces()).apply { openSearch() }
        search.edit("Nürburg")
        search.bothSteps()
        io.scheduler.advanceUntilIdle()
        assertEquals(listOf(ruine, quelle), search.hits)
        search.edit("Adenau")
        search.bothSteps()
        assertEquals(SearchStatus.LOADING, search.status)
        assertTrue("während der neuen Suche keine alten Treffer", search.hits.isEmpty())
        search.close()
        search.openSearch()
        assertEquals(SearchStatus.IDLE, search.status)
        assertTrue("nach Abbruch keine alten Treffer", search.hits.isEmpty())
    }

    @Test
    fun hitZoomSurvivesRotation() { // /code-review PR #24: Zoom je Treffer (Land weit, Haus nah)
        val land = Place("Rheinland-Pfalz", "Deutschland", GeoPoint(49.9, 7.4), zoom = 7.0)
        val search = controller(SearchResult.Hits(listOf(land, ruine))).apply { edit("Rheinland") }
        search.bothSteps()
        val restored = SearchController(CoroutineScope(Dispatchers.Unconfined), { error("keine neue Anfrage") }, io = Dispatchers.Unconfined, places = fakeMapPlaces())
        restored.restoreState(Bundle().also(search::saveState))
        assertEquals(listOf(7.0, 16.0), restored.hits.map { it.zoom })
    }

    @Test
    fun failedSearchCanBeRepeated() { // kein Netz → später noch einmal
        val search = controller(SearchResult.NoConnection("x")).apply { edit("Nürburg") }
        search.bothSteps()
        search.bothSteps()
        assertEquals(listOf("Nürburg", "Nürburg"), sent)
    }

    @Test
    fun stateSurvivesRotation() {
        val search = controller().apply { edit("Nürburg") }
        search.bothSteps()
        val saved = Bundle().also(search::saveState)
        val restored = SearchController(CoroutineScope(Dispatchers.Unconfined), { error("keine neue Anfrage") }, io = Dispatchers.Unconfined, places = fakeMapPlaces())
        restored.restoreState(saved)
        assertTrue(restored.open)
        assertEquals("Nürburg", restored.input)
        assertEquals(SearchStatus.HITS, restored.status)
        assertEquals(listOf(ruine, quelle), restored.hits)
        restored.submitOnline() // gleiche Suche nach dem Drehen: keine Anfrage
    }

    @Test
    fun chosenHitIsShownWithItsNameInThePanel() {
        val coords = CoordinatesController()
        coords.showFound(ruine.point, ruine.name)
        assertEquals(ruine.point, coords.target)
        assertEquals("Nürburg (Ruine)", coords.label)
        val saved = Bundle().also(coords::saveState)
        assertEquals("Nürburg (Ruine)", CoordinatesController().apply { restoreState(saved) }.label)
        coords.clearTarget()
        assertNull(coords.label)
        rule.setContent {
            MapWithWork(targetWork(ruine.point, ruine.name, noStart = false, navigating = false, TargetActions()))
        }
        rule.onNodeWithText("Nürburg (Ruine)").assertIsDisplayed()
        rule.onNodeWithText("N 50,34673°   O 6,95349°").assertIsDisplayed()
        rule.onNodeWithText("Route hierher").assertIsDisplayed()
    }

    @Test
    fun typedCoordinatesHaveNoName() {
        val coords = CoordinatesController()
        coords.showFound(ruine.point, ruine.name)
        coords.openEntry()
        coords.edit("50.3 6.9")
        coords.submit()
        assertNull(coords.label)
    }
}
