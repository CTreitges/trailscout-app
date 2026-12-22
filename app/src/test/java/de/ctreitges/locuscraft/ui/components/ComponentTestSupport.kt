package de.ctreitges.locuscraft.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import de.ctreitges.locuscraft.ui.theme.TrailScoutTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

/** Inhalt im App-Theme mit fester Schriftgröße (1f = 100 %, 2f = 200 %). */
internal fun ComposeContentTestRule.show(fontScale: Float, content: @Composable () -> Unit) = setContent {
    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
        TrailScoutTheme(content)
    }
}

internal val isHeading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

/** Text ganz lesbar: nichts gekürzt, nichts über den Rand, kein Wort mitten im Wort umgebrochen. */
internal fun SemanticsNodeInteraction.assertFullyReadable() {
    val results = mutableListOf<TextLayoutResult>()
    performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
    val layout = results.single()
    val text = layout.layoutInput.text.text
    assertFalse("„$text“ läuft über", layout.hasVisualOverflow)
    for (line in 0 until layout.lineCount - 1) {
        assertFalse("„$text“ gekürzt", layout.isLineEllipsized(line))
        val end = layout.getLineEnd(line)
        assertTrue("„$text“ im Wort getrennt an Stelle $end", text[end - 1].isWhitespace() || text[end - 1] == '-' || text[end].isWhitespace())
    }
}
