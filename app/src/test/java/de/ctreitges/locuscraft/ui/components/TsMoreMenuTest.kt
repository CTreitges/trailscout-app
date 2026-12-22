package de.ctreitges.locuscraft.ui.components

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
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

/** „Mehr“-Menü: erst nach Tippen offen, ein Eintrag wirkt einmal und schließt das Menü. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TsMoreMenuTest {
    @get:Rule
    val rule = createComposeRule()

    private fun check(fontScale: Float) {
        val events = mutableListOf<String>()
        rule.show(fontScale) {
            TsMoreMenu(
                listOf(
                    TsMenuItem("Route umkehren") { events += "umkehren" },
                    TsMenuItem("Teilen", enabled = false) { events += "teilen" },
                    TsMenuItem("Track löschen", destructive = true) { events += "löschen" },
                ),
            )
        }
        rule.onNodeWithText("Route umkehren").assertDoesNotExist()
        rule.onNodeWithContentDescription("Mehr").assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).performClick()
        rule.onNodeWithText("Teilen").assertIsNotEnabled()
        rule.onNodeWithText("Track löschen").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        rule.onNodeWithText("Route umkehren", useUnmergedTree = true).assertFullyReadable()
        rule.onNodeWithText("Track löschen").performClick()
        rule.waitForIdle()
        assertEquals(listOf("löschen"), events)
        rule.onNodeWithText("Track löschen").assertDoesNotExist()
    }

    @Test
    fun itemRunsOnceAndClosesTheMenu() = check(1f)

    @Test
    fun menuStaysReadableAtDoubleFont() = check(2f)
}
