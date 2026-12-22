package de.ctreitges.locuscraft.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.backup.BackupProgress
import de.ctreitges.locuscraft.ui.settings.SettingsPage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Einstellungen, Abschnitt „Sicherung“: Knopf öffnet die Ordnerwahl, während der Sicherung Fortschritt, dann Meldung. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BackupSectionTest {
    @get:Rule
    val rule = createComposeRule()

    private fun show(backup: BackupUiState, onBackup: () -> Unit = {}) {
        rule.setContent {
            SettingsScreen(
                state = SettingsState(emptyList(), null, false, null, RoutingDataState(emptyList(), null, null), backup = backup),
                actions = SettingsActions(onBack = {}, onSelectMap = {}, onAddMap = {}, routing = RoutingDataActions({}, {}, {}), onBackup = onBackup),
                startPage = SettingsPage.BACKUP,
            )
        }
    }

    /** Die Liste ist seit M3b Teil 3 länger: erst hinrollen (LazyColumn baut nur Sichtbares). */
    private fun scrolledTo(text: String) = rule.onNode(hasScrollAction()).performScrollToNode(hasText(text)).let { rule.onNodeWithText(text) }

    @Test
    fun buttonOpensTheFolderChoice() {
        var opened = 0
        show(BackupUiState()) { opened++ }
        scrolledTo("Sicherung anlegen").assertIsDisplayed().performClick()
        assertEquals(1, opened)
    }

    @Test
    fun runningShowsProgressInsteadOfTheButton() {
        show(BackupUiState(running = true, progress = BackupProgress(5, 17)))
        scrolledTo("Sicherung läuft … 5 von 17 Dateien").assertIsDisplayed()
        rule.onNodeWithText("Sicherung anlegen").assertDoesNotExist()
    }

    @Test
    fun resultMessageIsShown() {
        val text = "Sicherung gespeichert: TrailScout-Sicherung-2026-12-02_071512.zip · Tracks: 11 · Punkte: 4012"
        show(BackupUiState(message = text))
        scrolledTo(text).assertIsDisplayed()
        rule.onNodeWithText("Sicherung anlegen").assertExists()
    }
}
