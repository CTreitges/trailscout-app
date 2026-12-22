package de.ctreitges.locuscraft.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.library.FolderGroup
import de.ctreitges.locuscraft.library.MemoryLibraryDao
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.ui.components.awaitElevation
import de.ctreitges.locuscraft.ui.components.show
import de.ctreitges.locuscraft.ui.library.LibraryDialogs
import de.ctreitges.locuscraft.ui.library.UndoDelete
import de.ctreitges.locuscraft.ui.library.Undoable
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
import java.io.IOException

/** Löschen, „Rückgängig“ und die Hinweise bei vollem Speicher, so wie sie auf dem Bildschirm stehen. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
class LibraryUndoUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val lib = MemoryLibraryDao()
    private var message by mutableStateOf<String?>(null)
    private var button by mutableStateOf<Undoable?>(null)
    private var groups by mutableStateOf<List<FolderGroup>?>(null)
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

    private fun readTracks() = runBlocking {
        groups = lib.allSavedTracks().takeIf { it.isNotEmpty() }?.let { listOf(FolderGroup(null, it, emptyList())) }.orEmpty()
    }

    @Test
    fun deletedTrackComesBackWithOneTap() {
        val track = TrackEntity(name = "Ahrtal", startedAtMillis = 1_000)
        runBlocking { lib.insertTrack(track) }
        rule.show(1f) {
            LibraryScreen(groups, emptyMap(), message, library.actions({}, {}), ui = library.ui, undo = button)
        }
        // Lädt noch: weder „leer“ noch eine Liste.
        rule.onNodeWithText("Ahrtal").assertDoesNotExist()
        readTracks()

        rule.onNodeWithText("Ahrtal").performClick()
        rule.awaitElevation()
        rule.onNodeWithContentDescription("Mehr").performClick()
        rule.onNodeWithText("Löschen").performClick()
        readTracks()
        rule.onNodeWithText("Track gelöscht: Ahrtal").assertIsDisplayed()
        rule.onNodeWithText("Ahrtal").assertDoesNotExist()

        rule.onNodeWithText("Rückgängig").assertHeightIsAtLeast(48.dp).performClick()
        readTracks()
        rule.onNodeWithText("Ahrtal").assertIsDisplayed()
        rule.onNodeWithText("Der Track ist wieder da.").assertIsDisplayed()
        rule.onNodeWithText("Rückgängig").assertDoesNotExist()
    }

    @Test
    fun fullStorageNoticeOffersToTryTheQuickPointAgain() {
        lib.writeError = IOException("database or disk is full")
        var storage = 0
        rule.show(1f) { LibraryDialogs(library, onStorage = { storage++ }) }
        library.quickPoints.add(50.3, 6.9)

        rule.onNodeWithText("Nicht gespeichert").assertIsDisplayed()
        rule.onNodeWithText("Speicher ansehen").performClick()
        assertEquals(1, storage)
        rule.onNodeWithText("Noch einmal versuchen").performClick()
        rule.onNodeWithText("Nicht gespeichert").assertIsDisplayed()

        lib.writeError = null
        rule.onNodeWithText("Noch einmal versuchen").performClick()
        rule.onNodeWithText("Nicht gespeichert").assertDoesNotExist()
        assertEquals(1, runBlocking { lib.allPoints() }.size)
        assertTrue(message!!.startsWith("Schnellpunkt gespeichert"))
    }

    @Test
    fun failedUndoOffersToTryAgainUntilTheTrackIsBack() {
        val track = TrackEntity(name = "Ahrtal", startedAtMillis = 1_000)
        val saved = runBlocking { lib.track(lib.insertTrack(track))!! }
        var storage = 0
        rule.show(1f) { LibraryDialogs(library, onStorage = { storage++ }) }
        library.deleteTrack(saved)
        lib.writeError = IOException("database or disk is full")
        library.undo(button!!)

        rule.onNodeWithText("Noch nicht wieder da").assertIsDisplayed()
        rule.onNodeWithText("„Ahrtal“ ließ sich nicht zurückholen.", substring = true).assertIsDisplayed()
        rule.onNodeWithText("nur, solange sie offen bleibt", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Speicher ansehen").performClick()
        assertEquals(1, storage)
        rule.onNodeWithText("Noch einmal versuchen").assertHeightIsAtLeast(48.dp).performClick()
        rule.onNodeWithText("Noch nicht wieder da").assertIsDisplayed()

        lib.writeError = null
        rule.onNodeWithText("Noch einmal versuchen").performClick()
        rule.onNodeWithText("Noch nicht wieder da").assertDoesNotExist()
        assertEquals(saved, runBlocking { lib.track(saved.id) })
        assertEquals("Der Track ist wieder da.", message)
    }

    @Test
    fun failedUndoCanBeGivenUp() {
        val saved = runBlocking { lib.track(lib.insertTrack(TrackEntity(name = "Ahrtal", startedAtMillis = 1_000)))!! }
        rule.show(1f) { LibraryDialogs(library, onStorage = {}) }
        library.deleteTrack(saved)
        lib.writeError = IOException("database or disk is full")
        library.undo(button!!)

        rule.onNodeWithText("Endgültig löschen").performClick()

        rule.onNodeWithText("Noch nicht wieder da").assertDoesNotExist()
        assertNull(library.undoFailed)
        assertNull(runBlocking { lib.track(saved.id) })
    }

    @Test
    fun discardingTheQuickPointClosesTheNotice() {
        lib.writeError = IOException("database or disk is full")
        rule.show(1f) { LibraryDialogs(library, onStorage = {}) }
        library.quickPoints.add(50.3, 6.9)
        rule.onNodeWithText("Verwerfen").performClick()
        rule.onNodeWithText("Nicht gespeichert").assertDoesNotExist()
        assertNull(library.quickPoints.failed)
    }
}
