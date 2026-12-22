package de.ctreitges.locuscraft.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.ui.components.show
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Kompassnadel (F12): Tippen → Norden, Vorleser-Zustand, „N“ wächst nicht mit. Die Modi stehen im Menü (ToolboxTest). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RotationControlsUiTest {
    @get:Rule
    val rule = createComposeRule()

    private var bearing by mutableFloatStateOf(0f)

    private fun show(fontScale: Float = 1f) = rule.show(fontScale) { CompassNeedle(bearing = { bearing }, onClick = { bearing = 0f }) }

    private fun stateIs(text: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text)

    @Test
    fun needleTurnsNorth() {
        bearing = 90f
        show()
        rule.onNodeWithTag(NEEDLE_TAG).assert(stateIs("Karte um 90 Grad gedreht"))
        rule.onNodeWithTag(NEEDLE_TAG).performClick()
        rule.onNodeWithTag(NEEDLE_TAG).assert(stateIs("Norden ist oben"))
    }

    /** M8: Das „N“ lag bei 200 % Schrift über der Spitze; es bleibt 13 dp groß. */
    @Test
    fun letterStaysAboveTheNeedleAtLargeFont() {
        show(fontScale = 2f)
        val results = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText("N", useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        val input = results.single().layoutInput
        val size = with(input.density) { input.style.fontSize.toDp() }
        assertTrue("N ist $size groß", size <= 13.5.dp)
    }

    @Test
    fun needleTellsScreenReaderWhereNorthIs() {
        bearing = 359.6f // rundet auf 360 = Norden
        show()
        rule.onNodeWithTag(NEEDLE_TAG).assert(stateIs("Norden ist oben"))
        bearing = 270f
        rule.onNodeWithTag(NEEDLE_TAG).assert(stateIs("Karte um 270 Grad gedreht"))
        bearing = -45f
        rule.onNodeWithTag(NEEDLE_TAG).assert(stateIs("Karte um 315 Grad gedreht"))
    }
}
