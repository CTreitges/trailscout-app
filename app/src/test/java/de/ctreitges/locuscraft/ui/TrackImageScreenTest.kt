package de.ctreitges.locuscraft.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.io.TrackImageFile
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Vorschau „Als Bild teilen“: Zustände, Hinweis ohne Höhen, Teilen und Schließen. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
// Context7: Robolectric GraphicsMode — NATIVE dekodiert PNG echt (fehlende Datei = null wie auf dem Gerät).
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TrackImageScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val shared = mutableListOf<TrackImageFile>()
    private var closed = 0

    /** Kleine echte PNG im Cache (die Vorschau dekodiert sie). */
    private fun png(): File {
        val file = File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "vorschau.png")
        val bitmap = Bitmap.createBitmap(20, 30, Bitmap.Config.ARGB_8888)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return file
    }

    private fun show(state: TrackImageState) = rule.setContent {
        TrackImageScreen(state, onShare = { shared += it }, onClose = { closed++ })
    }

    @Test
    fun busyShowsProgressAndClose() {
        show(TrackImageState.Busy)
        rule.onNodeWithText("Bild wird erstellt …").assertIsDisplayed()
        rule.onNodeWithText("Teilen …").assertDoesNotExist()
        rule.onNodeWithText("Schließen").performClick()
        assertEquals(1, closed)
    }

    @Test
    fun readyWithoutHeightsExplainsMissingProfileAndShares() {
        val image = TrackImageFile(png(), withProfile = false)
        show(TrackImageState.Ready(image))
        rule.waitUntil(5_000) { rule.onAllNodesWithContentDescription("Vorschau des Bildes", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Dieser Track hat keine Höhen", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Teilen …").assertIsDisplayed().performClick()
        assertEquals(listOf(image), shared)
    }

    @Test
    fun readyWithHeightsHasNoProfileHint() {
        show(TrackImageState.Ready(TrackImageFile(png(), withProfile = true)))
        rule.waitUntil(5_000) { rule.onAllNodesWithContentDescription("Vorschau des Bildes", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Dieser Track hat keine Höhen", substring = true).assertDoesNotExist()
        rule.onNodeWithText("ohne versteckte Ortsdaten", substring = true).assertIsDisplayed()
    }

    /** Review PR #32: Datei weg (Cache geleert) → Fehlertext statt leerer Fläche, kein Teilen einer fehlenden Datei. */
    @Test
    fun missingFileShowsFailureAndNoShare() {
        show(TrackImageState.Ready(TrackImageFile(File("missing.png"), withProfile = true)))
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Das Bild konnte nicht erstellt werden.").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Teilen …").assertDoesNotExist()
        rule.onNodeWithText("Schließen").assertIsDisplayed()
    }

    @Test
    fun failedSaysSo() {
        show(TrackImageState.Failed)
        rule.onNodeWithText("Das Bild konnte nicht erstellt werden.").assertIsDisplayed()
        rule.onNodeWithText("Teilen …").assertDoesNotExist()
    }
}
