package de.ctreitges.locuscraft.ui.components

import android.view.View
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.ui.ScreenOverlay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Formular-Gerüst (Audit S7, S21): Knöpfe fest unten, auch mit Tastatur; bei wenig Höhe scrollen sie mit. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TsFormScaffoldTest {
    @get:Rule
    val rule = createComposeRule()

    private var height by mutableStateOf(914.dp)
    private val events = mutableListOf<String>()
    private lateinit var view: View

    private fun form(fontScale: Float = 1f, saveLabel: String = "Speichern", saveEnabled: Boolean = true) {
        rule.show(fontScale) {
            view = LocalView.current
            TsFormScaffold(
                title = "Punkt bearbeiten",
                onCancel = { events += "abbrechen" },
                onSave = { events += "speichern" },
                modifier = Modifier.height(height),
                saveLabel = saveLabel,
                saveEnabled = saveEnabled,
            ) {
                repeat(20) { n ->
                    OutlinedTextField("Wert $n", {}, label = { Text("Feld $n") }, modifier = Modifier.testTag("feld$n"))
                }
            }
        }
    }

    private fun bounds(text: String) = rule.onNodeWithText(text).getBoundsInRoot()

    private fun keyboard(heightDp: Int, navigationDp: Int = 0) {
        rule.runOnUiThread {
            val density = view.resources.displayMetrics.density
            fun bottom(dp: Int) = Insets.of(0, 0, 0, (dp * density).toInt())
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), bottom(heightDp))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), bottom(navigationDp))
                .build()
            ViewCompat.dispatchApplyWindowInsets(view.rootView, insets)
        }
        rule.waitForIdle()
    }

    @Test
    fun cancelIsLeftAndSaveIsRightAtTheBottom() {
        form()
        val cancel = bounds("Abbrechen")
        val save = bounds("Speichern")
        assertTrue("Reihenfolge: $cancel, $save", cancel.right < save.left)
        assertEquals(cancel.top.value, save.top.value, 1f)
        assertTrue("nicht unten: $save", save.bottom > rule.onRoot().getBoundsInRoot().bottom - 24.dp)
        rule.onNodeWithTag("feld19").performScrollTo().assertIsDisplayed()
        assertEquals("fest beim Scrollen", save.top.value, bounds("Speichern").top.value, 1f)
        rule.onNodeWithText("Speichern").performClick()
        rule.onNodeWithText("Abbrechen").performClick()
        rule.onNodeWithContentDescription("Zurück").performClick()
        assertEquals(listOf("speichern", "abbrechen", "abbrechen"), events)
    }

    @Test
    fun titleIsHeading() {
        form()
        rule.onNodeWithText("Punkt bearbeiten").assert(isHeading)
    }

    @Test
    fun buttonsStayReadableAtDoubleFont() {
        form(fontScale = 2f, saveLabel = "Auf Karte zeigen")
        listOf("Auf Karte zeigen", "Abbrechen").forEach {
            rule.onNodeWithText(it).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            rule.onNodeWithText(it, useUnmergedTree = true).assertFullyReadable()
        }
        assertTrue("Hauptaktion oben", bounds("Auf Karte zeigen").bottom <= bounds("Abbrechen").top)
    }

    @Test
    fun longLabelGetsMoreThanHalf() {
        form(saveLabel = "Auf Karte zeigen")
        val save = bounds("Auf Karte zeigen")
        assertTrue("nebeneinander", bounds("Abbrechen").right < save.left)
        rule.onNodeWithText("Auf Karte zeigen", useUnmergedTree = true).assertFullyReadable()
    }

    @Test
    fun keyboardLiftsTheButtons() {
        form()
        val before = bounds("Speichern").bottom
        keyboard(300)
        assertLifted(before, 300.dp)
    }

    /** Der äußere Scaffold hat die Navigationsleiste schon abgezogen: nur der Rest der Tastatur zählt. */
    @Test
    fun navigationBarIsNotCountedTwice() {
        form()
        val before = bounds("Speichern").bottom
        keyboard(300, navigationDp = 48)
        assertLifted(before, 252.dp)
    }

    /** In der App liegt das Formular in `ScreenOverlay`, das den Abstand schon einhält: Er zählt trotzdem nur einmal. */
    @Test
    fun overlayAndFormCountTheKeyboardOnce() {
        rule.show(1f) {
            view = LocalView.current
            ScreenOverlay { TsFormScaffold("Punkt bearbeiten", onCancel = {}, onSave = {}) { Text("Inhalt") } }
        }
        val before = bounds("Speichern").bottom
        keyboard(300)
        assertLifted(before, 300.dp)
    }

    /** Bildschirme ohne Gerüst (Suche, noch nicht umgestellte Formulare): Ihr Ende bleibt über der Tastatur. */
    @Test
    fun plainScreensEndAboveTheKeyboard() {
        rule.show(1f) {
            view = LocalView.current
            ScreenOverlay {
                Column(verticalArrangement = Arrangement.Bottom) { Text("Letzte Zeile", Modifier.testTag("ende")) }
            }
        }
        val before = rule.onNodeWithTag("ende").getBoundsInRoot().bottom
        keyboard(300)
        assertEquals(300f, (before - rule.onNodeWithTag("ende").getBoundsInRoot().bottom).value, 2f)
    }

    private fun assertLifted(before: Dp, by: Dp) = assertEquals(by.value, (before - bounds("Speichern").bottom).value, 2f)

    @Test
    fun lowHeightScrollsTheButtonsAndKeepsTheFocus() {
        form()
        rule.onNodeWithTag("feld0").performClick().assertIsFocused()
        height = 300.dp
        rule.waitForIdle()
        rule.onNodeWithTag("feld0").assertIsFocused()
        rule.onNodeWithText("Speichern").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(listOf("speichern"), events)
    }

    @Test
    fun saveCanBeDisabled() {
        form(saveEnabled = false)
        rule.onNodeWithText("Speichern").assertIsNotEnabled().performClick()
        assertEquals(emptyList<String>(), events)
    }
}
