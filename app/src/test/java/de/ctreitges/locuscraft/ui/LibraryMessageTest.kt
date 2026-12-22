package de.ctreitges.locuscraft.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.io.PointPhotos
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.Library
import de.ctreitges.locuscraft.library.MemoryLibraryDao
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.points.PhotoRules
import de.ctreitges.locuscraft.ui.components.awaitElevation
import de.ctreitges.locuscraft.ui.library.LibraryPage
import de.ctreitges.locuscraft.ui.library.UndoDelete
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Was innerhalb der Bibliothek die Meldung verdeckt, hält die Frist für „Rückgängig“ an: Gelöschtes ist erst weg, wenn
 * der Knopf lange genug zu sehen war. Prüfung TF-LIBRARY2, Runde 1, Probe a1, und ihre Nachbarwege.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
class LibraryMessageTest {
    @get:Rule
    val rule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val lib = MemoryLibraryDao()
    private val undo = UndoDelete()
    private val messages = MapMessages(context.resources, undo)
    private val library = LibraryController(
        context, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), lib, undoDelete = undo, onUndoable = messages::say,
    ) { messages.say(it) }

    /** Robolectric nimmt dem Fenster den Fokus nicht selbst; [advance] setzt ihn nach den offenen Menüs und Dialogen. */
    private var focused by mutableStateOf(true)
    private val window = object : WindowInfo {
        override val isWindowFocused get() = focused
    }

    @Composable
    private fun Screen() = CompositionLocalProvider(LocalWindowInfo provides window) {
        val recent = messages.recent()
        val data by lib.data.collectAsState()
        val image = library.trackImage
        if (image != null) {
            TrackImageScreen(image, onShare = {}, onClose = library::closeImage)
        } else {
            val place = rememberMessagePlace()
            LibraryMessageTouch(library, messages, recent, place, covered = false)
            LibraryScreen(
                Library.groups(data.folders, data.tracks, data.points), emptyMap(), recent?.text,
                library.actions(
                    onShowTrack = {}, onImportFile = {}, onUndo = { messages.undo(recent, library::undo) },
                    onDismissStatus = { closeLibraryMessage(library, messages, recent) },
                ),
                Modifier.messagePlace(place), ui = library.ui, undo = recent?.undo,
            )
        }
    }

    private fun show() {
        val folder = runBlocking { lib.insertFolder(FolderEntity(name = "Eifel")) }
        for (name in listOf("Ahrtal", "Zollweg")) track(name, folder)
        rule.setContent { Screen() }
    }

    private fun track(name: String, folder: Long) =
        runBlocking { lib.insertTrack(TrackEntity(name = name, startedAtMillis = 1_700_000_000_000, folderId = folder)) }

    private fun advance(ms: Long) {
        rule.waitForIdle()
        focused = rule.onAllNodes(isDialog() or isPopup()).fetchSemanticsNodes().isEmpty()
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(ms)
        rule.waitForIdle()
    }

    private fun delete(name: String) {
        library.deleteTrack(runBlocking { lib.allSavedTracks() }.first { it.name == name })
        advance(1_500)
        rule.onNodeWithText(UNDO).assertIsDisplayed()
    }

    private fun tap(text: String, ms: Long = 100) {
        rule.onNodeWithText(text).performClick()
        advance(ms)
    }

    private fun openTrack() {
        tap("Zollweg", ms = 1_100)
        rule.awaitElevation()
    }

    private fun folderMenu() {
        rule.onNodeWithContentDescription("Mehr zum Ordner Eifel").performScrollTo().performClick()
        advance(100)
    }

    private fun openRename() {
        folderMenu()
        tap("Umbenennen")
        rule.onNodeWithText("Ordner umbenennen").assertIsDisplayed()
    }

    private fun waiting() = undo.waiting.map { it.name }
    private fun tracks() = lib.data.value.tracks.map { it.name }.sorted()

    /** Ohne `else`: Eine neue Seite muss hier dazu, sonst übersetzt der Test nicht. */
    private fun open(page: LibraryPage) = when (page) {
        LibraryPage.LIST -> Unit
        LibraryPage.TRACK -> openTrack()
        LibraryPage.RENAME_FOLDER -> openRename()
    }

    private fun close(page: LibraryPage) = when (page) {
        LibraryPage.LIST -> Unit
        LibraryPage.TRACK -> rule.onNodeWithContentDescription("Zurück").performClick().let { }
        LibraryPage.RENAME_FOLDER -> tap(CANCEL)
    }

    /** Auf jeder Seite gilt: Gelöschtes verfällt dann, und nur dann, wenn „Rückgängig“ dort zu sehen ist. */
    @Test
    fun everyPageEndsTheUndoOnlyWhileItIsVisible() {
        show()
        val folder = lib.data.value.folders.single().id
        for (page in LibraryPage.entries) {
            track("Weg $page", folder)
            advance(100)
            delete("Weg $page")
            open(page)
            val visible = rule.onAllNodesWithText(UNDO).fetchSemanticsNodes().isNotEmpty()
            assertEquals("$page: Angabe stimmt mit dem Bildschirm überein", visible, library.messageStands)
            advance(20_000)
            assertEquals("$page: nach 20 s", if (visible) emptyList() else listOf("Weg $page"), waiting())
            close(page)
            advance(12_000)
            assertEquals("$page: wieder in der Liste, 12 s", emptyList<String>(), waiting())
        }
    }

    @Test
    fun renamingKeepsTheDeletedTrack() {
        show()
        delete("Ahrtal")
        openRename()
        advance(20_000)
        tap(CANCEL, ms = 1_100)
        tap(UNDO)
        assertEquals(listOf("Ahrtal", "Zollweg"), tracks())
    }

    /** Umbenennen meldet sich selbst; danach steht „Rückgängig“ wieder da. */
    @Test
    fun savingTheNewNameKeepsTheDeletedTrack() {
        show()
        delete("Ahrtal")
        openRename()
        rule.onNode(hasSetTextAction() and hasText("Name des Ordners")).performTextReplacement("Rhein")
        advance(20_000)
        tap("Speichern", ms = 5_000)
        assertEquals(listOf("Ahrtal"), waiting())
        advance(6_500)
        tap(UNDO)
        assertEquals(listOf("Ahrtal", "Zollweg"), tracks())
        assertEquals("Rhein", lib.data.value.folders.single().name)
    }

    /** Der zweite Tipp auf „Abbrechen“ oder „Speichern“ trifft weder „Rückgängig“ noch „Schließen“. */
    @Test
    fun buttonsRestWhenTheFormCloses() {
        show()
        delete("Ahrtal")
        openRename()
        advance(3_000)
        tap(CANCEL, ms = 150)
        tap(UNDO)
        assertEquals("Rückgängig ruht", listOf("Zollweg"), tracks())
        tap("Schließen")
        assertEquals("Schließen ruht", listOf("Ahrtal"), waiting())
        advance(1_050)
        tap("Schließen")
        assertEquals("danach wirkt es", emptyList<String>(), waiting())
    }

    /** Wer nach „Abbrechen“ weitertippt, trifft auch nach mehr als einer Sekunde weder „Rückgängig“ noch „Schließen“. */
    @Test
    fun hammeringNeverReachesTheButtons() {
        show()
        delete("Ahrtal")
        openRename()
        tap(CANCEL, ms = 150)
        repeat(8) { tap(UNDO, ms = 300) }
        assertEquals("Rückgängig ruht", listOf("Zollweg"), tracks())
        repeat(8) { tap("Schließen", ms = 300) }
        assertEquals("Schließen ruht", listOf("Ahrtal"), waiting())
        advance(750)
        tap(UNDO)
        assertEquals("nach einer Sekunde Ruhe wirkt es", listOf("Ahrtal", "Zollweg"), tracks())
    }

    @Test
    fun rotatingInTheFormKeepsTheDeletedTrack() {
        val restoration = StateRestorationTester(rule)
        val folder = runBlocking { lib.insertFolder(FolderEntity(name = "Eifel")) }
        track("Ahrtal", folder)
        restoration.setContent { Screen() }
        delete("Ahrtal")
        openRename()
        advance(6_000)
        restoration.emulateSavedInstanceStateRestore()
        advance(20_000)
        rule.onNodeWithText("Ordner umbenennen").assertIsDisplayed()
        tap(CANCEL, ms = 1_100)
        tap(UNDO)
        assertEquals(listOf("Ahrtal"), tracks())
    }

    @Test
    fun renamingKeepsTheDeletedPointAndItsPhoto() {
        show()
        val name = PhotoRules.newName()
        val file = File(context.filesDir, "${PointPhotos.DIR}/$name").apply { parentFile!!.mkdirs(); writeText("jpeg") }
        val point = PointEntity(name = "Hütte", lat = 50.3, lon = 6.9, symbol = "VIEW", createdAtMillis = 1, photo = name)
        val id = runBlocking { lib.insertPoint(point) }
        library.deletePoint(PointEdit(point.copy(id = id), isNew = false))
        advance(1_500)
        openRename()
        advance(20_000)
        Thread.sleep(200) // Fotos löscht ein Hintergrund-Faden
        assertTrue("Foto liegt noch da", file.exists())
        tap(CANCEL, ms = 1_100)
        tap(UNDO)
        assertEquals(name, lib.data.value.points.single().photo)
        assertTrue("Foto gehört wieder zum Punkt", file.exists())
    }

    /** Die Track-Seite zeigt die Meldung: „Rückgängig“ wirkt dort, und die Frist läuft sichtbar ab. */
    @Test
    fun undoWorksOnTheTrackPage() {
        show()
        delete("Ahrtal")
        openTrack()
        rule.onNodeWithText("Vom Anfang").assertIsDisplayed()
        tap(UNDO)
        assertEquals(listOf("Ahrtal", "Zollweg"), tracks())
    }

    @Test
    fun theImagePreviewKeepsTheDeletedTrack() {
        show()
        delete("Ahrtal")
        rule.runOnUiThread { library.shareImage(lib.data.value.tracks.single().id) }
        advance(20_000)
        rule.onNodeWithText(UNDO).assertDoesNotExist()
        assertEquals(listOf("Ahrtal"), waiting())
        rule.runOnUiThread { library.closeImage() }
        advance(1_100)
        tap(UNDO)
        assertEquals(listOf("Ahrtal", "Zollweg"), tracks())
    }

    /** Menüs und Rückfragen sind eigene Fenster mit Fokus; sie halten die Frist an, auch nacheinander. */
    @Test
    fun menusAndQuestionsKeepTheDeletedTrack() {
        fun waitInWindow(what: String) {
            advance(0)
            assertTrue("$what ist ein eigenes Fenster", !focused)
            advance(20_000)
            assertEquals("$what: 20 s offen", listOf("Ahrtal"), waiting())
        }
        show()
        delete("Ahrtal")
        folderMenu()
        waitInWindow("Ordnermenü")
        tap("Ordner löschen")
        waitInWindow("Rückfrage Ordner löschen")
        tap(CANCEL)
        folderMenu()
        tap("Ordner teilen")
        waitInWindow("Teilen des Ordners")
        tap(CANCEL)
        openTrack()
        rule.onNodeWithContentDescription("Mehr").performClick()
        waitInWindow("Menü der Track-Seite")
        tap("Teilen")
        waitInWindow("Teilen des Tracks")
        tap(CANCEL, ms = 1_100)
        tap(UNDO)
        assertEquals(listOf("Ahrtal", "Zollweg"), tracks())
    }

    private companion object {
        const val UNDO = "Rückgängig"
        const val CANCEL = "Abbrechen"
    }
}
