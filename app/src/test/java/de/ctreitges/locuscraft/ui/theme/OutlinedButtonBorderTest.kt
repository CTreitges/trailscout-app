package de.ctreitges.locuscraft.ui.theme

import de.ctreitges.locuscraft.ui.theme.PaletteContrastTest.Companion.resFile
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * App-Prüfung 02.12. (F7): Material 3 zeichnet den Rand umrandeter Knöpfe in `outlineVariant` (≈ 1,6:1 auf dem
 * Hintergrund) — draußen ist die Knopffläche dann nicht zu sehen. Alle Umriss-Knöpfe laufen über [TsOutlinedButton]
 * (Rand `outline`, Kontrast in PaletteContrastTest); ein direkter `OutlinedButton(`-Aufruf oder ein Import von
 * `material3.OutlinedButton` außerhalb von TsOutlinedButton.kt fällt hier auf. Kommentare zählen nicht (Review PR #20).
 */
class OutlinedButtonBorderTest {
    private val direct = Regex("""(?<![A-Za-z])OutlinedButton\(""")
    private val import = Regex("""^import androidx\.compose\.material3\.OutlinedButton\b""")

    private fun isComment(line: String) = line.trimStart().let { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") }

    private fun violates(line: String) = !isComment(line) && (direct.containsMatchIn(line) || import.containsMatchIn(line.trim()))

    @Test
    fun everyOutlinedButtonUsesTheVisibleBorder() {
        val hits = resFile("src/main/java").walkTopDown()
            .filter { it.isFile && it.extension == "kt" && it.name != "TsOutlinedButton.kt" }
            .flatMap { f -> f.readLines().mapIndexedNotNull { n, line -> if (violates(line)) "${f.name}:${n + 1}" else null } }
            .toList()
        assertTrue("OutlinedButton ohne sichtbaren Rand (TsOutlinedButton nehmen): $hits", hits.isEmpty())
    }

    @Test
    fun patternFindsDirectCallsAndAliasImports() {
        assertTrue(violates("        OutlinedButton(onClick = onCancel) {"))
        assertTrue(violates("import androidx.compose.material3.OutlinedButton as OB"))
        assertTrue(violates("import androidx.compose.material3.OutlinedButton"))
    }

    @Test
    fun patternIgnoresWrapperFieldsAndComments() {
        assertFalse(violates("        TsOutlinedButton(onClick = onCancel) {"))
        assertFalse(violates("        OutlinedTextField(value = name)"))
        assertFalse(violates("    // statt OutlinedButton(…) jetzt TsOutlinedButton"))
        assertFalse(violates(" * Früher OutlinedButton(onClick = …)."))
        assertFalse(violates("import androidx.compose.material3.OutlinedTextField"))
    }
}
