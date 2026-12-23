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
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.library.MemoryLibraryDao
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.points.PointRules
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.library.UndoDelete
import de.ctreitges.locuscraft.ui.library.Undoable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** „Verschieben“ im Punkt-Formular (data-and-guides.md E.1): nur die Stelle ändert sich, „Rückgängig“ stellt sie wieder her, Getipptes bleibt. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp")
class PointMoveTest {
    @get:Rule
    val rule = createComposeRule()
    private val restoring = StateRestorationTester(rule)

    private val old = GeoPoint(50.3434, 6.9524)
    private val new = GeoPoint(50.3441, 6.9533)
    private val elsewhere = GeoPoint(50.4, 7.1)
    private val found = GeoPoint(50.36, 6.97)
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val lib = FailingDao()
    private val map = FakePlacingMap(elsewhere).apply { level = 11.0 }
    private val said = mutableListOf<String>()
    private val undoable = mutableListOf<Undoable>()
    private var stage by mutableStateOf(Stage(null))
    private lateinit var bank: PointEntity

    private class FailingDao : MemoryLibraryDao() {
        var full = false

        /** Langsamer Speicher: Lesen und Ändern eines Punkts warten, bis das hier fertig ist. */
        var slow: CompletableDeferred<Unit>? = null
        override suspend fun point(pointId: Long): PointEntity? {
            slow?.await()
            return super.point(pointId)
        }
        override suspend fun updatePoint(point: PointEntity) {
            slow?.await()
            if (full) error("Speicher voll") else super.updatePoint(point)
        }
    }

