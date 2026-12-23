package de.ctreitges.locuscraft.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.io.ExportTarget
import de.ctreitges.locuscraft.io.GeoFormat
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.FolderGroup
import de.ctreitges.locuscraft.library.TrackEntity
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Teilen in der Bibliothek: ein Track über „Mehr“ auf seiner Seite (Datei oder Bild), ein ganzer Ordner über das Menü an
 * seinem Kopf. Dort steht auch „Ordner löschen“, mit Rückfrage.
 */
// Context7: Compose Testing „Migrate to v2 testing APIs“ — androidx.compose.ui.test.junit4.v2.createComposeRule;
// ui-test-manifest (debug) stellt die leere ComponentActivity für createComposeRule bereit.
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
// Context7: Robolectric GraphicsMode — LEGACY misst Text als No-op-Fake; NATIVE misst echte Textbreiten (große Schrift).
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryShareTest {
    @get:Rule
    val rule = createComposeRule()

    private val shared = mutableListOf<Pair<ExportTarget, GeoFormat>>()
    private val images = mutableListOf<Long>()
    private val deleted = mutableListOf<FolderEntity>()
    private val folder = FolderEntity(id = 7, name = "Eifel")
    private val tracks = listOf(
        TrackEntity(id = 1, name = "Runde A", startedAtMillis = 0, folderId = 7),
        TrackEntity(id = 2, name = "Runde B", startedAtMillis = 0, folderId = 7),
    )

    private fun noActions() = LibraryActions(
        onBack = {},
        onFolderVisible = { _, _ -> },
        onTrackVisible = { _, _ -> },
        onPointVisible = { _, _ -> },
        onShowTrack = {},
        onEditPoint = {},
        onDeleteTrack = {},
        onDeleteFolder = { deleted += it },
        onShare = { target, format -> shared += target to format },
        onImportFile = {},
        onShareImage = { images += it },
    )

    private fun show() = rule.setContent {
        LibraryScreen(listOf(FolderGroup(folder, tracks, emptyList())), emptyMap(), null, noActions())
    }

    private fun openTrackShare(name: String) {
        rule.onNodeWithText(name).performClick()
        rule.onNodeWithContentDescription("Mehr").performClick()
        rule.onNodeWithText("Teilen").performClick()
    }

    private fun openFolderMenu() = rule.onNodeWithContentDescription("Mehr zum Ordner Eifel").performClick()

    @Test
    fun activitySymbolIsReadOut() {
        // Review PR #18: früher las der Vorleser das Emoji 🥾 mit; das Symbol nennt die Aktivität jetzt selbst.
        show()
        rule.onAllNodes(hasContentDescription("Wandern"), useUnmergedTree = true).assertCountEquals(2)
    }

    @Test
    fun trackShareAsksForTheFormatAndSharesThatTrack() {
        show()
        openTrackShare("Runde B")
        rule.onNodeWithText("Als welche Datei teilen?").assertIsDisplayed()
        rule.onNodeWithText("KML – für Google Earth").performClick()
        assertEquals(listOf(ExportTarget.Track(2) to GeoFormat.KML), shared)
    }

    @Test
    fun folderShareStaysAndSharesTheFolder() {
        show()
        openFolderMenu()
        rule.onNodeWithText("Ordner teilen").performClick()
        rule.onNodeWithText("GPX – für Locus und die meisten Apps").performClick()
        assertEquals(listOf(ExportTarget.Folder(7, "Eifel") to GeoFormat.GPX), shared)
    }

    /** F35: ein Track bietet zusätzlich „Bild“ an; GPX bleibt der erste, gefüllte Knopf. */
    @Test
    fun trackShareOffersImage() {
        show()
        openTrackShare("Runde B")
        rule.onNodeWithText("GPX – für Locus und die meisten Apps").assertIsDisplayed()
        rule.onNodeWithText("Bild – Karte, Werte und Höhenprofil").performClick()
        assertEquals(listOf(2L), images)
        assertEquals(emptyList<Pair<ExportTarget, GeoFormat>>(), shared)
        rule.onNodeWithText("Als welche Datei teilen?").assertDoesNotExist()
    }

    @Test
    fun folderShareHasNoImage() {
        show()
        openFolderMenu()
        rule.onNodeWithText("Ordner teilen").performClick()
        rule.onNodeWithText("GPX – für Locus und die meisten Apps").assertIsDisplayed()
        rule.onNodeWithText("Bild – Karte, Werte und Höhenprofil").assertDoesNotExist()
    }

    @Test
    fun folderIsOnlyDeletedAfterTheQuestion() {
        show()
        openFolderMenu()
        rule.onNodeWithText("Ordner löschen").performClick()
        rule.onNodeWithText("Ordner „Eifel“ mit allem darin löschen (Tracks: 2, Punkte: 0)?", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Abbrechen").performClick()
        assertEquals(emptyList<FolderEntity>(), deleted)

        openFolderMenu()
        rule.onNodeWithText("Ordner löschen").performClick()
        rule.onNodeWithText("Löschen").performClick()
        assertEquals(listOf(folder), deleted)
    }

    @Test
    fun emptyFolderOffersNothingToShare() {
        rule.setContent { LibraryScreen(listOf(FolderGroup(folder, emptyList(), emptyList())), emptyMap(), null, noActions()) }
        openFolderMenu()
        rule.onNodeWithText("Ordner löschen").assertIsDisplayed()
        rule.onNodeWithText("Ordner teilen").assertDoesNotExist()
    }

    @Test
    fun tracksWithoutFolderCanOnlyBeShared() {
        rule.setContent { LibraryScreen(listOf(FolderGroup(null, tracks, emptyList())), emptyMap(), null, noActions()) }
        rule.onNodeWithContentDescription("Mehr zum Ordner Ohne Ordner").performClick()
        rule.onNodeWithText("Umbenennen").assertDoesNotExist()
        rule.onNodeWithText("Ordner löschen").assertDoesNotExist()
        rule.onNodeWithText("Ordner teilen").assertIsDisplayed()
    }
}
