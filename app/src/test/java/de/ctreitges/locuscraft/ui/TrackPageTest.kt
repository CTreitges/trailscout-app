package de.ctreitges.locuscraft.ui

import android.content.Context
import android.os.Bundle
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.Library
import de.ctreitges.locuscraft.library.MemoryLibraryDao
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.ui.components.assertFullyReadable
import de.ctreitges.locuscraft.ui.components.awaitElevation
import de.ctreitges.locuscraft.ui.components.show
import de.ctreitges.locuscraft.ui.library.LibraryUiState
import de.ctreitges.locuscraft.ui.library.UndoDelete
import de.ctreitges.locuscraft.ui.library.Undoable
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Liste und Track-Seite der Bibliothek mit echtem Controller: was der Nutzer liest, erreicht und wiederfindet. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TrackPageTest {
    @get:Rule
    val rule = createComposeRule()

    private val lib = MemoryLibraryDao()
    private val calls = mutableListOf<String>()
    private var message by mutableStateOf<String?>(null)
    private var button by mutableStateOf<Undoable?>(null)
    private lateinit var back: OnBackPressedDispatcher
    private var ui by mutableStateOf<LibraryUiState?>(null)
    private val library = LibraryController(
        ApplicationProvider.getApplicationContext<Context>(), CoroutineScope(Dispatchers.Unconfined), lib, undoDelete = UndoDelete(),
        onUndoable = {
            button = it
            message = it.message
        },
    ) {
        button = null
        message = it
    }

    private fun folder(name: String) = runBlocking { lib.insertFolder(FolderEntity(name = name)) }

    private fun track(name: String, folder: Long? = null, points: Int = 0) = runBlocking {
        val id = lib.insertTrack(TrackEntity(name = name, startedAtMillis = 1_000, folderId = folder, description = "Mit Einkehr"))
        lib.insertTrackPoints(List(points) { TrackPointEntity(trackId = id, segment = 0, lat = 50.0 + it * 1e-5, lon = 7.0, altitudeM = 300.0, timeMillis = it * 1_000L) })
        lib.track(id)!!
    }

    @Composable
    private fun Screen() {
        back = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
        val data by lib.data.collectAsState()
        val actions = library.actions(
            onShowTrack = { calls += "Karte ${it.name}" },
            onImportFile = {},
            onFollowTrack = { track, reversed -> calls += "Folgen ${track.name} ${if (reversed) "vom Ende" else "vom Anfang"}" },
            onOpenInPlanner = { calls += "Planer ${it.name}" },
            onDismissStatus = { message = null },
        ).copy(
            onShare = { target, format -> calls += "Teilen $target $format" },
            onShareImage = { calls += "Bild $it" },
        )
        LibraryScreen(Library.groups(data.folders, data.tracks, data.points), emptyMap(), message, actions, ui = ui ?: library.ui, undo = button)
    }

    private fun show(fontScale: Float = 1f) = rule.show(fontScale) { Screen() }

    private fun openTrack(name: String) {
        rule.onNodeWithText(name).performClick()
        rule.awaitElevation()
    }

    private fun menu(entry: String) {
        rule.onNodeWithContentDescription("Mehr").performClick()
        rule.onNodeWithText(entry).performClick()
    }

    private fun openRename(folder: String) {
        rule.onNodeWithContentDescription("Mehr zum Ordner $folder").performScrollTo().performClick()
        rule.onNodeWithText("Umbenennen").performClick()
    }

    private val renameField get() = rule.onNode(hasSetTextAction() and hasText("Name des Ordners"))

    @Test
    fun namesAreFullyReadableAtDoubleFont() {
        val folder = folder("Wanderungen in der Eifel und an der Ahr")
        track(LONG_NAME, folder)
        show(fontScale = 2f)

        val list = rule.onNode(hasScrollToNodeAction())
        list.performScrollToNode(hasText("Wanderungen in der Eifel und an der Ahr"))
        rule.onNodeWithText("Wanderungen in der Eifel und an der Ahr", useUnmergedTree = true).assertFullyReadable()
        list.performScrollToNode(hasText(LONG_NAME))
        rule.onNodeWithText(LONG_NAME, useUnmergedTree = true).assertFullyReadable()

        openTrack(LONG_NAME)
        rule.onNodeWithText(LONG_NAME).assertFullyReadable()
    }

    @Test
    fun pageButtonsAreFullyReadableAtDoubleFont() {
        track("Ahrtal")
        show(fontScale = 2f)
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Ahrtal"))
        openTrack("Ahrtal")
        listOf("Auf der Karte zeigen", "Vom Anfang", "Vom Ende", "Im Planer öffnen").forEach {
            rule.onNodeWithText(it).performScrollTo().assertIsDisplayed()
            rule.onNodeWithText(it, useUnmergedTree = true).assertFullyReadable()
        }
    }

    /** Vorher nahmen Teilen-Knopf und Schalter dem Namen über die Hälfte der Zeile. */
    @Test
    fun nameHasTheWholeRow() {
        track(LONG_NAME, folder("Eifel"))
        show()
        val name = rule.onNodeWithText(LONG_NAME, useUnmergedTree = true).getBoundsInRoot()
        val eye = rule.onNodeWithContentDescription("Auf der Karte: $LONG_NAME").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).getBoundsInRoot()
        assertTrue("Name nur ${name.width} breit", name.width >= 290.dp)
        assertTrue("Auge neben statt unter dem Namen", eye.top >= name.bottom)
    }

    @Test
    fun eyeHidesOnlyThisTrack() {
        val folder = folder("Eifel")
        val first = track("Ahrtal", folder)
        val second = track("Zollweg", folder)
        show()
        rule.onNodeWithContentDescription("Auf der Karte: Ahrtal").assertIsOn().performClick()
        rule.onNodeWithContentDescription("Auf der Karte: Ahrtal").assertIsOff()
        assertEquals(listOf(first.copy(visible = false), second), lib.data.value.tracks)
        assertNull("Das Auge öffnet die Seite nicht", library.ui.openTrack)
    }

    @Test
    fun everyFunctionOfTheOldDialogIsOnThePage() {
        val track = track("Ahrtal", folder("Eifel"))
        show()
        val open = { openTrack("Ahrtal") }
        open()
        rule.onNodeWithText("Mit Einkehr").assertIsDisplayed()
        rule.onNodeWithText("Keine Höhenwerte in diesem Track – darum kein Höhenprofil.").performScrollTo().assertIsDisplayed()

        // Führt zur Karte; die Bibliothek zeigt danach wieder die Liste.
        listOf("Auf der Karte zeigen", "Vom Anfang", "Vom Ende").forEach {
            rule.onNodeWithText(it).performScrollTo().performClick()
            open()
        }
        rule.onNodeWithText("Im Planer öffnen").performScrollTo().performClick()
        assertEquals(listOf("Karte Ahrtal", "Folgen Ahrtal vom Anfang", "Folgen Ahrtal vom Ende", "Planer Ahrtal"), calls)

        calls.clear()
        menu("Teilen")
        rule.onNodeWithText("GPX – für Locus und die meisten Apps").performClick()
        menu("Teilen")
        rule.onNodeWithText("Bild – Karte, Werte und Höhenprofil").performClick()
        assertEquals("Bild ${track.id}", calls.last())
        assertEquals(2, calls.size)

        menu("Bearbeiten")
        assertEquals(track, library.trackEdit)
        menu("Kopieren")
        rule.onNodeWithText("Kopie angelegt: Ahrtal (Kopie)").assertIsDisplayed()
        rule.onNodeWithText("Ahrtal (Kopie)").assertIsDisplayed()
        open()
        menu("Löschen")
        assertEquals(listOf("Ahrtal (Kopie)"), lib.data.value.tracks.map { it.name })
    }

    /** Bestand wie auf dem Handy: 11 Tracks mit 100 000 Punkten, 4 000 Punkte. */
    @Test
    fun undoFromTheListKeepsTheWholeStock() {
        val folder = folder("Eifel")
        repeat(11) { track("Tour $it", folder, points = 9_100) }
        runBlocking { lib.insertPoints(List(4_000) { PointEntity(name = "Punkt $it", lat = 50.0, lon = 7.0, symbol = "flag", folderId = folder, createdAtMillis = 0) }) }
        val before = lib.data.value
        show()
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Tour 4"))
        openTrack("Tour 4")
        menu("Löschen")
        rule.onNodeWithText("Track gelöscht: Tour 4").assertIsDisplayed()
        assertEquals(before.tracks.filter { it.name != "Tour 4" }, lib.data.value.tracks)

        rule.onNodeWithText("Rückgängig").assertHeightIsAtLeast(48.dp).performClick()

        rule.onNodeWithText("Der Track ist wieder da.").assertIsDisplayed()
        rule.onNodeWithText("Rückgängig").assertDoesNotExist()
        assertEquals(before.tracks.toSet(), lib.data.value.tracks.toSet())
        assertEquals(before.trackPoints.toSet(), lib.data.value.trackPoints.toSet())
        assertEquals(before.points, lib.data.value.points)
        rule.onNodeWithText("Schließen").performClick()
        rule.onNodeWithText("Der Track ist wieder da.").assertDoesNotExist()
    }

    /** „Zur Karte“ nach einem Import schließt die Bibliothek; Getipptes geht dabei nicht verloren, auch nicht beim Drehen. */
    @Test
    fun typedFolderNameSurvivesShowMapAndRotation() {
        folder("Ahr")
        library.screen = de.ctreitges.locuscraft.ui.Screen.LIBRARY
        rule.show(1f) { if (library.screen == de.ctreitges.locuscraft.ui.Screen.LIBRARY) Screen() }
        openRename("Ahr")
        renameField.performTextReplacement("Ahr und Rhein")
        rule.runOnIdle { library.showMap() }
        rule.onNodeWithText("Ordner umbenennen").assertDoesNotExist()
        rule.runOnIdle { library.screen = de.ctreitges.locuscraft.ui.Screen.LIBRARY }
        rule.onNode(hasSetTextAction() and hasText("Ahr und Rhein")).assertIsDisplayed()

        val saved = android.os.Bundle().also(library.ui::save)
        ui = LibraryUiState().apply { restore(saved) }
        rule.onNode(hasSetTextAction() and hasText("Ahr und Rhein")).assertIsDisplayed()
        rule.runOnIdle { back.onBackPressed() }
        rule.onNodeWithText("Ordner umbenennen").assertDoesNotExist()
    }

    @Test
    fun renamingToAnExistingNameIsRefusedAndKeepsTheInput() {
        folder("Eifel")
        folder("Ahr")
        val before = lib.data.value
        show()
        openRename("Ahr")
        renameField.performTextReplacement("eifel")
        rule.onNodeWithText("Speichern").performClick()
        rule.onNodeWithText("Diesen Ordner gibt es schon. Wähle einen anderen Namen.", useUnmergedTree = true).assertExists()
        rule.onNode(hasSetTextAction() and hasText("eifel")).assertExists()
        assertEquals(before, lib.data.value)

        renameField.performTextReplacement("Ahr und Rhein")
        rule.onNodeWithText("Speichern").performClick()
        rule.onNodeWithText("Ordner umbenennen").assertDoesNotExist()
        rule.onNodeWithText("Der Ordner heißt jetzt „Ahr und Rhein“.").assertIsDisplayed()
        rule.onNodeWithText("Ahr und Rhein").assertIsDisplayed()
        assertEquals(before.folders.map { if (it.name == "Ahr") it.copy(name = "Ahr und Rhein") else it }, lib.data.value.folders)
    }

    @Test
    fun renamingSaysWhyItDidNotWork() {
        folder("Ahr")
        show()
        openRename("Ahr")
        renameField.performTextReplacement("  ")
        rule.onNodeWithText("Speichern").performClick()
        rule.onNodeWithText("Gib einen Namen ein.", useUnmergedTree = true).assertExists()
        renameField.performTextReplacement("Rhein")
        lib.writeError = IOException("database or disk is full")
        rule.onNodeWithText("Speichern").performClick()
        rule.onNodeWithText("Das hat nicht geklappt.", substring = true, useUnmergedTree = true).assertExists()
        rule.onNode(hasSetTextAction() and hasText("Rhein")).assertExists()
        assertEquals(listOf("Ahr"), lib.data.value.folders.map { it.name })
    }

    @Test
    fun backFromThePageLandsAtTheSamePlaceInTheList() {
        val folder = folder("Eifel")
        repeat(40) { track("Tour $it", folder) }
        show()
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Tour 30"))
        val place = library.ui.list.firstVisibleItemIndex
        assertTrue("Liste ist gescrollt", place > 5)
        openTrack("Tour 30")
        rule.onNodeWithText("Auf der Karte zeigen").assertIsDisplayed()

        rule.runOnIdle { back.onBackPressed() }

        rule.onNodeWithText("Auf der Karte zeigen").assertDoesNotExist()
        rule.onNodeWithText("Tour 30").assertIsDisplayed()
        assertEquals(place, library.ui.list.firstVisibleItemIndex)
    }

    @Test
    fun rotationKeepsPageAndCollapsedFolders() {
        val track = track("Ahrtal", folder("Eifel"))
        track("Zollweg", folder("Rhein"))
        show()
        rule.onNodeWithText("Rhein").performClick()
        openTrack("Ahrtal")

        val saved = Bundle().also(library.ui::save)
        ui = LibraryUiState().apply { restore(saved) }

        assertEquals(track.id, ui!!.openTrack)
        rule.onNodeWithText("Vom Ende").performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription("Zurück").performClick()
        rule.onNodeWithText("Ahrtal").assertIsDisplayed()
        rule.onNodeWithText("Zollweg").assertDoesNotExist()
    }

    @Test
    fun rotationKeepsTheNewFolderNameAndBackDropsIt() {
        folder("Ahr")
        val tester = StateRestorationTester(rule)
        tester.setContent { Screen() }
        openRename("Ahr")
        renameField.performTextReplacement("Ahr und Rhein")
        tester.emulateSavedInstanceStateRestore()
        rule.onNode(hasSetTextAction() and hasText("Ahr und Rhein")).assertExists()
        rule.runOnIdle { back.onBackPressed() }
        rule.onNodeWithText("Ordner umbenennen").assertDoesNotExist()
        rule.onNodeWithText("Ahr").assertIsDisplayed()
        assertEquals(listOf("Ahr"), lib.data.value.folders.map { it.name })
    }

    /** Eine Absage („Erst die Navigation beenden.“) kommt, während die Seite offen ist. */
    @Test
    fun messageIsVisibleOnThePage() {
        track("Ahrtal")
        show()
        openTrack("Ahrtal")
        message = "Erst die Navigation beenden."
        rule.onNodeWithText("Erst die Navigation beenden.").assertIsDisplayed()
        rule.onNodeWithText("Auf der Karte zeigen").assertIsDisplayed()
    }

    /** Ist der Track weg, zeigt die Bibliothek die Liste und springt nach „Rückgängig“ nicht zurück auf die Seite. */
    @Test
    fun vanishedTrackClosesThePageForGood() {
        val track = track("Ahrtal")
        show()
        openTrack("Ahrtal")
        runBlocking { lib.deleteSavedTrack(track.id) }
        rule.waitForIdle()
        assertNull(library.ui.openTrack)
        runBlocking { lib.insertTrack(track) }
        rule.onNodeWithText("Ahrtal").assertIsDisplayed()
        rule.onNodeWithText("Auf der Karte zeigen").assertDoesNotExist()
    }

    private companion object {
        const val LONG_NAME = "Rundweg von Altenahr über die Teufelsley und zurück am Fluss entlang"
    }
}
