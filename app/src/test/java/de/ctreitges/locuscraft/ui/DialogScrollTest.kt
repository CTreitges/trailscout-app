package de.ctreitges.locuscraft.ui

import de.ctreitges.locuscraft.ui.theme.PaletteContrastTest.Companion.resFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Abnahme F20: `AlertDialog` rollt nicht von selbst. Passt sein Inhalt nicht (quer, große Schrift), drückt er Knöpfe auf null und
 * schneidet Text ab. Jeder `AlertDialog(` der App muss darum in seinem Aufruf `verticalScroll(` haben. Ob die Knöpfe dann wirklich
 * erreichbar sind, messen [DialogButtonsTest] und [MoreDialogButtonsTest]; dort gehört auch jeder neue Dialog hinein.
 */
class DialogScrollTest {
    private val call = Regex("""(?<![A-Za-z])(Basic)?AlertDialog\(""")

    /** Zeilen in [source], in denen ein Dialog ohne Rollen beginnt. Kommentare zählen nicht. */
    private fun fixedDialogs(source: String): List<Int> {
        val code = source.lines().joinToString("\n") { line -> if (line.trimStart().startsWith("*")) "" else line.substringBefore("//") }
        return call.findAll(code).filterNot { "verticalScroll(" in arguments(code, it.range.last) }
            .map { code.substring(0, it.range.first).count { c -> c == '\n' } + 1 }.toList()
    }

    /** Alles zwischen der Klammer an [open] und ihrem Gegenstück. */
    private fun arguments(code: String, open: Int): String {
        var depth = 0
        val end = (open until code.length).firstOrNull {
            when (code[it]) {
                '(' -> depth++
                ')' -> depth--
            }
            depth == 0
        }
        return code.substring(open, end ?: code.length)
    }

    @Test
    fun everyDialogOfTheAppScrolls() {
        val sources = resFile("src/main/java").walkTopDown().filter { it.extension == "kt" }.toList()
        assertTrue("keine Dialoge gefunden", sources.sumOf { call.findAll(it.readText()).count() } >= 10)
        val fixed = sources.flatMap { file -> fixedDialogs(file.readText()).map { "${file.name}:$it" } }
        assertEquals("Dialog rollt nicht, Knöpfe können fehlen", emptyList<String>(), fixed)
    }

    @Test
    fun aDialogWithoutScrollingIsFound() {
        val fixed = "fun A() {\n    AlertDialog(\n        text = { Column { Button({}) { } } },\n    )\n}\n"
        assertEquals(listOf(2), fixedDialogs(fixed))
        assertEquals("Rollen daneben zählt nicht", listOf(2), fixedDialogs(fixed + "val m = Modifier.verticalScroll(s)\n"))
        assertEquals("im Kommentar auch nicht", listOf(2), fixedDialogs(fixed.replace("{ Column", "{ // verticalScroll(s)\nColumn")))
        assertEquals(emptyList<Int>(), fixedDialogs(fixed.replace("Column {", "Column(Modifier.verticalScroll(s)) {")))
    }
}
