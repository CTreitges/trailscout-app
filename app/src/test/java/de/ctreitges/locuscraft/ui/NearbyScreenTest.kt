package de.ctreitges.locuscraft.ui

import android.os.Bundle
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.offline.NearbyAccess
import de.ctreitges.locuscraft.offline.NearbyCoverage
import de.ctreitges.locuscraft.offline.NearbyKind
import de.ctreitges.locuscraft.offline.NearbyPlace
import de.ctreitges.locuscraft.offline.NearbyResult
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
 * „In der Nähe“ (TF-FIND): acht Kacheln, Umkreis, Trefferliste und die drei Fälle der Abdeckung. „Nichts eingetragen“
 * darf nur dastehen, wenn die Karte den ganzen Umkreis abdeckt.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NearbyScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private var here: GeoPoint? = GeoPoint(50.3413391, 6.9519229)
    private var old = false
    private var maps = listOf(File("/karten/test.map"))
    private var answer = NearbyResult(emptyList(), NearbyCoverage.COMPLETE, emptyList())
    private val asked = mutableListOf<Triple<GeoPoint, Double, Set<NearbyKind>>>()
    private val recorded = RecordedActions()
    private var allowed = 0
    private var settings = 0

    private val cafe = NearbyPlace("Café am Ring", NearbyKind.FOOD, "cafe", GeoPoint(50.35, 6.95), 970.0, 350.0, NearbyAccess.UNKNOWN)
    private val hut = NearbyPlace(null, NearbyKind.SHELTER, "shelter", GeoPoint(50.36, 6.95), 2080.0, 90.0, NearbyAccess.RESTRICTED)

    private fun controller() = NearbyController(
        CoroutineScope(Dispatchers.Unconfined),
        read = { _, center, radius, kinds ->
            asked += Triple(center, radius, kinds)
            answer
        },
        maps = { maps },
        here = { here },
        isOld = { old },
        io = Dispatchers.Unconfined,
    )

    private fun showScreen(nearby: NearbyController, locationAllowed: Boolean = true, fontScale: Float = 1f) = rule.show(fontScale) {
        NearbyScreen(nearby, locationAllowed, recorded.actions, NearbyActions({ allowed++ }, { settings++ }))
    }

    private fun list(kind: NearbyKind, coverage: NearbyCoverage, vararg places: NearbyPlace): NearbyController {
        answer = NearbyResult(places.toList(), coverage, emptyList())
        return controller().apply { show(kind) }.also { showScreen(it) }
    }

    private fun sees(text: String) {
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text))
        rule.onNodeWithText(text).assertIsDisplayed()
    }

    private fun tap(text: String) {
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text))
        rule.onNodeWithText(text).performClick()
    }

    private fun seesNothingLike(text: String) = rule.onAllNodesWithText(text, substring = true).assertCountEquals(0)

    @Test
    fun eightTilesEachSearchTheirKind() {
        val nearby = controller().apply { openTiles() }
        showScreen(nearby)
        val tiles = listOf(
            "Einkehr" to NearbyKind.FOOD, "Trinkwasser" to NearbyKind.WATER, "Schutzhütte" to NearbyKind.SHELTER, "WC" to NearbyKind.TOILET,
            "Bus & Bahn" to NearbyKind.TRANSIT, "Parkplatz" to NearbyKind.PARKING, "Aussicht" to NearbyKind.VIEWPOINT,
            "Arzt & Apotheke" to NearbyKind.MEDICAL,
        )
        for ((label, kind) in tiles) {
            rule.onNode(hasText(label) and hasClickAction()).performScrollTo().assertHeightIsAtLeast(88.dp).performClick()
            rule.onNodeWithText(label).assertIsDisplayed() // jetzt die Überschrift der Liste
            assertEquals(setOf(kind), asked.last().third)
            rule.runOnIdle { nearby.back() }
        }
        assertEquals(8, asked.size)
        assertEquals("5 km um den eigenen Standort", here to 5_000.0, asked.last().let { it.first to it.second })
    }

    @Test
    fun hitsShowNameKindDistanceAndDirection() {
        list(NearbyKind.FOOD, NearbyCoverage.COMPLETE, cafe)
        sees("1 Treffer, das Nächste zuerst")
        sees("Öffnungszeiten stehen nicht in der Karte.")
        sees("Café am Ring")
        sees("Café")
        sees("970\u00A0m entfernt, Richtung Nord")
        seesNothingLike("deckt den Umkreis")
        tap("Café am Ring")
        tap("Auf der Karte zeigen")
        tap("Route hierher")
        tap("Als Punkt speichern")
        for (places in listOf(recorded.shown, recorded.routed, recorded.saved)) {
            assertEquals(listOf("Café am Ring" to cafe.point), places.map { it.name to it.point })
        }
    }

    @Test
    fun aHutWithoutNameIsCalledByItsKindAndClosedOnesAreMarked() {
        list(NearbyKind.SHELTER, NearbyCoverage.COMPLETE, hut)
        assertEquals("Überschrift und Treffer", 2, rule.onAllNodesWithText("Schutzhütte").fetchSemanticsNodes().size)
        rule.onNodeWithText("Laut Karte nicht für alle zugänglich", substring = true).assertExists()
        seesNothingLike("Öffnungszeiten")
        tap("2,08\u00A0km entfernt, Richtung Ost")
        tap("Als Punkt speichern")
        assertEquals("Schutzhütte", recorded.saved.single().name)
    }

    /** Prüfbericht TF-FIND: Unbekannter Zugang ist der Normalfall und sah aus wie frei. */
    @Test
    fun unknownAccessIsSaidAboveTheList() {
        list(NearbyKind.FOOD, NearbyCoverage.COMPLETE, cafe, cafe.copy(name = "Zweites", access = NearbyAccess.RESTRICTED))
        sees("Ob ein Ort für alle zugänglich ist, steht oft nicht in der Karte. Achte vor Ort auf Schilder.")
    }

    @Test
    fun withoutUnknownAccessNothingIsSaidAboutIt() {
        list(NearbyKind.SHELTER, NearbyCoverage.COMPLETE, hut)
        seesNothingLike("zugänglich ist, steht oft nicht")
    }

    @Test
    fun anOldPositionIsNamedAndCanBeRefreshed() {
        old = true
        val nearby = list(NearbyKind.FOOD, NearbyCoverage.COMPLETE, cafe)
        sees("Dein Standort ist nicht aktuell. Die Entfernungen gelten für die Stelle, an der du zuletzt warst.")
        val saved = Bundle().also(nearby::saveState)
        old = false
        assertTrue("nach dem Drehen gilt die Liste weiter für die alte Stelle", controller().apply { restoreState(saved) }.fromOldPosition)
        here = GeoPoint(50.36, 6.97)
        tap("Noch einmal versuchen")
        assertEquals(here, asked.last().first)
        seesNothingLike("nicht aktuell")
    }

    @Test
    fun nothingNearbyOnlyWithFullCoverage() {
        list(NearbyKind.WATER, NearbyCoverage.COMPLETE)
        sees("Im Umkreis von 5 km ist auf der Karte nichts eingetragen.")
        sees("Wähle oben einen größeren Umkreis.")
        tap("15 km")
        sees("Im Umkreis von 15 km ist auf der Karte nichts eingetragen.")
        seesNothingLike("größeren Umkreis")
    }

    @Test
    fun partialCoverageWithoutHitsNeverSaysNothingNearby() {
        list(NearbyKind.WATER, NearbyCoverage.PARTIAL)
        rule.onNodeWithText("Die Karte deckt den Umkreis nicht ganz ab.", substring = true).assertIsDisplayed()
        seesNothingLike("Im Umkreis von")
        seesNothingLike("Treffer")
    }

    @Test
    fun partialCoverageWithHitsWarnsThatCloserOnesMayExist() {
        list(NearbyKind.FOOD, NearbyCoverage.PARTIAL, cafe)
        sees("1 Treffer, das Nächste zuerst")
        sees("Die Karte deckt den Umkreis nicht ganz ab. Es kann Näheres geben.")
    }

    @Test
    fun noDataIsNotNothingNearby() {
        list(NearbyKind.WATER, NearbyCoverage.NONE)
        sees("Die Karte hat hier keine Daten.")
        seesNothingLike("Im Umkreis von")
    }

    @Test
    fun radiusOffersTwoFiveAndFifteenKilometers() {
        val nearby = list(NearbyKind.FOOD, NearbyCoverage.COMPLETE, cafe)
        rule.onNodeWithText("5 km").assertIsSelected()
        rule.onAllNodesWithText("1 km").assertCountEquals(0)
        for ((label, meters) in listOf("2 km" to 2_000, "15 km" to 15_000)) {
            tap(label)
            rule.onNodeWithText(label).assertIsSelected().assertHeightIsAtLeast(48.dp)
            assertEquals(meters.toDouble(), asked.last().second, 0.0)
        }
        nearby.chooseRadius(15_000)
        assertEquals("derselbe Umkreis liest nicht noch einmal", 3, asked.size)
    }

    @Test
    fun withoutPositionTheScreenSaysSoAndCanTryAgain() {
        here = null
        list(NearbyKind.FOOD, NearbyCoverage.COMPLETE, cafe)
        sees("Dein Standort ist noch nicht bekannt. Geh kurz ins Freie und versuche es dann noch einmal.")
        seesNothingLike("Standort erlauben")
        assertTrue(asked.isEmpty())
        here = GeoPoint(50.3, 6.9)
        tap("Noch einmal versuchen")
        sees("Café am Ring")
    }

    @Test
    fun withoutPermissionItCanBeGranted() {
        here = null
        showScreen(controller().apply { show(NearbyKind.FOOD) }, locationAllowed = false)
        sees("Die App darf deinen Standort noch nicht nutzen. Ohne ihn weiß sie nicht, was in der Nähe ist.")
        tap("Standort erlauben")
        assertEquals(1, allowed)
    }

    @Test
    fun withoutMapTheWayToTheSettingsIsOffered() {
        maps = emptyList()
        list(NearbyKind.FOOD, NearbyCoverage.COMPLETE, cafe)
        rule.onNodeWithText("Dafür brauchst du eine Karte von OpenAndroMaps auf dem Handy.", substring = true).assertIsDisplayed()
        tap("Einstellungen öffnen")
        assertEquals(1, settings)
        assertTrue(asked.isEmpty())
    }

    @Test
    fun backLeadsToWhereTheKindWasPicked() {
        val fromMenu = controller().apply { openTiles(); show(NearbyKind.FOOD) }
        fromMenu.back()
        assertTrue("vom Menü: zurück zu den Kacheln", fromMenu.isOpen)
        assertNull(fromMenu.kind)
        fromMenu.back()
        assertFalse(fromMenu.isOpen)
        val fromSearch = controller().apply { show(NearbyKind.FOOD) }
        fromSearch.back()
        assertFalse("von der Suche: zurück zur Suche", fromSearch.isOpen)
    }

    @Test
    fun closingStopsReading() {
        val started = CountDownLatch(1)
        val interrupted = CountDownLatch(1)
        val nearby = NearbyController(CoroutineScope(Dispatchers.Unconfined), read = { _, _, _, _ ->
            try {
                started.countDown()
                CountDownLatch(1).await()
                error("nie erreicht")
            } catch (e: InterruptedException) {
                interrupted.countDown()
                throw e
            }
        }, maps = { maps }, here = { here }, isOld = { old }, io = Dispatchers.IO)
        nearby.show(NearbyKind.FOOD)
        nearby.chooseRadius(15_000)
        assertTrue(started.await(5, TimeUnit.SECONDS))
        showScreen(nearby)
        sees("Suche auf der Karte … Bei 15 km dauert das etwas.")
        nearby.close()
        assertTrue("Lesen läuft nach dem Schließen weiter", interrupted.await(5, TimeUnit.SECONDS))
        assertFalse(nearby.isOpen)
        assertNull(nearby.result)
    }

    @Test
    fun rotationKeepsKindRadiusAndPlace() {
        val before = controller().apply { openTiles(); show(NearbyKind.WATER); chooseRadius(2_000) }
        val saved = Bundle().also(before::saveState)
        val start = here
        here = GeoPoint(51.0, 7.0) // inzwischen weitergegangen: Die Liste bleibt dieselbe
        val restored = controller().apply { restoreState(saved) }
        assertEquals(NearbyKind.WATER, restored.kind)
        assertEquals(Triple(start, 2_000.0, setOf(NearbyKind.WATER)), asked.last())
        assertEquals(NearbyStatus.DONE, restored.status)
        restored.back()
        assertTrue("Zurück führt auch danach zu den Kacheln", restored.isOpen)
    }

    @Test
    fun tilesStandBelowEachOtherAtDoubleFontSize() {
        showScreen(controller().apply { openTiles() }, fontScale = 2f)
        val left = listOf("Einkehr", "Trinkwasser").map { rule.onNode(hasText(it) and hasClickAction()).fetchSemanticsNode().boundsInRoot }
        assertEquals("gleicher linker Rand", left[0].left, left[1].left, 0.5f)
        assertTrue("darunter, nicht daneben", left[1].top >= left[0].bottom)
        rule.onNode(hasText("Arzt & Apotheke") and hasClickAction()).performScrollTo().assertIsDisplayed()
    }
}
