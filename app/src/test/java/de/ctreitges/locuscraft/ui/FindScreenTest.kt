package de.ctreitges.locuscraft.ui

import android.content.Context
import android.os.Bundle
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.coordinates.PositionTexts
import de.ctreitges.locuscraft.library.MemoryLibraryDao
import de.ctreitges.locuscraft.offline.IndexedPlaces
import de.ctreitges.locuscraft.offline.MapPlace
import de.ctreitges.locuscraft.offline.NearbyKind
import de.ctreitges.locuscraft.offline.PlaceKind
import de.ctreitges.locuscraft.search.Place
import de.ctreitges.locuscraft.search.SearchResult
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.components.show
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * „Ort suchen“ als ein Einstieg (TF-FIND): erst die Karte auf dem Handy, dann auf Wunsch das Internet; Koordinaten im
 * Suchfeld; was ohne Karte und ohne Treffer dasteht; Schließen bricht ab. [sent] schreibt mit, was ins Internet ginge.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FindScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val here = GeoPoint(50.3413391, 6.9519229)
    private val adenau = MapPlace("Adenau", PlaceKind.TOWN, GeoPoint(50.3829, 6.9306))
    private val online = Place("Burgplatz", "53520 Nürburg", GeoPoint(50.3467, 6.9534))
    private val sent = mutableListOf<String>()
    private val recorded = RecordedActions()
    private val nearby = mutableListOf<NearbyKind>()
    private var coordinatesOpened = 0

    private fun controller(places: MapPlaces = fakeMapPlaces(listOf(adenau), here)) =
        SearchController(CoroutineScope(Dispatchers.Unconfined), { query ->
            sent += query
            SearchResult.Hits(listOf(online))
        }, io = Dispatchers.Unconfined, places = places).apply { openSearch() }

    private fun showScreen(search: SearchController, at: GeoPoint? = here, fontScale: Float = 1f) = rule.show(fontScale) {
        SearchScreen(search, { at }, recorded.actions, onNearby = { nearby += it }, onEnterCoordinates = { coordinatesOpened++ })
    }

    private fun type(text: String) = rule.onNode(hasSetTextAction()).performTextReplacement(text)
    private fun tap(text: String) = rule.onNodeWithText(text).performScrollTo().performClick()
    private fun sees(text: String) = rule.onNodeWithText(text).performScrollTo().assertIsDisplayed()

    @Test
    fun searchAsksTheMapFirstAndSendsNothing() {
        showScreen(controller())
        rule.onNodeWithText("Im Internet suchen").assertDoesNotExist()
        type("adenau")
        tap("Suchen")
        sees("1 Treffer auf deiner Karte")
        sees("Adenau")
        sees("Stadt")
        sees("4,86\u00A0km entfernt, Richtung Nord")
        assertTrue("Der erste Schritt bleibt auf dem Handy", sent.isEmpty())
    }

    @Test
    fun internetIsTheSecondStepAndGetsOnlyTheText() {
        showScreen(controller())
        type(" Burgplatz  Nürburg ")
        rule.onNode(hasSetTextAction()).performImeAction()
        sees("Auf deiner Karte nicht gefunden. Straßen und Adressen findet nur die Suche im Internet.")
        sees("Findet auch Straßen und Adressen. Nur der Suchtext geht an photon.komoot.io, nicht dein Standort.")
        assertTrue(sent.isEmpty())
        tap("Im Internet suchen")
        sees("1 Treffer im Internet")
        sees("53520 Nürburg")
        assertEquals("nur der Text, auch wenn der Standort bekannt ist", listOf("Burgplatz Nürburg"), sent)
        rule.onNodeWithText("Im Internet suchen").assertDoesNotExist()
    }

    @Test
    fun aHitOffersShowRouteAndSave() {
        showScreen(controller())
        type("Adenau")
        tap("Suchen")
        rule.onNodeWithText("Route hierher").assertDoesNotExist()
        rule.onAllNodesWithText("Adenau")[1].performScrollTo().performClick() // [0] ist das Suchfeld
        tap("Auf der Karte zeigen")
        tap("Route hierher")
        tap("Als Punkt speichern")
        for (list in listOf(recorded.shown, recorded.routed, recorded.saved)) {
            assertEquals(listOf("Adenau" to adenau.point), list.map { it.name to it.point })
        }
        assertEquals("eine Stadt füllt die Karte weiter als ein Haus", 13.0, recorded.shown.single().zoom, 0.0)
        rule.onAllNodesWithText("Adenau")[1].performScrollTo().performClick()
        rule.onNodeWithText("Route hierher").assertDoesNotExist()
    }

    @Test
    fun coordinatesInTheFieldAreRecognizedAndNeverSent() {
        val search = controller()
        showScreen(search)
        type("50.3829, 6.9306")
        sees("Das sind Koordinaten. Was möchtest du tun?")
        sees("N 50,38290°   O 6,93060°")
        sees("4,86\u00A0km entfernt, Richtung Nord")
        rule.onNodeWithText("Suchen").assertDoesNotExist()
        rule.onNodeWithText("Im Internet suchen").assertDoesNotExist()
        rule.onNode(hasSetTextAction()).performImeAction()
        assertEquals("Enter zeigt den Ort", listOf(adenau.point), recorded.shown.map { it.point })
        tap("Route hierher")
        tap("Als Punkt speichern")
        assertEquals(listOf(adenau.point), recorded.routed.map { it.point })
        assertEquals(listOf(adenau.point), recorded.saved.map { it.point })
        search.submit()
        search.submitOnline()
        assertTrue("Koordinaten gehen nie ins Internet", sent.isEmpty())
        type("Adenau")
        rule.onNodeWithText("Das sind Koordinaten. Was möchtest du tun?").assertDoesNotExist()
        sees("Suchen")
    }

    /** Prüfung TF-FIND, Runde 1: Koordinaten in fremder Schreibweise und der eigene „Mein Standort“-Text gingen an Photon. */
    @Test
    fun noTextWithAPositionIsEverSent() {
        val offered = mutableListOf<String>()
        for (text in PositionTexts.READABLE + PositionTexts.UNREADABLE) {
            for (places in listOf(fakeMapPlaces(listOf(adenau), here), fakeMapPlaces(places = null))) {
                val search = controller(places)
                search.edit(text)
                search.submit()
                if (search.offersOnline) offered += text
                search.submitOnline()
                val restored = controller(places).apply { restoreState(Bundle().also(search::saveState)) }
                if (restored.offersOnline) offered += "nach dem Drehen: $text"
                restored.submitOnline()
                restored.submit()
                restored.submitOnline()
            }
        }
        assertEquals("ging ins Internet", emptyList<String>(), sent.distinct())
        assertEquals("Knopf angeboten", emptyList<String>(), offered)
    }

    /** Gegenrichtung: Die Sperre hält keine gewöhnliche Suche auf. */
    @Test
    fun ordinarySearchesStillReachTheInternet() {
        for (text in PositionTexts.SEARCHES) {
            controller().apply { edit(text) }.run {
                submit()
                assertTrue("nicht angeboten: $text", offersOnline)
                submitOnline()
            }
        }
        assertEquals(PositionTexts.SEARCHES, sent)
    }

    /** Ein alter Zustand kann den Knopf noch anbieten; die Sperre vor dem Absenden hängt nicht davon ab. */
    @Test
    fun theLockHoldsForARestoredOldState() {
        val saved = Bundle().also(controller().apply { edit("Adenau"); submit() }::saveState)
        saved.putString("search.input", "geo:50.3467,6.9534")
        saved.putString("search.status", SearchStatus.MAP_EMPTY.name)
        controller().apply { restoreState(saved) }.submitOnline()
        assertTrue(sent.isEmpty())
    }

    @Test
    fun aPositionWithExtrasGetsTheThreeButtonsAndTheReason() {
        showScreen(controller())
        type("Koordinaten: (50.3829, 6.9306)")
        sees("Das sind Koordinaten. Was möchtest du tun?")
        sees("Die App sucht sie nicht im Internet. So bleibt dein Standort bei dir.")
        tap("Auf der Karte zeigen")
        assertEquals(listOf(adenau.point), recorded.shown.map { it.point })
    }

    @Test
    fun anUnreadablePositionSaysWhyItIsNotSearchedOnline() {
        showScreen(controller())
        type("32U 354321 5578901")
        tap("Suchen")
        sees("Das sieht nach Koordinaten aus. Die App schickt sie nicht ins Internet, so bleibt dein Standort bei dir. Suchst du einen Ort? Dann schreibe nur den Namen.")
        rule.onNodeWithText("Im Internet suchen").assertDoesNotExist()
        rule.onNodeWithText("Auf deiner Karte nicht gefunden", substring = true).assertDoesNotExist()
        sees("Koordinaten eingeben")
    }

    /** Prüfung TF-FIND, P2a: Nach „nicht gefunden“ ging neuer Text ins Internet, ohne dass die Karte gefragt wurde. */
    @Test
    fun newTextStartsAgainWithTheMap() {
        val search = controller()
        showScreen(search)
        type("Xyzdorf")
        tap("Suchen")
        sees("Im Internet suchen")
        type("Adenau")
        rule.onNodeWithText("Im Internet suchen").assertDoesNotExist()
        rule.onNodeWithText("Auf deiner Karte nicht gefunden", substring = true).assertDoesNotExist()
        search.submitOnline()
        assertTrue("neuer Text ging ohne Kartensuche hinaus", sent.isEmpty())
        tap("Suchen")
        sees("1 Treffer auf deiner Karte")
        type("Bonn")
        rule.onNodeWithText("Stadt").assertDoesNotExist()
    }

    /** Prüfung TF-FIND, P2b: „Adenau“ stand als Treffer unter „Bonn“. */
    @Test
    fun aLateResultDoesNotAppearUnderNewText() {
        val started = CountDownLatch(1)
        val interrupted = CountDownLatch(1)
        val go = CountDownLatch(1)
        val search = backgroundSearch(load = { _, _ ->
            started.countDown()
            try {
                go.await()
            } catch (_: InterruptedException) {
                interrupted.countDown() // Karte war trotzdem gerade fertig gelesen
            }
            IndexedPlaces(listOf(adenau), emptyList())
        })
        search.edit("Adenau")
        search.submit()
        assertTrue(started.await(5, TimeUnit.SECONDS))
        search.edit("Bonn")
        val stopped = interrupted.await(2, TimeUnit.SECONDS)
        go.countDown()
        Thread.sleep(300)
        assertEquals("alter Treffer unter neuem Text", emptyList<String>(), search.hits.map { it.name })
        assertEquals(SearchStatus.IDLE, search.status)
        assertTrue("altes Lesen läuft weiter", stopped)
    }

    @Test
    fun withoutMapTheInternetIsOffered() {
        showScreen(controller(fakeMapPlaces(places = null)))
        type("Adenau")
        tap("Suchen")
        sees("Auf dem Handy ist keine OpenAndroMaps-Karte. Ohne sie geht die Suche nur im Internet.")
        assertTrue(sent.isEmpty())
        tap("Im Internet suchen")
        assertEquals(listOf("Adenau"), sent)
    }

    @Test
    fun aMapWithoutPlacesIsNotAMissingPlace() {
        showScreen(controller(fakeMapPlaces(places = emptyList())))
        type("Adenau")
        tap("Suchen")
        sees("In deiner Karte wurden keine Orte gefunden. Suche im Internet.")
        rule.onNodeWithText("Auf deiner Karte nicht gefunden", substring = true).assertDoesNotExist()
    }

    @Test
    fun anUnreadableMapIsMentionedAndReadAgainNextTime() {
        var reads = 0
        val places = fakeMapPlaces(listOf(adenau), load = { maps, _ ->
            reads++
            IndexedPlaces(listOf(adenau), if (reads == 1) maps else emptyList())
        })
        showScreen(controller(places))
        type("Adenau")
        tap("Suchen")
        sees("Ein Teil deiner Karten ließ sich nicht lesen. Es können Orte fehlen.")
        tap("Suchen")
        rule.onNodeWithText("Ein Teil deiner Karten", substring = true).assertDoesNotExist()
        tap("Suchen")
        assertEquals("vollständig gelesen: nicht noch einmal", 2, reads)
    }

    @Test
    fun theFirstReadingShowsItsProgress() {
        val reading = CountDownLatch(1)
        val go = CountDownLatch(1)
        val search = backgroundSearch(load = { _, onProgress ->
            onProgress(40)
            reading.countDown()
            go.await()
            IndexedPlaces(listOf(adenau), emptyList())
        })
        showScreen(search)
        type("Adenau")
        tap("Suchen")
        assertTrue(reading.await(5, TimeUnit.SECONDS))
        rule.waitForIdle()
        sees("Lese die Orte aus deiner Karte: 40 %. Das dauert nur beim ersten Mal so lange.")
        go.countDown()
        rule.waitUntil(5_000) { search.status == SearchStatus.MAP_HITS }
    }

    @Test
    fun closingStopsReadingTheMap() {
        val started = CountDownLatch(1)
        val interrupted = CountDownLatch(1)
        val search = backgroundSearch(load = { _, _ -> hang(started, interrupted) })
        search.edit("Adenau")
        search.submit()
        assertTrue(started.await(5, TimeUnit.SECONDS))
        assertEquals(SearchStatus.READING, search.status)
        search.close()
        assertTrue("Lesen läuft nach dem Schließen weiter", interrupted.await(5, TimeUnit.SECONDS))
        assertFalse(search.open)
        assertEquals(SearchStatus.IDLE, search.status)
        assertTrue(search.hits.isEmpty())
    }

    @Test
    fun closingStopsTheInternetSearch() {
        val started = CountDownLatch(1)
        val interrupted = CountDownLatch(1)
        val search = SearchController(
            CoroutineScope(Dispatchers.Unconfined), { hang(started, interrupted) }, io = Dispatchers.IO, places = fakeMapPlaces(),
        ).apply { openSearch() }
        search.edit("Adenau")
        search.submit()
        search.submitOnline()
        assertTrue(started.await(5, TimeUnit.SECONDS))
        search.close()
        assertTrue("Anfrage läuft nach dem Schließen weiter", interrupted.await(5, TimeUnit.SECONDS))
        assertEquals(SearchStatus.IDLE, search.status)
    }

    @Test
    fun nearbyTilesAndTheCoordinateFormAreOneTapAway() {
        showScreen(controller())
        tap("Einkehr")
        tap("Koordinaten eingeben")
        assertEquals(listOf(NearbyKind.FOOD), nearby)
        assertEquals(1, coordinatesOpened)
    }

    @Test
    fun mapHitsAndCoordinatesSurviveRotation() {
        val search = controller().apply { edit("Adenau") }
        search.submit()
        val restored = controller().apply { restoreState(Bundle().also(search::saveState)) }
        assertEquals(SearchStatus.MAP_HITS, restored.status)
        assertEquals(listOf(adenau.point), restored.hits.map { it.point })
        search.edit("50.3829, 6.9306")
        assertEquals(adenau.point, controller().apply { restoreState(Bundle().also(search::saveState)) }.coordinate)
    }

    @Test
    fun everythingStaysReachableAtDoubleFontSizeWithoutPosition() {
        showScreen(controller(), at = null, fontScale = 2f)
        type("Adenau")
        tap("Suchen")
        rule.onAllNodesWithText("entfernt", substring = true).assertCountEquals(0)
        rule.onAllNodesWithText("Adenau")[1].performScrollTo().performClick()
        for (button in listOf("Auf der Karte zeigen", "Route hierher", "Als Punkt speichern", "Im Internet suchen", "Koordinaten eingeben")) {
            rule.onNodeWithText(button).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        }
    }

    @Test
    fun aCoordinateIsShownWithoutAName() {
        val coords = CoordinatesController()
        coords.showFound(adenau.point, null)
        assertEquals(adenau.point, coords.target)
        assertNull(coords.label)
    }

    private fun backgroundSearch(load: (List<File>, (Int) -> Unit) -> IndexedPlaces) = SearchController(
        CoroutineScope(Dispatchers.Unconfined), { error("kein Internet") }, io = Dispatchers.IO,
        places = fakeMapPlaces(listOf(adenau), load = load),
    ).apply { openSearch() }

    /** Hängt, bis der Thread unterbrochen wird, wie eine langsame Karte oder ein Dienst, der nicht antwortet. */
    private fun hang(started: CountDownLatch, interrupted: CountDownLatch): Nothing = try {
        started.countDown()
        CountDownLatch(1).await()
        error("nie erreicht")
    } catch (e: InterruptedException) {
        interrupted.countDown()
        throw e
    }

    /** Prüfer TF-FIND: Nach „Als Punkt speichern“ steht man wieder in der Trefferliste, die Karte ist verdeckt. */
    @Test
    fun savedPointIsConfirmedAboveTheHits() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val messages = MapMessages(context.resources)
        val library = LibraryController(context, CoroutineScope(Dispatchers.Unconfined), MemoryLibraryDao()) {}
        val focused = object : WindowInfo {
            override val isWindowFocused = true
        }
        val search = controller()
        rule.show(1f) {
            CompositionLocalProvider(LocalWindowInfo provides focused) {
                val recent = messages.recent()
                FindFrame(recent, onDismiss = { closeLibraryMessage(library, messages, recent) }) {
                    SearchScreen(search, { here }, recorded.actions, onNearby = {}, onEnterCoordinates = {})
                }
            }
        }
        type("adenau")
        tap("Suchen")
        val saved = context.getString(R.string.point_saved, "Adenau")
        repeat(2) { // zweimal derselbe Name: jede Meldung kommt neu
            rule.runOnIdle { messages.say(saved) }
            rule.onNodeWithText(saved).assertIsDisplayed()
            sees("1 Treffer auf deiner Karte")
            rule.mainClock.advanceTimeBy(1_100) // die Knöpfe ruhen wie an jeder Meldung zuerst eine Sekunde
            rule.onNodeWithText("Schließen").performClick()
            rule.onNodeWithText(saved).assertDoesNotExist()
        }
    }
}
