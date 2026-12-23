package de.ctreitges.locuscraft.ui

import android.content.Context
import android.os.Bundle
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.Library
import de.ctreitges.locuscraft.library.MemoryLibraryDao
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.points.PointRules
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.components.assertFullyReadable
import de.ctreitges.locuscraft.ui.components.show
import de.ctreitges.locuscraft.ui.library.LibraryDialogs
import de.ctreitges.locuscraft.ui.library.UndoDelete
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Ausgeblendetes ist im Formular und in der Liste zu erkennen, und vom Punkt geht es zur Karte. Nichts blendet sich still ein. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
class PointVisibilityTest {
    @get:Rule
    val rule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val lib = MemoryLibraryDao()
    private val said = mutableListOf<String>()

    /** Stellen, die die Karte gezeigt hätte. */
    private val went = mutableListOf<GeoPoint>()
    private var library by mutableStateOf(newLibrary())

    private fun newLibrary() = LibraryController(
        context, CoroutineScope(Dispatchers.Unconfined), lib,
        undoDelete = UndoDelete(), onUndoable = { said += it.message }, onShowPoint = { went += it }, onMessage = { said += it },
    )

    private fun folder(name: String, visible: Boolean) = runBlocking { lib.insertFolder(FolderEntity(name = name, visible = visible)) }
    private fun point(name: String, folder: Long?, visible: Boolean = true, lat: Double = 50.3): PointEntity = runBlocking {
        lib.point(lib.insertPoint(PointEntity(name = name, lat = lat, lon = 6.9, symbol = "VIEW", folderId = folder, visible = visible, createdAtMillis = 1)))!!
    }
    private fun track(name: String, folder: Long?, visible: Boolean = true) =
        runBlocking { lib.insertTrack(TrackEntity(name = name, startedAtMillis = 0, folderId = folder, visible = visible)) }

    private fun onMap() = runBlocking { lib.observeMapPoints().first() }.map { it.name }.sorted()
    private fun tap(text: String) = rule.onNodeWithText(text).performClick().also { rule.waitForIdle() }
    /** „Abbrechen“ an der Rückfrage; das Formular darunter hat auch eins. */
    private fun no() = rule.onNode(hasText("Abbrechen") and hasAnyAncestor(isDialog())).performClick().also { rule.waitForIdle() }
    private fun text(id: Int, vararg values: Any) = context.getString(id, *values)
    private fun eye(name: String) = rule.onNodeWithContentDescription("Auf der Karte: $name")

    /** Punkt-Bildschirm über der Bibliothek, verdrahtet wie in MainOverlays. */
    private fun showScreen(fontScale: Float = 1f) = rule.show(fontScale) {
        val folders by remember { lib.observeFolders() }.collectAsState(emptyList())
        val points by remember { lib.observePoints() }.collectAsState(emptyList())
        val tracks by remember { lib.observeSavedTracks() }.collectAsState(emptyList())
        val edit = library.pointEdit
        if (edit != null) {
            PointEditScreen(
                PointRules.form(edit.point, library.folderNameFor(edit, folders, points)), isNew = edit.isNew, coordinates = "50,3 6,9",
                folders = folders.map { it.name },
                onSave = { library.savePoint(edit, it) }, onCancel = library::cancelPointEdit, onDelete = null,
                isHiddenFolder = { Library.isHiddenFolder(it, folders) },
                onShowOnMap = if (edit.isNew) null
                else ({ form -> if (form == null) library.showOnMap.goToPoint(edit.point.id) else library.savePoint(edit, form, show = true) }),
            )
        } else {
            LibraryScreen(Library.groups(folders, tracks, points), emptyMap(), null, library.actions({}, {}), ui = library.ui)
        }
        LibraryDialogs(library, onStorage = {})
    }

    private fun open(point: PointEntity) {
        library.openPoint(point.id)
        showScreen()
    }

    private fun showOnMap() {
        rule.onNodeWithText("Auf der Karte zeigen").performScrollTo().performClick()
        rule.waitForIdle()
    }

    // --- Ziel 2: Das Formular sagt es vor dem Speichern ---

    @Test
    fun theFormWarnsBeforeSavingIntoAHiddenFolder() {
        folder("Mosel", visible = false)
        folder("Ahr", visible = true)
        library.startNewPoint(50.3, 6.9, "Bank")
        showScreen()
        val warning = text(R.string.vis_point_folder_hidden)
        fun choose(name: String) = rule.onNodeWithText("Ordner").performScrollTo().performTextReplacement(name)
        rule.onNodeWithText(warning).assertDoesNotExist()
        choose(" mOSEL ")
        rule.onNodeWithText(warning).performScrollTo().assertIsDisplayed()
        choose("Ahr")
        rule.onNodeWithText(warning).assertDoesNotExist()
        choose("Mosel")
        rule.onNodeWithText(warning).assertExists()

        tap("Speichern")
        assertEquals("gespeichert", listOf("Bank"), lib.data.value.points.map { it.name })
        assertEquals("nichts blendet sich von selbst ein", emptyList<String>(), onMap())
        assertEquals(listOf(text(R.string.point_saved_hidden, "Bank", "Mosel")), said)
    }

