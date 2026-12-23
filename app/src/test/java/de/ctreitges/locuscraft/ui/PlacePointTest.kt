package de.ctreitges.locuscraft.ui

import android.content.Context
import android.os.Bundle
import android.view.View
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.library.MemoryLibraryDao
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.points.PointRules
import de.ctreitges.locuscraft.recording.LiveValues
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.TrackStats
import de.ctreitges.locuscraft.ui.components.TsMessage
import de.ctreitges.locuscraft.ui.components.TsMessageKind
import de.ctreitges.locuscraft.ui.components.show
import de.ctreitges.locuscraft.ui.library.UndoDelete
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

/**
 * Punkt erst setzen, dann bestätigen, dann benennen (data-and-guides.md E.1): vom langen Tippen bis zum gespeicherten
 * Punkt, mit nachgestellter Karte ([FakePlacingMap]) und dem echten Formular.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h923dp")
class PlacePointTest {
    @get:Rule
    val rule = createComposeRule()

    private val home = GeoPoint(50.3434, 6.9524)
    private val bench = GeoPoint(50.352, 6.97)
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val full = FullDao()
    private val map = FakePlacingMap(home)
    private var stage by mutableStateOf(Stage(null))
    private var recording by mutableStateOf<RecordingUi>(RecordingUi.Idle)
    private var message by mutableStateOf<TsMessage?>(null)
    private val sentence = "Schieb die Karte, bis das Kreuz richtig steht."
    private val closer = "Geh mit Plus näher heran, dann triffst du genauer."

    private class FullDao : MemoryLibraryDao() {
        var full = false
        override suspend fun insertPoint(point: PointEntity): Long = if (full) error("Speicher voll") else super.insertPoint(point)
    }

    /** Was die Activity hält; [rotate] baut es aus dem Bundle neu. */
    private inner class Stage(saved: Bundle?) {
        val library = LibraryController(context, CoroutineScope(Dispatchers.Unconfined), full, undoDelete = UndoDelete()) {}
        val cross = MapPointController(map, clock = map::now, onPlace = { library.startNewPoint(it.lat, it.lon) })

        init {
            library.restoreState(saved)
            cross.restoreState(saved)
        }
    }

    private fun rotate() {
        val saved = Bundle()
        rule.runOnIdle {
            stage.library.saveState(saved)
            stage.cross.saveState(saved)
        }
        stage = Stage(saved)
        rule.waitForIdle()
    }

    /** Verdrahtet wie in MainScreen und MainOverlays. */
    private fun show() = rule.show(1f) {
        val (library, cross) = stage.library to stage.cross
        val folders by remember(library) { full.observeFolders() }.collectAsState(emptyList())
        val points by remember(library) { full.observePoints() }.collectAsState(emptyList())
        MapScreen(
            mapView = remember { View(ApplicationProvider.getApplicationContext()) },
            state = MapScreenState(hasMap = true, follow = FollowState.OFF, recording = recording, message = message),
            actions = MapScreenActions({}),
            insets = PaddingValues(top = 52.dp, bottom = 20.dp),
            work = if (cross.active) mapPointWork(cross, planning = false) else null,
        )
        val edit = library.pointEdit
        if (edit != null) {
            PointEditScreen(
                PointRules.form(edit.point, library.folderNameFor(edit, folders, points)), isNew = edit.isNew, coordinates = "",
                folders = folders.map { it.name },
                onSave = { form -> library.savePoint(edit, form) { cross.close() } },
                onCancel = library::cancelPointEdit, onDelete = null,
            )
        }
    }

    private fun bar(name: String) = rule.onNode(hasText(name) and hasClickAction() and hasAnyAncestor(hasTestTag(MAP_BAR_TAG)))
    private fun confirm() = bar("Liegt richtig").performClick().also { rule.waitForIdle() }
    private fun form(button: String) =
        rule.onNode(hasText(button) and hasClickAction() and !hasAnyAncestor(hasTestTag(MAP_BAR_TAG))).performClick().also { rule.waitForIdle() }
    private fun saved() = full.data.value.points.map { GeoPoint(it.lat, it.lon) }
    private fun longPress(at: GeoPoint) = rule.runOnIdle { stage.cross.longPress(at, planning = false) }

    // --- Ziel 1: ein Zustand für beide Wege ---

    @Test
    fun longPressBringsThePlaceUnderTheCrossAndSavesNothing() {
        map.following = true
        show()
        longPress(bench)
        rule.onNodeWithTag(CROSSHAIR_TAG).assertIsDisplayed()
        rule.onNodeWithText(sentence).assertIsDisplayed()
        assertNull("noch kein Formular", stage.library.pointEdit)
        assertEquals("ein kurzes Vibrieren", 1, map.buzzed)
        assertFalse("Folgen ist aus", map.following)
        map.arrive()
        assertEquals("die Stelle liegt in der Mitte", bench, map.at)
        assertEquals("noch nichts gespeichert", emptyList<GeoPoint>(), saved())
    }

    @Test
    fun menuLeadsToTheSameStateWithoutMovingTheMap() {
        map.following = true
        show()
        rule.runOnIdle { stage.cross.open() }
        rule.onNodeWithText(sentence).assertIsDisplayed()
        map.walkTo(bench)
        assertEquals("der Standort zieht die Karte nicht mehr weg", home, map.at)
        confirm()
        assertEquals(home, stage.library.pointEdit!!.point.let { GeoPoint(it.lat, it.lon) })
    }

    // --- Ziel 2: erst bestätigen, dann benennen ---

    @Test
    fun onlyConfirmingAndSavingCreatesExactlyOnePointAtTheMapCentre() {
        show()
        longPress(bench)
        map.arrive()
        val moved = GeoPoint(50.3531, 6.9712)
        map.drag(moved)
        confirm()
        rule.onNodeWithText("Neuer Punkt").assertIsDisplayed()
        assertEquals("Formular offen, nichts gespeichert", emptyList<GeoPoint>(), saved())
        val edit = stage.library.pointEdit!!
        form("Speichern")
        assertEquals(listOf(moved), saved())
        // Zweiter Tipp, bevor das Formular vom Bildschirm ist.
        rule.runOnIdle { stage.library.savePoint(edit, PointRules.form(edit.point, "")) }
        assertEquals("genau einer", listOf(moved), saved())
        rule.onNodeWithTag(CROSSHAIR_TAG).assertDoesNotExist()
    }

    @Test
    fun cancellingTheFormReturnsToTheSamePlace() {
        show()
        longPress(bench)
        map.arrive()
        confirm()
        rule.runOnIdle { map.following = false; map.walkTo(home) }
        form("Abbrechen")
        rule.onNodeWithText(sentence).assertIsDisplayed()
        assertEquals(bench, stage.cross.spotNow())
        bar("Abbrechen").performClick()
        rule.onNodeWithTag(CROSSHAIR_TAG).assertDoesNotExist()
        assertEquals(emptyList<GeoPoint>(), saved())
    }

    /** Wer sofort bestätigt, meint die Stelle unter dem Finger, nicht die Karte auf halbem Weg. */
    @Test
    fun confirmingWhileTheMapStillGlidesTakesTheTouchedPlace() {
        show()
        longPress(bench)
        map.halfWay()
        confirm()
        assertEquals(bench, stage.library.pointEdit!!.point.let { GeoPoint(it.lat, it.lon) })
    }

    @Test
    fun aMapThatStopsAFewPixelsBesideStillMeansTheTouchedPlace() {
        longPress(bench)
        map.arrive(offLat = 0.00005) // 5,6 m bei 2 m je Bildpunkt
        assertEquals(bench, stage.cross.spotNow())
        val aside = GeoPoint(bench.lat + 0.0005, bench.lon)
        map.drag(aside)
        assertEquals("wirklich geschoben", aside, stage.cross.spotNow())
    }

    /** Eingeschaltetes Folgen zöge die Karte weg, während das Formular offen ist. */
    @Test
    fun followingSwitchedOnMeanwhileEndsWithTheConfirmation() {
        show()
        longPress(bench)
        map.arrive()
        map.following = true
        map.walkTo(home)
        confirm()
        map.walkTo(bench)
        form("Abbrechen")
        assertEquals(home, stage.cross.spotNow())
    }

    @Test
    fun adviceToZoomInAppearsBelowLevelFourteenAndBlocksNothing() {
        map.level = 13.0
        show()
        rule.runOnIdle { stage.cross.open() }
        rule.onNodeWithText(closer).assertIsDisplayed()
        rule.runOnIdle { map.level = 14.0; map.scale = 1.0 }
        rule.onNodeWithText(closer).assertDoesNotExist()
        rule.runOnIdle { map.level = 11.0; map.scale = 9.0 }
        rule.onNodeWithText(closer).assertIsDisplayed()
        confirm()
        form("Speichern")
        assertEquals("gesperrt wird nichts", listOf(home), saved())
    }

    /** Das Kreuz war beim Tippen auf „Speichern“ schon weg, auch wenn das Speichern scheiterte. */
    @Test
    fun fullStorageKeepsFormAndCross() {
        full.full = true
        show()
        longPress(bench)
        map.arrive()
        confirm()
        form("Speichern")
        assertTrue(stage.library.saveFailed)
        assertTrue("das Kreuz wartet unter dem Formular", stage.cross.active)
        full.full = false
        rule.runOnIdle { stage.library.dismissSaveFailed() }
        form("Speichern")
        assertEquals(listOf(bench), saved())
        assertFalse(stage.cross.active)
    }

    // --- Ziel 4: Drehen, Aufzeichnung, Meldung ---

    @Test
    fun rotatingKeepsPlaceAndStep() {
        show()
        longPress(bench)
        map.halfWay()
        rotate()
        rule.onNodeWithText(sentence).assertIsDisplayed()
        map.at = null // die neue Karte lädt noch
        assertEquals("mitten im Gleiten gedreht", bench, stage.cross.spotNow())
        map.at = bench
        val moved = GeoPoint(50.3531, 6.9712)
        map.drag(moved)
        confirm()
        rule.onNodeWithText("Name").performTextReplacement("Bank am Bach")
        rotate()
        rule.onNodeWithText("Neuer Punkt").assertIsDisplayed()
        form("Abbrechen")
        discardIfAsked()
        rule.onNodeWithText(sentence).assertIsDisplayed()
        assertEquals("Formular abgebrochen: dieselbe Stelle", moved, stage.cross.spotNow())
    }

    private fun discardIfAsked() {
        val discard = rule.onAllNodes(hasText("Verwerfen") and hasClickAction()).fetchSemanticsNodes()
        if (discard.isNotEmpty()) rule.onNode(hasText("Verwerfen") and hasClickAction()).performClick()
        rule.waitForIdle()
    }

    /** Eine Aufzeichnung schaltet beim Start Folgen ein und zog die Karte vom Kreuz weg. */
    @Test
    fun startingARecordingLeavesTheCrossWhereItIs() {
        val follow = { map.following = true; map.walkTo(home) }
        show()
        longPress(bench)
        map.arrive()
        rule.runOnIdle {
            stage.cross.holdStill(follow)
            recording = RecordingUi.Active(LiveValues(durationMillis = 1_000, distanceM = 0.0), paused = false, waitingForGps = false)
        }
        rule.onNodeWithText(sentence).assertIsDisplayed()
        map.arrive()
        map.walkTo(home)
        assertEquals(bench, stage.cross.spotNow())
        rule.runOnIdle { stage.cross.cancel(); stage.cross.holdStill(follow) }
        assertTrue("ohne Kreuz folgt die Karte wie bisher", map.following)
    }

    @Test
    fun aMessageInBetweenEndsNothing() {
        show()
        longPress(bench)
        map.arrive()
        message = TsMessage(TsMessageKind.ERROR, "Aufzeichnung ließ sich nicht starten.", "Einstellungen öffnen")
        rule.onNodeWithText("Aufzeichnung ließ sich nicht starten.").assertIsDisplayed()
        rule.onNodeWithText(sentence).assertIsDisplayed()
        rule.onNodeWithTag(CROSSHAIR_TAG).assertIsDisplayed()
        confirm()
        assertEquals(bench, stage.library.pointEdit!!.point.let { GeoPoint(it.lat, it.lon) })
    }

    // --- Ziel 5: Vorleser ---

    @Test
    fun theSentenceIsAnnouncedAndTheCrossCanBeNudged() {
        show()
        longPress(bench)
        map.arrive()
        val cross = rule.onNodeWithTag(CROSSHAIR_TAG).fetchSemanticsNode()
        assertEquals("beim Erscheinen angesagt", sentence, cross.config.getOrNull(SemanticsProperties.PaneTitle))
        fun nudge(name: String) {
            // Das zusammengefasste Element, auf dem der Vorleser steht.
            val actions = rule.onNode(hasText(sentence) and hasClickAction()).fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty()
            assertEquals(listOf("Nach Norden rücken", "Nach Süden rücken", "Nach Osten rücken", "Nach Westen rücken"), actions.map { it.label })
            rule.runOnIdle { assertTrue(actions.single { it.label == name }.action()) }
        }
        // 1000 Bildpunkte breit, 2 m je Bildpunkt: ein Zehntel sind 200 m.
        nudge("Nach Norden rücken")
        nudge("Nach Norden rücken") // sofort danach, die Karte gleitet noch
        map.arrive()
        assertTrue(map.at!!.lat > bench.lat)
        assertEquals("zweimal 200 m", 400.0, TrackStats.distanceMeters(bench, map.at!!), 1.0)
        assertEquals("nur nach Norden", bench.lon, map.at!!.lon, 1e-9)
        nudge("Nach Süden rücken")
        nudge("Nach Süden rücken")
        nudge("Nach Osten rücken")
        map.arrive()
        assertTrue(map.at!!.lon > bench.lon)
        assertEquals(200.0, TrackStats.distanceMeters(bench, map.at!!), 1.0)
        nudge("Nach Westen rücken")
        map.arrive()
        assertEquals("wieder am Anfang", 0.0, TrackStats.distanceMeters(bench, map.at!!), 1.0)
        confirm()
        assertEquals(0.0, stage.library.pointEdit!!.point.let { TrackStats.distanceMeters(bench, GeoPoint(it.lat, it.lon)) }, 1.0)
    }
}