    /** Verdrahtet wie in MainActivity. */
    private inner class Stage(saved: Bundle?) {
        val library: LibraryController = LibraryController(
            context, CoroutineScope(Dispatchers.Unconfined), lib, undoDelete = UndoDelete(),
            onUndoable = { undoable += it; said += it.message },
            onMovePoint = { spot -> showMap(); cross.openAt(spot) }, onMoveEnd = { cross.close() },
        ) { said += it }
        val cross: MapPointController =
            MapPointController(map, onClosed = { library.mover.crossClosed(it) }, clock = map::now, onPlace = { library.onPlaced(it) })

        private fun showMap() = library.showMap()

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
            stage = Stage(saved)
        }
        restoring.emulateSavedInstanceStateRestore()
        rule.waitForIdle()
    }

    /** Karte mit Leiste, darüber das Formular wie in MainOverlays; geöffnet aus der Bibliothek. */
    private fun openForm() {
        runBlocking {
            val id = lib.insertPoint(PointEntity(name = "Bank", lat = old.lat, lon = old.lon, symbol = "VIEW", note = "alt", createdAtMillis = 1))
            bank = lib.point(id)!!
        }
        stage.library.screen = Screen.LIBRARY
        stage.library.openPoint(bank.id)
        restoring.setContent {
            val (library, cross) = stage.library to stage.cross
            val folders by remember(library) { lib.observeFolders() }.collectAsState(emptyList())
            val points by remember(library) { lib.observePoints() }.collectAsState(emptyList())
            MapScreen(
                mapView = remember { View(ApplicationProvider.getApplicationContext()) },
                state = MapScreenState(hasMap = true, follow = FollowState.OFF, recording = RecordingUi.Idle),
                actions = MapScreenActions({}),
                insets = PaddingValues(top = 52.dp, bottom = 20.dp),
                work = if (cross.active) mapPointWork(cross, planning = false, moving = library.mover.move != null) else null,
            )
            val drafts = rememberPointFormDrafts(library.pointEdit)
            val edit = library.pointForm
            if (edit != null) {
                drafts.SaveableStateProvider(edit.formKey) {
                    PointEditScreen(
                        PointRules.form(edit.point, library.folderNameFor(edit, folders, points)), isNew = edit.isNew,
                        coordinates = "${edit.point.lat} ${edit.point.lon}", folders = emptyList(),
                        onSave = { library.savePoint(edit, it) }, onCancel = library::cancelPointEdit, onDelete = null,
                        onMove = library.mover::start, photoChanged = edit.point.photo != edit.savedPhoto,
                    )
                }
            }
        }
    }

    private fun bar(name: String) =
        rule.onNode(hasText(name) and hasClickAction() and hasAnyAncestor(hasTestTag(MAP_BAR_TAG))).performClick().also { rule.waitForIdle() }
    private fun form(button: String) = rule.onNode(hasText(button) and hasClickAction() and !hasAnyAncestor(hasTestTag(MAP_BAR_TAG)))
    private fun tap(button: String) = form(button).performClick().also { rule.waitForIdle() }
    private fun move() = form("Verschieben").performScrollTo().performClick().also { rule.waitForIdle() }
    private fun note() = rule.onNode(hasSetTextAction() and hasText("Notiz (optional)"))
    private fun type(text: String) = note().performScrollTo().performTextReplacement(text)
    private fun points() = lib.data.value.points
    private fun stored() = points().single()
    private val PointEntity.spot get() = GeoPoint(lat, lon)

    /** „Punkt speichern“ an einem gefundenen Ort: Suche, „In der Nähe“ und das markierte Ziel rufen alle genau das. */
    private fun saveFound() = rule.runOnIdle { stage.library.startNewPoint(found.lat, found.lon, "Hütte") }.also { rule.waitForIdle() }
    private fun assertFoundPlaceCanBeSaved() {
        rule.onNodeWithText("Neuer Punkt").assertIsDisplayed()
        rule.onNodeWithTag(CROSSHAIR_TAG).assertDoesNotExist()
        tap("Speichern")
        assertEquals("Hütte", points().last().name)
        assertEquals(found, points().last().spot)
        assertMapOnly()
    }
    private fun slowDown() = CompletableDeferred<Unit>().also { lib.slow = it }
    private fun CompletableDeferred<Unit>.finish() = rule.runOnIdle { complete(Unit) }.also { rule.waitForIdle() }
    private fun text(id: Int, vararg values: Any) = context.getString(id, *values)
    private fun assertMapOnly() {
        rule.onNodeWithText("Punkt bearbeiten").assertDoesNotExist()
        rule.onNodeWithTag(CROSSHAIR_TAG).assertDoesNotExist()
        assertNull(stage.library.pointEdit)
    }

    @Test
    fun movingChangesOnlyThePlaceAndUndoRestoresIt() {
        openForm()
        move()
        rule.onNodeWithText("Punkt bearbeiten").assertDoesNotExist()
        rule.onNodeWithTag(CROSSHAIR_TAG).assertIsDisplayed()
        map.arrive()
        assertEquals("die Karte steht an der alten Stelle", old, map.at)
        assertEquals("nah genug zum Treffen", 16.0, map.level, 0.0)
        assertEquals("noch nichts geändert", bank, stored())
        map.drag(new)
        bar("Liegt richtig")
        assertEquals("nur die Stelle", bank.copy(lat = new.lat, lon = new.lon), stored())
        assertEquals(listOf(text(R.string.pointplace_moved, "Bank")), said)
        assertMapOnly()

        rule.runOnIdle { stage.library.undo(undoable.single()) }
        assertEquals("wieder ganz wie vorher", bank, stored())
        assertEquals(text(R.string.pointplace_moved_back, "Bank"), said.last())
    }

    @Test
    fun unsavedTextSurvivesMovingAndIsSavedWithTheNewPlace() {
        openForm()
        type("neu geschrieben")
        move()
        map.arrive()
        map.drag(new)
        bar("Liegt richtig")
        rule.onNodeWithText("Punkt bearbeiten").assertIsDisplayed()
        assertEquals("die Bibliothek liegt wieder darunter", Screen.LIBRARY, stage.library.screen)
        note().assertTextContains("neu geschrieben")
        assertEquals("gespeichert ist bisher nur die Stelle", bank.copy(lat = new.lat, lon = new.lon), stored())
        tap("Speichern")
        assertEquals(new, GeoPoint(stored().lat, stored().lon))
        assertEquals("neu geschrieben", stored().note)
        assertEquals(text(R.string.pointplace_saved_moved, "Bank"), said.last())
        rule.runOnIdle { stage.library.undo(undoable.last()) }
        assertEquals("zurück geht nur die Stelle", old, GeoPoint(stored().lat, stored().lon))
        assertEquals("neu geschrieben", stored().note)
    }

    @Test
    fun cancellingTheMoveReturnsToTheFormWithEverythingTyped() {
        openForm()
        type("neu geschrieben")
        move()
        map.arrive()
        map.drag(new)
        bar("Abbrechen")
        note().assertTextContains("neu geschrieben")
        rule.onNodeWithText("${old.lat} ${old.lon}").assertExists()
        assertEquals(bank, stored())
        assertEquals("nichts gemeldet", emptyList<String>(), said)
        assertEquals(Screen.LIBRARY, stage.library.screen)
    }

    /** Zurück-Taste wie in MainScreen: vom Kreuz ins Formular, nicht gleich in die Bibliothek darunter. */
    @Test
    fun backGoesFromTheCrossToTheForm() {
        openForm()
        type("neu geschrieben")
        move()
        val state = { with(stage) { BackState(mapPoint = cross.active, pointForm = library.pointForm != null, screen = library.screen != Screen.MAP) } }
        assertEquals(BackTarget.MAP_POINT, backTarget(state()))
        rule.runOnIdle { stage.cross.cancel() }
        note().assertTextContains("neu geschrieben")
        assertNull("das Formular fragt selbst nach", backTarget(state()))
        tap("Abbrechen")
        tap("Verwerfen")
        assertEquals("danach die Bibliothek", BackTarget.SCREEN, backTarget(state()))
        assertEquals(bank, stored())
    }

    /** Getipptes gehört zu diesem einen Öffnen: Verworfenes darf später nicht wieder auftauchen. */
    @Test
    fun discardedTextDoesNotComeBack() {
        openForm()
        type("neu geschrieben")
        move()
        bar("Abbrechen")
        tap("Abbrechen")
        tap("Verwerfen")
        rule.runOnIdle { stage.library.openPoint(bank.id) }
        note().assertTextContains("alt")
    }

    @Test
    fun rotatingWhileMovingKeepsPlaceStepAndText() {
        openForm()
        type("neu geschrieben")
        move()
        map.halfWay()
        rotate()
        rule.onNodeWithTag(CROSSHAIR_TAG).assertIsDisplayed()
        rule.onNodeWithText("Punkt bearbeiten").assertDoesNotExist()
        map.at = null
        assertEquals("beim Gleiten gedreht", old, stage.cross.spotNow())
        map.drag(new)
        bar("Liegt richtig")
        note().assertTextContains("neu geschrieben")
        assertEquals(new, GeoPoint(stored().lat, stored().lon))
        rotate()
        tap("Speichern")
        assertEquals("auch nach dem Drehen noch rückgängig zu machen", text(R.string.pointplace_saved_moved, "Bank"), said.last())
    }

    @Test
    fun anUnmovedPointIsNotReportedAsMoved() {
        openForm()
        move()
        map.arrive(offLat = 0.000004)
        bar("Liegt richtig")
        assertEquals(bank, stored())
        assertEquals(emptyList<String>(), said)
        assertMapOnly()
    }

    @Test
    fun fullStorageKeepsTheCrossAndSaysSo() {
        openForm()
        move()
        map.arrive()
        map.drag(new)
        lib.full = true
        bar("Liegt richtig")
        assertEquals(listOf(text(R.string.lib_change_failed)), said)
        assertEquals(bank, stored())
        rule.onNodeWithTag(CROSSHAIR_TAG).assertIsDisplayed()
        lib.full = false
        bar("Liegt richtig")
        assertEquals(new, GeoPoint(stored().lat, stored().lon))
        // „Rückgängig“ scheitert: Die Fehlermeldung bietet es noch einmal an.
        lib.full = true
        rule.runOnIdle { stage.library.undo(undoable.last()) }
        assertEquals(text(R.string.lib_change_failed), said.last())
        lib.full = false
        rule.runOnIdle { stage.library.undo(undoable.last()) }
        assertEquals(bank, stored())
    }

    /** Eine andere Arbeit übernimmt die Karte: Ungespeichertes kommt zurück, sonst ist der Punkt zu. */
    @Test
    fun anotherWorkEndsTheMoveWithoutLosingText() {
        openForm()
        move()
        rule.runOnIdle { stage.cross.close() }
        assertMapOnly()
        rule.runOnIdle { stage.library.openPoint(bank.id) }
        type("neu geschrieben")
        move()
        val other = bank.copy(id = 99, name = "Hütte")
        rule.runOnIdle { stage.library.actions({}, {}).onEditPoint(other) }
        assertFalse(stage.cross.active)
        note().assertTextContains("neu geschrieben")
        assertEquals("Bank", stage.library.pointForm!!.point.name)
    }

    @Test
    fun aFoundPlaceCanBeSavedDuringAMove() {
        openForm()
        move()
        map.drag(new)
        saveFound()
        rotate()
        assertFoundPlaceCanBeSaved()
        assertEquals("der andere Punkt bleibt, wo er war", bank, points().first())
        assertEquals(listOf(text(R.string.point_saved, "Hütte")), said)
    }

    /** Das Formular mit dem Getippten geht vor; danach liegt die Trefferliste noch da, und der Ort lässt sich speichern. */
    @Test
    fun savingAFoundPlaceDuringAMoveKeepsEverythingTyped() {
        openForm()
        type("neu geschrieben")
        move()
        map.drag(new)
        saveFound()
        rule.onNodeWithTag(CROSSHAIR_TAG).assertDoesNotExist()
        note().assertTextContains("neu geschrieben")
        rotate()
        note().assertTextContains("neu geschrieben")
        tap("Speichern")
        assertEquals("neu geschrieben", stored().note)
        assertEquals("nicht bestätigt, also nicht verschoben", old, stored().spot)
        saveFound()
        assertFoundPlaceCanBeSaved()
    }

    @Test
    fun savingAFoundPlaceDuringAMoveKeepsANewPhoto() {
        openForm()
        rule.runOnIdle { stage.library.run { pointEdit = pointEdit!!.let { it.copy(point = it.point.copy(photo = "neu.jpg")) } } }
        move()
        saveFound()
        assertEquals("Bank", stage.library.pointForm?.point?.name)
        assertEquals("neu.jpg", stage.library.pointForm?.point?.photo)
        tap("Abbrechen")
        tap("Verwerfen")
        assertEquals(bank, stored())
        saveFound()
        assertFoundPlaceCanBeSaved()
    }

    /** „Liegt richtig“ schreibt noch, da kommt schon das nächste Formular: Beides gilt. */
    @Test
    fun aFoundPlaceCanBeSavedWhileTheMoveIsStillBeingWritten() {
        openForm()
        move()
        map.drag(new)
        val writing = slowDown()
        bar("Liegt richtig")
        saveFound()
        writing.finish()
        assertEquals(new, points().first().spot)
        assertEquals(listOf(text(R.string.pointplace_moved, "Bank")), said)
        assertFoundPlaceCanBeSaved()
    }

    /** Der zweite Tipp kommt an, bevor die Leiste neu gezeichnet ist: Er legt keinen neuen Punkt an derselben Stelle an. */
    @Test
    fun aSecondTapOnPlaceDoesNothing() {
        openForm()
        move()
        map.drag(new)
        val secondTap = stage.cross::place
        bar("Liegt richtig")
        rule.runOnIdle(secondTap)
        assertMapOnly()
        assertEquals(bank.copy(lat = new.lat, lon = new.lon), stored())
        assertEquals(listOf(text(R.string.pointplace_moved, "Bank")), said)
    }

    /** Formular verworfen, während „Liegt richtig“ noch schreibt: Die alte Stelle der Bank gehört nicht an den nächsten Punkt. */
    @Test
    fun aDiscardedFormLeavesNoMoveForTheNextPoint() {
        openForm()
        type("neu geschrieben")
        move()
        map.drag(new)
        val writing = slowDown()
        bar("Liegt richtig")
        rule.runOnIdle { stage.cross.cancel() }
        tap("Abbrechen")
        tap("Verwerfen")
        writing.finish()
        assertEquals("die Bank steht an der neuen Stelle", new, stored().spot)
        saveFound()
        assertFoundPlaceCanBeSaved()
        assertEquals(listOf(text(R.string.pointplace_moved, "Bank"), text(R.string.point_saved, "Hütte")), said)
        assertEquals("„Rückgängig“ nur für die Bank", listOf(bank.id), undoable.map { (it as MovedPoint).pointId })
    }

    /** Sonst bliebe ein Kreuz ohne Punkt zurück, an dem „Liegt richtig“ nichts tut. */
    @Test
    fun noMoveBeginsWhileTheFormIsBeingSaved() {
        openForm()
        type("neu geschrieben")
        val writing = slowDown()
        tap("Speichern")
        move()
        writing.finish()
        assertEquals("neu geschrieben", stored().note)
        assertMapOnly()
    }

    @Test
    fun showingThePointOnTheMapEndsAMove() {
        openForm()
        val reading = slowDown()
        rule.runOnIdle { stage.library.showOnMap.goToPoint(bank.id) }
        move()
        reading.finish()
        assertMapOnly()
    }

    /** „Punkt hier“ legt nur einen Punkt an; das Verschieben geht danach weiter. */
    @Test
    fun aQuickPointLeavesTheMoveAlone() {
        openForm()
        type("neu geschrieben")
        move()
        rule.runOnIdle { stage.library.quickPoints.add(elsewhere.lat, elsewhere.lon) }
        rule.onNodeWithTag(CROSSHAIR_TAG).assertIsDisplayed()
        map.drag(new)
        bar("Liegt richtig")
        note().assertTextContains("neu geschrieben")
        assertEquals(listOf(new, elsewhere), points().map { it.spot })
    }

    @Test
    fun undoLeavesAPointAloneThatMovedAgain() {
        openForm()
        move()
        map.drag(new)
        bar("Liegt richtig")
        assertTrue(stage.library.canUndo(undoable.single()))
        val third = bank.copy(lat = 50.5, lon = 7.2)
        runBlocking { lib.updatePoint(third) }
        rule.runOnIdle { stage.library.undo(undoable.single()) }
        assertEquals(third, stored())
        assertEquals(text(R.string.undo_point_changed, "Bank"), said.last())
    }
}