    // --- Ziel 3: Die Liste zeigt es mit Worten ---

    @Test
    @Config(qualifiers = "w411dp-h1600dp") // alle Zeilen auf einmal gezeichnet
    fun theListNamesWhatIsMissingOnTheMap() {
        val hidden = folder("Mosel", visible = false)
        point("Im Ordner", hidden)
        track("Runde", hidden)
        point("Selbst", null, visible = false)
        point("Offen", null)
        showScreen()
        val saysHidden = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Ausgeblendet")
        for (name in listOf("Im Ordner", "Runde", "Selbst")) eye(name).assertIsOff().assert(saysHidden)
        eye("Offen").assertIsOn()
        rule.onAllNodesWithText("Ausgeblendet", substring = false).assertCountEquals(3)
    }

    /** Das Auge in einem ausgeblendeten Ordner: weder still den Ordner einblenden noch still den Punkt auf „aus“ stellen. */
    @Test
    fun theEyeInAHiddenFolderAsksFirst() {
        val mosel = folder("Mosel", visible = false)
        point("Bank", mosel, visible = false)
        point("Hütte", mosel)
        point("Versteckt", mosel, visible = false)
        track("Runde", mosel)
        showScreen()
        val before = lib.data.value

        eye("Bank").performClick()
        rule.onNodeWithText(text(R.string.vis_ask_folder, "Mosel", "Bank", text(R.string.library_counts, 1, 1))).assertIsDisplayed()
        no()
        assertEquals(before, lib.data.value)

        eye("Bank").performClick()
        tap("Einblenden")
        assertEquals(listOf("Bank", "Hütte"), onMap())
        assertEquals("bleibt in der Liste", emptyList<GeoPoint>(), went)
    }

    @Test
    fun theEyeOfATrackInAHiddenFolderAsksToo() {
        val mosel = folder("Mosel", visible = false)
        val id = track("Runde", mosel, visible = false)
        showScreen()
        eye("Runde").performClick()
        rule.onNodeWithText(text(R.string.vis_ask_folder_alone, "Mosel", "Runde")).assertIsDisplayed()
        tap("Einblenden")
        assertEquals(listOf(id), runBlocking { lib.observeMapTrackIds().first() })
    }

