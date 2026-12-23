package de.ctreitges.locuscraft.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.ui.components.show
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Aufgeklappt fragt der Kartenbildschirm die Fußreihe nach ihrem Eigenmaß, bevor er sie misst. Eine Reihe fragt dabei ihre Plätze mit
 * unbegrenzter Breite; die Mitte rechnete damit, und die App stürzte beim Aufklappen jedes Arbeitsbereichs ab (CI-Lauf 28).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w320dp-h645dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BarRowNaturalSizeTest {
    @get:Rule
    val rule = createComposeRule()

    /** Beginnt neben den geprüften Stufen, damit auch die erste neu misst. */
    private var fontScale by mutableStateOf(0.85f)
    private var least = 0
    private var most = 0
    private var measured = 0

    private fun check() {
        rule.show(1f) {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                Layout({
                    BarRow(
                        BarPlace(R.drawable.ic_close, "Abbrechen"), BarPlace(R.drawable.ic_check, "Punkt setzen"), BarPlace(R.drawable.ic_check, "Mehr"),
                    )
                }) { parts, constraints ->
                    val row = parts.single()
                    least = row.minIntrinsicHeight(constraints.maxWidth)
                    most = row.maxIntrinsicHeight(constraints.maxWidth)
                    val placed = row.measure(Constraints.fixedWidth(constraints.maxWidth))
                    measured = placed.height
                    layout(placed.width, placed.height) { placed.place(0, 0) }
                }
            }
        }
        for (font in listOf(1f, 1.3f, 1.8f, 2f)) {
            rule.runOnIdle { fontScale = font; measured = 0 }
            rule.waitForIdle()
            val name = "Schrift ${(font * 100).toInt()} %: Eigenmaß $least bis $most, gemessen $measured"
            assertTrue(name, measured > 0)
            // Kleiner als gemessen, dann schnitte der Bereich die Fußreihe ab.
            assertTrue(name, least >= measured && most >= measured)
        }
    }

    @Test fun theBarKnowsItsHeightBeforeItIsMeasured() = check()
    @Test @Config(qualifiers = "w320dp-h718dp-540dpi") fun alsoWithTheDensityOfThePhone() = check()
}
