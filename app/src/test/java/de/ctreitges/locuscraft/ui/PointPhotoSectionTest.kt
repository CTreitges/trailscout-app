package de.ctreitges.locuscraft.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Foto-Bereich im Punkt-Bildschirm (F25): Knöpfe, Vorschau, Entfernen, Hinweis ohne Kamera, gesperrt beim Übernehmen. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
// Context7: Robolectric GraphicsMode — NATIVE dekodiert JPEG echt (Vorschau erscheint wie auf dem Gerät).
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PointPhotoSectionTest {
    @get:Rule
    val rule = createComposeRule()

    private val calls = mutableListOf<String>()

    private fun jpeg(): File {
        val file = File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "foto.jpg")
        val bitmap = Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        return file
    }

    private fun show(photo: File?, busy: Boolean = false, hint: String? = null) = rule.setContent {
        PointPhotoSection(
            photo = photo,
            busy = busy,
            hint = hint,
            onTake = { calls += "take" },
            onPick = { calls += "pick" },
            onRemove = { calls += "remove" },
        )
    }

    @Test
    fun withoutPhotoOffersCameraAndGalleryButNoRemove() {
        show(photo = null)
        rule.onNodeWithText("Foto aufnehmen").performClick()
        rule.onNodeWithText("Foto wählen").performClick()
        rule.onNodeWithText("Foto entfernen").assertDoesNotExist()
        assertEquals(listOf("take", "pick"), calls)
    }

    @Test
    fun withPhotoShowsPreviewAndRemove() {
        show(photo = jpeg())
        rule.waitUntil(5_000) { rule.onAllNodesWithContentDescription("Foto des Punkts").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Foto entfernen").performClick()
        assertEquals(listOf("remove"), calls)
    }

    @Test
    fun hintExplainsMissingCameraAndBusyLocksButtons() {
        show(photo = null, busy = true, hint = "Keine Kamera-App gefunden. Der Punkt geht auch ohne Foto.")
        rule.onNodeWithText("Keine Kamera-App gefunden", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Foto wird hinzugefügt …").assertIsDisplayed()
        rule.onNodeWithText("Foto aufnehmen").assertIsNotEnabled()
        rule.onNodeWithText("Foto wählen").assertIsNotEnabled()
    }
}