    /** Abnahme F7: „Tracks: 0 · Punkte: 1“ nannte, was es nicht gibt. */
    @Test
    fun theQuestionNamesNoEmptyCounts() {
        val mosel = folder("Mosel", visible = false)
        point("Bank", mosel)
        track("Runde", mosel, visible = false)
        track("Rückweg", mosel)
        library.showOnMap.showTrack(runBlocking { lib.observeSavedTracks().first() }.single { it.name == "Runde" }.id)
        showScreen()
        rule.onNodeWithText("Tracks: 1 · Punkte: 1", substring = true).assertIsDisplayed()
        no()
        eye("Bank").performClick()
        rule.onNodeWithText("außerdem: Tracks: 1", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Punkte: 0", substring = true).assertDoesNotExist()
    }

    /** Im sichtbaren Ordner meint das Auge nur den Eintrag: sofort, ohne Frage. */
    @Test
    fun theEyeInAVisibleFolderWorksAtOnce() {
        point("Bank", folder("Ahr", visible = true))
        showScreen()
        eye("Bank").performClick()
        rule.waitForIdle()
        assertEquals(emptyList<String>(), onMap())
        eye("Bank").performClick()
        rule.waitForIdle()
        assertEquals(listOf("Bank"), onMap())
        assertNull(library.showOnMap.question)
    }

    // --- Ziel 4: „Auf der Karte zeigen“ ---

    @Test
    fun aVisiblePointIsShownAtOnce() {
        open(point("Bank", null, lat = 50.7))
        rule.onNodeWithText("Auf der Karte zeigen").performScrollTo().assertHeightIsAtLeast(48.dp)
        showOnMap()
        assertEquals(listOf(GeoPoint(50.7, 6.9)), went)
        assertNull("Formular zu", library.pointEdit)
    }

    @Test
    fun aNewPointHasNoWayToTheMap() {
        library.startNewPoint(50.3, 6.9, "Bank")
        showScreen()
        rule.onNodeWithText("Auf der Karte zeigen").assertDoesNotExist()
    }

    @Test
    fun aHiddenPointAsksAndOnlyItAppears() {
        val ahr = folder("Ahr", visible = true)
        val bank = point("Bank", ahr, visible = false)
        point("Hütte", ahr, visible = false)
        open(bank)
        val before = lib.data.value
        showOnMap()
        rule.onNodeWithText(text(R.string.vis_ask_item, "Bank")).assertIsDisplayed()
        no()
        assertEquals("Nein ändert nichts", before, lib.data.value)
        assertEquals(emptyList<GeoPoint>(), went)
        assertNotNull("Formular bleibt", library.pointEdit)

        showOnMap()
        tap("Einblenden")
        assertEquals(listOf("Bank"), onMap())
        assertEquals(1, went.size)
    }

    @Test
    fun aHiddenFolderAsksAndNamesTheOthers() {
        val mosel = folder("Mosel", visible = false)
        val ahr = folder("Ahr", visible = false)
        point("Woanders", ahr)
        point("Hütte", mosel)
        open(point("Bank", mosel))
        val before = lib.data.value
        showOnMap()
        val question = text(R.string.vis_ask_folder, "Mosel", "Bank", "Punkte: 1")
        rule.onNodeWithText(question).assertIsDisplayed()
        no()
        assertEquals("Nein ändert nichts", before, lib.data.value)

        showOnMap()
        tap("Einblenden")
        assertEquals("der andere Ordner bleibt aus", listOf("Bank", "Hütte"), onMap())
        assertEquals(1, went.size)
    }

    private fun changeName() = rule.onNodeWithText("Name").performTextReplacement("Alte Bank")

    @Test
    fun unsavedChangesAreSavedFirstIfWanted() {
        open(point("Bank", null))
        changeName()
        showOnMap()
        assertEquals("erst fragen", emptyList<GeoPoint>(), went)
        rule.onAllNodesWithText("Speichern")[1].performClick()
        rule.waitForIdle()
        assertEquals(listOf("Alte Bank"), onMap())
        assertEquals(1, went.size)
    }

    /** „Verwerfen“, dann „Abbrechen“ beim Einblenden: Das Getippte steht noch da. */
    @Test
    fun theTypedTextSurvivesANoToShowing() {
        open(point("Bank", folder("Mosel", visible = false)))
        changeName()
        showOnMap()
        tap(text(R.string.form_discard))
        no()
        rule.onNodeWithText("Alte Bank").assertExists()
        showOnMap()
        tap(text(R.string.form_discard))
        tap("Einblenden")
        assertEquals("nicht gespeichert, wie gewählt", listOf("Bank"), onMap())
        assertEquals(1, went.size)
        assertNull(library.pointEdit)
    }

    @Test
    fun aFullStorageIsSaidInTheQuestion() {
        open(point("Bank", null, visible = false))
        showOnMap()
        lib.writeError = java.io.IOException("voll")
        tap("Einblenden")
        rule.onNodeWithText(text(R.string.lib_change_failed), substring = true).assertIsDisplayed()
        assertEquals(emptyList<GeoPoint>(), went)
        lib.writeError = null
        tap("Einblenden")
        assertEquals(listOf("Bank"), onMap())
        assertEquals(1, went.size)
    }

    /** Drehen, während gefragt wird: Die Frage steht wieder da und wirkt. */
    @Test
    fun theQuestionSurvivesRotation() {
        open(point("Bank", folder("Mosel", visible = false)))
        showOnMap()
        rule.runOnUiThread {
            val kept = Bundle().also(library::saveState)
            library = newLibrary().apply { restoreState(kept) }
        }
        rule.waitForIdle()
        assertEquals("nichts blendet sich von selbst ein", emptyList<String>(), onMap())
        tap("Einblenden")
        assertEquals(listOf("Bank"), onMap())
        assertEquals(1, went.size)
    }

    // --- 200 % Schrift ---

    @Test
    fun theNewTextsAreReadableInLargeType() {
        val mosel = folder("Mosel", visible = false)
        val bank = point("Bank", mosel)
        point("Hütte", mosel)
        showScreen(fontScale = 2f)
        rule.onAllNodesWithText("Ausgeblendet")[0].performScrollTo().assertFullyReadable()
        library.openPoint(bank.id)
        rule.waitForIdle()
        rule.onNodeWithText(text(R.string.vis_point_folder_hidden)).performScrollTo().assertFullyReadable()
        rule.onNodeWithText("Auf der Karte zeigen", useUnmergedTree = true).performScrollTo().assertFullyReadable()
        showOnMap()
        rule.onNodeWithText(text(R.string.vis_ask_folder, "Mosel", "Bank", "Punkte: 1")).assertFullyReadable()
        rule.onNodeWithText("Einblenden", useUnmergedTree = true).assertFullyReadable()
    }
}
