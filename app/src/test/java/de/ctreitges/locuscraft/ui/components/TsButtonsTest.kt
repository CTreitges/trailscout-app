package de.ctreitges.locuscraft.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Haupt- und Nebenknopf: Mindesthöhe, ganzer Text auch bei 200 % Schrift, ausgegraut ohne Wirkung. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TsButtonsTest {
    @get:Rule
    val rule = createComposeRule()

    private val clicks = mutableListOf<String>()

    private fun check(fontScale: Float) {
        rule.show(fontScale) {
            Column {
                TsPrimaryButton("Auf Karte zeigen", { clicks += "haupt" })
                TsSecondaryButton("Noch einmal versuchen", { clicks += "neben" })
            }
        }
        rule.onNodeWithText("Auf Karte zeigen").assertHeightIsAtLeast(64.dp).performClick()
        rule.onNodeWithText("Noch einmal versuchen").assertHeightIsAtLeast(56.dp).performClick()
        assertEquals(listOf("haupt", "neben"), clicks)
        rule.onNodeWithText("Auf Karte zeigen", useUnmergedTree = true).assertFullyReadable()
        rule.onNodeWithText("Noch einmal versuchen", useUnmergedTree = true).assertFullyReadable()
    }

    @Test
    fun buttonsWorkAtNormalFont() = check(1f)

    @Test
    fun buttonsWorkAtDoubleFont() = check(2f)

    @Test
    fun disabledButtonDoesNothing() {
        rule.show(1f) { TsPrimaryButton("Speichern", { clicks += "haupt" }, enabled = false) }
        rule.onNodeWithText("Speichern").assertIsNotEnabled().performClick()
        assertEquals(emptyList<String>(), clicks)
    }
}
