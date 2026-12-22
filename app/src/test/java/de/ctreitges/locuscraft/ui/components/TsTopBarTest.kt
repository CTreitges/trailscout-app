package de.ctreitges.locuscraft.ui.components

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertLeftPositionInRootIsEqualTo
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

/** Bildschirm-Kopf (Audit S6, S15): Pfeil links mit Ansage „Zurück“, Titel als Überschrift, höchstens eine Aktion. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TsTopBarTest {
    @get:Rule
    val rule = createComposeRule()

    private fun check(fontScale: Float) {
        var back = 0
        rule.show(fontScale) {
            TsTopBar("Aufzeichnung speichern", onBack = { back++ }, action = { TsMoreMenu(listOf(TsMenuItem("Teilen") {})) })
        }
        rule.onNodeWithText("Aufzeichnung speichern").assert(isHeading).assertIsDisplayed()
        rule.onNodeWithText("Aufzeichnung speichern", useUnmergedTree = true).assertFullyReadable()
        rule.onNodeWithContentDescription("Zurück")
            .assertLeftPositionInRootIsEqualTo(4.dp)
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        rule.onNodeWithContentDescription("Mehr").assertIsDisplayed()
        assertEquals(1, back)
    }

    @Test
    fun arrowGoesBackAndTitleIsHeading() = check(1f)

    @Test
    fun titleStaysReadableAtDoubleFont() = check(2f)
}
