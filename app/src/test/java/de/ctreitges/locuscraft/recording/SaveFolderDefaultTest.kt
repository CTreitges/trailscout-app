package de.ctreitges.locuscraft.recording

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.library.AppDatabase
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.Library
import de.ctreitges.locuscraft.library.LibraryDao
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Review-Befund 1: Beim Speichern einer Aufzeichnung war der alphabetisch erste Ordner vorbelegt — auch ein
 * ausgeblendeter Import-Ordner. Der eigene Track war dann unsichtbar und ging beim Löschen des Import-Ordners mit.
 * Echte Room-Datenbank (Ordnerliste und letzte Aufzeichnung wie im Speichern-Bildschirm) plus Regel.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class SaveFolderDefaultTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "save-folder-test.db"
    private lateinit var db: AppDatabase
    private lateinit var lib: LibraryDao

    @Before
    fun open() {
        context.deleteDatabase(name)
        db = AppDatabase.build(context, name)
        lib = db.libraryDao()
    }

    @After
    fun close() {
        db.close()
        context.deleteDatabase(name)
    }

    private suspend fun folder(name: String, visible: Boolean = true): Long =
        lib.insertFolder(FolderEntity(name = name, visible = visible))

    /** Gespeicherte Aufzeichnung (hat Bewegungszeit); [activeMillis] 0 = übernommene Datei. */
    private suspend fun track(folderId: Long?, activeMillis: Long = 60_000) {
        lib.insertTrack(
            TrackEntity(name = "t", startedAtMillis = 1, state = TrackState.SAVED, folderId = folderId, activeMillis = activeMillis),
        )
    }

    private suspend fun default(): String =
        RecordingRules.defaultFolder(lib.observeFolders().first(), lib.observeLastRecordedTrack().first(), FALLBACK)

    @Test
    fun hiddenImportFolderIsNeverTheDefault() = runTest {
        val importFolder = folder("Ahrtal-Import", visible = false) // alphabetisch zuerst
        folder("Wanderungen")
        track(importFolder, activeMillis = 0) // übernommener Track darin
        assertEquals(FALLBACK, default())
    }

    @Test
    fun folderOfLastRecordingIsTheDefault() = runTest {
        val ahr = folder("Ahrtal")
        val walks = folder("Wanderungen")
        track(ahr)
        track(walks)
        assertEquals("Wanderungen", default())
    }

    @Test
    fun importedTrackAfterTheRecordingDoesNotCount() = runTest {
        val walks = folder("Wanderungen")
        val eifel = folder("Eifel-Runde")
        track(walks)
        track(eifel, activeMillis = 0) // danach übernommen
        assertEquals("Wanderungen", default())
    }

    @Test
    fun hiddenFolderOfLastRecordingFallsBack() = runTest {
        val old = folder("Alt", visible = false)
        folder("Wanderungen")
        track(old)
        assertEquals(FALLBACK, default())
    }

    @Test
    fun lastRecordingWithoutFolderKeepsNoFolder() = runTest {
        folder("Ahrtal")
        track(null)
        assertEquals("", default())
    }

    @Test
    fun hiddenFallbackFolderMeansNoFolder() = runTest {
        folder(FALLBACK, visible = false)
        assertEquals("", default())
    }

    @Test
    fun hiddenFolderIsRecognizedByName() = runTest {
        folder("Ahrtal-Import", visible = false)
        folder("Wanderungen")
        val folders = lib.observeFolders().first()
        assertTrue(Library.isHiddenFolder(" ahrtal-import ", folders))
        assertFalse(Library.isHiddenFolder("Wanderungen", folders))
        assertFalse(Library.isHiddenFolder("Neu", folders))
    }

    private companion object {
        const val FALLBACK = "Meine Tracks"
    }
}
