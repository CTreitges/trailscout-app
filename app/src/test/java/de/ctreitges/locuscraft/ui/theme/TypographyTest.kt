package de.ctreitges.locuscraft.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import de.ctreitges.locuscraft.ui.theme.PaletteContrastTest.Companion.resFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Audit S20/M4: Texte ohne eigene Größe (Dialogknöpfe, „Weiter“, „Später“) fielen auf 14 oder 12 sp zurück. */
class TypographyTest {
    private val steps: Map<String, TextStyle> = with(TsTypography) {
        mapOf(
            "headlineLarge" to headlineLarge, "headlineMedium" to headlineMedium, "headlineSmall" to headlineSmall,
            "titleLarge" to titleLarge, "titleMedium" to titleMedium, "titleSmall" to titleSmall,
            "bodyLarge" to bodyLarge, "bodyMedium" to bodyMedium, "bodySmall" to bodySmall,
            "labelLarge" to labelLarge, "labelMedium" to labelMedium, "labelSmall" to labelSmall,
        )
    }

    @Test
    fun noStepIsSmallerThanSixteenSp() {
        val small = steps.filterValues { it.fontSize.value < 16f }.mapValues { it.value.fontSize }
        assertTrue("Stufen unter 16 sp: $small", small.isEmpty())
    }

    @Test
    fun linesAreTallerThanTheirText() {
        val tight = steps.filterValues { it.lineHeight.value < it.fontSize.value * 1.2f }.keys
        assertTrue("Zeilen zu eng: $tight", tight.isEmpty())
    }

    @Test
    fun buttonsAndReadingTextUseTheirSteps() {
        assertEquals(18.sp, TsTypography.labelLarge.fontSize)
        assertEquals(22.sp, TsTypography.titleLarge.fontSize)
        assertEquals(18.sp, TsTypography.bodyLarge.fontSize)
    }

    /** Feste Größen unter 16 sp gibt es im Code nicht mehr. */
    @Test
    fun noNewFixedSizeBelowSixteenSp() {
        val found = resFile("src/main/java").walkTopDown().filter { it.extension == "kt" }
            .associate { f -> f.name to SMALL.findAll(f.readText()).count() }.filterValues { it > 0 }
        assertTrue("Bedientext unter 16 sp: $found", found.isEmpty())
    }

    @Test
    fun patternFindsSmallSizesOnly() {
        listOf("fontSize = 15.sp", "fontSize = 9.sp", "fontSize = 14.5.sp").forEach { assertTrue(it, SMALL.containsMatchIn(it)) }
        listOf("fontSize = 16.sp", "fontSize = 22.sp", "lineHeight = 14.sp").forEach { assertTrue(it, !SMALL.containsMatchIn(it)) }
    }

    private companion object {
        val SMALL = Regex("""fontSize = (?:[0-9]|1[0-5])(?:\.[0-9]+)?\.sp""")
    }
}
