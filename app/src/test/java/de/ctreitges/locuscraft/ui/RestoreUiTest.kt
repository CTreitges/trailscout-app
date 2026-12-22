package de.ctreitges.locuscraft.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.backup.RestorePreview
import de.ctreitges.locuscraft.backup.RestoreStep
import de.ctreitges.locuscraft.ui.settings.RestoreUiActions
import de.ctreitges.locuscraft.ui.settings.RestoreUiState
import de.ctreitges.locuscraft.ui.settings.SettingsPage
import de.ctreitges.locuscraft.ui.settings.restoreDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneId

/** Seite „Sicherung“, Einspielen: Vorschau nennt neu und schon vorhanden, geschrieben wird erst nach „Einspielen“. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RestoreUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val calls = mutableListOf<String>()
    private val content = RestorePreview(tracks = 12, points = 40, newTracks = 3, newPoints = 5, newFolders = 1, unreadable = 0)

    private fun show(restore: RestoreUiState, backup: BackupUiState = BackupUiState()) = rule.setContent {
        SettingsScreen(
            state = SettingsState(emptyList(), null, false, null, RoutingDataState(emptyList(), null, null), backup = backup, restore = restore),
            actions = SettingsActions(
                {}, {}, {}, RoutingDataActions({}, {}, {}),
                restore = RestoreUiActions({ calls += "wählen" }, { calls += "einspielen" }, { calls += "abbrechen" }),
            ),
            startPage = SettingsPage.BACKUP,
        )
    }

    private fun scrolledTo(text: String) = rule.onNode(hasScrollAction()).performScrollToNode(hasText(text)).let { rule.onNodeWithText(text) }

    @Test
    fun previewSaysWhatIsNewAndWhatIsAlreadyThere() {
        show(RestoreUiState(RestoreStep.Preview(content, "2026-12-02T06:15:12Z")))
        scrolledTo("Tracks: 3 neu, 9 schon vorhanden").assertIsDisplayed()
        scrolledTo("Punkte: 5 neu, 35 schon vorhanden").assertIsDisplayed()
        scrolledTo("Ordner: 1 neu").assertIsDisplayed()
        rule.onNodeWithText("Angelegt am ", substring = true).assertExists()
        rule.onNodeWithText("Dann kommt der alte Stand zusätzlich dazu", substring = true).assertExists()
        rule.onNodeWithText("Nicht dabei", substring = true).assertDoesNotExist()
        assertEquals("Die Vorschau allein spielt nichts ein", emptyList<String>(), calls)
        scrolledTo("Einspielen").performClick()
        assertEquals(listOf("einspielen"), calls)
    }

    @Test
    fun previewCanBeCancelled() {
        show(RestoreUiState(RestoreStep.Preview(content, null)))
        scrolledTo("Abbrechen").performClick()
        assertEquals(listOf("abbrechen"), calls)
    }

    @Test
    fun nothingNewOffersOnlyClose() {
        show(RestoreUiState(RestoreStep.Preview(content.copy(newTracks = 0, newPoints = 0, newFolders = 0, unsaved = 1, unreadable = 2), null)))
        scrolledTo("Es ist schon alles da. Es gibt nichts einzuspielen.").assertIsDisplayed()
        scrolledTo("Nicht dabei: 1 Aufzeichnung, die beim Sichern noch nicht gespeichert war.").assertIsDisplayed()
        scrolledTo("Nicht dabei: 2 Einträge mit fehlerhaften Werten.").assertIsDisplayed()
        rule.onNodeWithText("Einspielen").assertDoesNotExist()
        scrolledTo("Schließen").performClick()
        assertEquals(listOf("abbrechen"), calls)
    }

    @Test
    fun checkingCanBeCancelledButWritingCannot() {
        show(RestoreUiState(RestoreStep.Checking))
        scrolledTo("Sicherung wird geprüft …").assertIsDisplayed()
        scrolledTo("Abbrechen").performClick()
        assertEquals(listOf("abbrechen"), calls)
        rule.onNodeWithText("Sicherung anlegen").assertIsNotEnabled()
    }

    @Test
    fun whileWritingThereIsNoCancel() {
        show(RestoreUiState(RestoreStep.Restoring))
        scrolledTo("Sicherung wird eingespielt …").assertIsDisplayed()
        rule.onNodeWithText("Abbrechen").assertDoesNotExist()
        rule.onNodeWithText("Sicherung auswählen").assertDoesNotExist()
    }

    @Test
    fun choosingAFileWaitsForARunningBackup() {
        show(RestoreUiState(), BackupUiState(running = true))
        scrolledTo("Sicherung auswählen").assertIsNotEnabled()
    }

    @Test
    fun resultIsShownAndANewFileCanBeChosen() {
        val done = "Eingespielt. Neu dazu: 3 Tracks, 5 Punkte, 1 Ordner."
        show(RestoreUiState(message = done))
        scrolledTo(done).assertIsDisplayed()
        scrolledTo("Sicherung auswählen").performClick()
        assertEquals(listOf("wählen"), calls)
    }

    /** Bedrohung K6: die Zeit kommt aus einer fremden Datei. */
    @Test
    fun unreadableDateIsLeftOut() {
        assertEquals("02.12.2026, 07:15", restoreDate("2026-12-02T06:15:12Z", ZoneId.of("Europe/Berlin")))
        assertNull(restoreDate("gestern\n\u202EPreis"))
        assertNull(restoreDate(null))
        show(RestoreUiState(RestoreStep.Preview(content, "gestern")))
        rule.onNodeWithText("Angelegt am", substring = true).assertDoesNotExist()
        rule.onNodeWithText("gestern", substring = true).assertDoesNotExist()
    }
}
