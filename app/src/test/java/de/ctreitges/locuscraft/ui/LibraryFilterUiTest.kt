package de.ctreitges.locuscraft.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.Library
import de.ctreitges.locuscraft.library.LibraryQuery
import de.ctreitges.locuscraft.library.LibraryView
import de.ctreitges.locuscraft.library.TrackActivity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackSort
import de.ctreitges.locuscraft.recording.SaveForm
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Bedienung der Bibliothek (M3a Teil 2): Sortieren und Filtern über je einen Dialog, Suche mit klarer Meldung ohne
 * Treffer und „Alle zeigen“, auf der Track-Seite „Bearbeiten“ und „Kopieren“, Bearbeiten-Formular vorbelegt.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryFilterUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val eifel = FolderEntity(id = 7, name = "Eifel")
    private val tracks = listOf(
        TrackEntity(id = 1, name = "Zollweg", startedAtMillis = 2, folderId = 7),
        TrackEntity(id = 2, name = "Ahrsteig", startedAtMillis = 1, folderId = 7, activity = TrackActivity.BIKE),
    )
    private val edited = mutableListOf<TrackEntity>()
    private val copied = mutableListOf<TrackEntity>()
    private var query by mutableStateOf(LibraryQuery())

    private fun show() {
        val actions = LibraryActions(
            onBack = {}, onFolderVisible = { _, _ -> }, onTrackVisible = { _, _ -> }, onPointVisible = { _, _ -> },
            onShowTrack = {}, onEditPoint = {}, onDeleteTrack = {}, onDeleteFolder = {}, onShare = { _, _ -> }, onImportFile = {},
            onQuery = { query = it }, onEditTrack = { edited += it }, onCopyTrack = { copied += it },
        )
        rule.setContent {
            val groups = LibraryView.apply(Library.groups(listOf(eifel), tracks, emptyList()), emptyMap(), query)
            LibraryScreen(groups, emptyMap(), null, actions, query = query)
        }
    }

    private fun top(a: String, b: String) =
        rule.onNodeWithText(a).fetchSemanticsNode().boundsInRoot.top < rule.onNodeWithText(b).fetchSemanticsNode().boundsInRoot.top

    @Test
    fun sortDialogChangesOrderAndButtonNamesChoice() {
        show()
        assertEquals(true, top("Zollweg", "Ahrsteig")) // neueste zuerst
        rule.onNodeWithText("Sortieren: Datum").performClick()
        rule.onNodeWithText("Name (A bis Z)").performClick()
        assertEquals(TrackSort.NAME, query.sort)
        rule.onNodeWithText("Sortieren: Name").assertIsDisplayed()
        assertEquals(true, top("Ahrsteig", "Zollweg"))
    }

    @Test
    fun filterDialogFiltersByActivityAndShowsNote() {
        show()
        rule.onNodeWithText("Filter: alle").performClick()
        rule.onNodeWithText("Rad").performClick()
        rule.onNodeWithText("Fertig").performClick()
        assertEquals(TrackActivity.BIKE, query.activity)
        rule.onNodeWithText("Filter: Rad").assertIsDisplayed()
        rule.onNodeWithText("Zollweg").assertDoesNotExist()
        rule.onNodeWithText("Es wird nicht alles gezeigt (Suche oder Filter).").assertIsDisplayed()
        rule.onNodeWithText("Alle zeigen").performClick()
        rule.onNodeWithText("Zollweg").assertIsDisplayed()
    }

    @Test
    fun searchWithoutHitsSaysSoAndShowAllBringsEverythingBack() {
        show()
        rule.onNode(hasSetTextAction()).performTextInput("gibtsnicht")
        rule.onNodeWithText("Keine Treffer. Suche oder Filter ändern oder „Alle zeigen“ tippen.").assertIsDisplayed()
        rule.onNodeWithText("Alle zeigen").performClick()
        assertEquals(LibraryQuery(), query)
        rule.onNodeWithText("Ahrsteig").assertIsDisplayed()
    }

    @Test
    fun trackPageOffersEditAndCopy() {
        show()
        rule.onNodeWithText("Ahrsteig").performClick()
        rule.onNodeWithContentDescription("Mehr").performClick()
        rule.onNodeWithText("Bearbeiten").performClick()
        rule.onNodeWithContentDescription("Zurück").performClick()
        rule.onNodeWithText("Zollweg").performClick()
        rule.onNodeWithContentDescription("Mehr").performClick()
        rule.onNodeWithText("Kopieren").performClick()
        assertEquals(listOf(2L), edited.map { it.id })
        assertEquals(listOf(1L), copied.map { it.id })
    }

    @Test
    fun editScreenIsPrefilledAndSavesForm() {
        val saved = mutableListOf<SaveForm>()
        var cancelled = false
        val track = TrackEntity(id = 3, name = "Runde", startedAtMillis = 0, description = "alt", activity = TrackActivity.BIKE, folderId = 7)
        rule.setContent { TrackEditScreen(track, listOf(eifel), onSave = { saved += it }, onCancel = { cancelled = true }) }
        rule.onNodeWithText("Track bearbeiten").assertIsDisplayed()
        rule.onNodeWithText("Verwerfen").assertDoesNotExist()
        rule.onNodeWithText("Speichern").performClick()
        assertEquals(listOf(SaveForm("Runde", "alt", TrackActivity.BIKE, "Eifel")), saved)
        rule.onNodeWithText("Abbrechen").performClick()
        assertEquals(true, cancelled)
    }

    @Test
    fun editFormWithoutFolderIsEmpty() {
        assertEquals("", editForm(TrackEntity(id = 1, name = "x", startedAtMillis = 0, folderId = null), listOf(eifel)).folder)
        assertEquals("", editForm(TrackEntity(id = 1, name = "x", startedAtMillis = 0, folderId = 99), listOf(eifel)).folder)
    }
}
