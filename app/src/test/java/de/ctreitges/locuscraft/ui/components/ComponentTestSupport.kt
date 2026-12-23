package de.ctreitges.locuscraft.ui.components

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.ui.theme.TrailScoutTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

/** Inhalt im App-Theme mit fester Schriftgröße (1f = 100 %, 2f = 200 %). */
internal fun ComposeContentTestRule.show(fontScale: Float, content: @Composable () -> Unit) = setContent {
    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
        TrailScoutTheme(content)
    }
}

/** Track-Seite: Das Höhenprofil rechnet ein Hintergrund-Faden, den weder waitForIdle noch die Testuhr abwarten. */
internal fun ComposeContentTestRule.awaitElevation() {
    val loading = ApplicationProvider.getApplicationContext<Context>().getString(R.string.elevation_loading)
    waitUntil(timeoutMillis = 5_000) { onAllNodesWithText(loading).fetchSemanticsNodes().isEmpty() }
}

internal val isHeading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

/** Wörter, die getrennt sind, obwohl sie allein in eine Zeile passen. Nach „-“ und „/“ darf eine Zeile enden. */
internal fun TextLayoutResult.needlesslySplitWords(): List<String> {
    val text = layoutInput.text.text
    fun ends(c: Char) = c.isWhitespace() || c == '-' || c == '/'
    return (0 until lineCount - 1).map { getLineEnd(it) }.filter { !ends(text[it - 1]) && !ends(text[it]) }.mapNotNull { at ->
        val start = (at downTo 1).firstOrNull { ends(text[it - 1]) } ?: 0
        val end = (at until text.length).firstOrNull { ends(text[it]) } ?: text.length
        val width = (start until end).sumOf { getBoundingBox(it).width.toDouble() }
        // Knapp passend zählt nicht: Android rechnet den Überhang der Buchstaben mit.
        text.substring(start, end).takeIf { width < size.width - 2 }
    }
}

/** Erste Zeile eines Texts: wie viel von ihr zu sehen ist und wie hoch sie im gesetzten Text wirklich ist. */
internal class FirstLine(val visible: Dp, val whole: Dp) {
    val isWhole get() = whole > 0.dp && visible >= whole
}

/** Gemessen statt aus `lineHeight` gerechnet: Bei großer Schrift ist eine Zeile höher, als `lineHeight.toDp()` sagt. */
internal fun SemanticsNodeInteraction.firstLine(): FirstLine {
    val results = mutableListOf<TextLayoutResult>()
    performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
    val node = fetchSemanticsNode()
    val top = node.positionInRoot.y
    val whole = results.single().getLineBottom(0)
    val visible = minOf(node.boundsInRoot.bottom, top + whole) - maxOf(node.boundsInRoot.top, top)
    return with(node.layoutInfo.density) { FirstLine(visible.coerceAtLeast(0f).toDp(), whole.toDp()) }
}

/**
 * Text ganz lesbar: nichts gekürzt, nichts über den Rand, kein Wort mitten im Wort umgebrochen.
 *
 * Nicht über `hasVisualOverflow`: Die Semantik-Aktion legt den Text mit dem ganzen verfügbaren Platz neu an, `size` stammt aber vom
 * Bildschirm. Jeder Text, der schmaler ist als sein Platz, gälte damit als zu breit (foundation 1.13.0,
 * `ParagraphLayoutCache.slowCreateTextLayoutResultOrNull`). Darum zählt die Breite der Zeilen. Gegenprobe: [ReadableCheckTest].
 */
internal fun SemanticsNodeInteraction.assertFullyReadable() {
    val results = mutableListOf<TextLayoutResult>()
    performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
    val layout = results.single()
    val text = layout.layoutInput.text.text
    assertFalse("„$text“ läuft über", layout.didOverflowHeight)
    for (line in 0 until layout.lineCount) {
        assertFalse("„$text“ gekürzt", layout.isLineEllipsized(line))
        // Beide Maße sind nie kleiner als die sichtbare Zeile: rechts − links ist bei zentriertem Text auf ganze Pixel nach außen
        // gerundet, `getLineWidth` zählt Leerzeichen am Zeilenende mit. Das kleinere ist genau genug, ganz ohne Toleranz.
        val width = minOf(layout.getLineRight(line) - layout.getLineLeft(line), layout.multiParagraph.getLineWidth(line))
        assertTrue("„$text“ läuft über: Zeile ${line + 1} ist $width breit, Platz ${layout.size.width}", width <= layout.size.width)
        if (line == layout.lineCount - 1) break
        val end = layout.getLineEnd(line)
        assertTrue("„$text“ im Wort getrennt an Stelle $end", text[end - 1].isWhitespace() || text[end - 1] == '-' || text[end].isWhitespace())
    }
}
