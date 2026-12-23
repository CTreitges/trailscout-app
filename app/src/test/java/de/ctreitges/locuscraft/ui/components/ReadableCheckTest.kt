package de.ctreitges.locuscraft.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Gegenprobe zu [assertFullyReadable]: sicher passende Texte sind grün, sicher abgeschnittene rot, je bei 100 % und 200 % Schrift.
 * Die Maße stehen in der Ausgabe des Tests. Größen so gewählt, dass das Ergebnis nicht an einzelnen Pixeln hängt.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReadableCheckTest {
    @get:Rule
    val rule = createComposeRule()

    private val sentence = "Der Weg ist hier sehr lang und passt auf keinen Fall in eine so kleine Fläche"
    private val longWord = "Donaudampfschifffahrtsgesellschaftskapitänsmützenabzeichen"

    private fun layoutOf(text: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText(text, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.single()
    }

    /** true = als lesbar gemeldet. */
    private fun reportedReadable(name: String, fontScale: Float, text: String, content: @Composable () -> Unit): Boolean {
        rule.show(fontScale, content)
        val layout = layoutOf(text)
        val paragraph = layout.multiParagraph
        val lines = (0 until layout.lineCount).joinToString { "${layout.getLineRight(it) - layout.getLineLeft(it)}" }
        println(
            "MASS $name ${(fontScale * 100).toInt()} %: Layout ${layout.size}, Absatz ${paragraph.width}x${paragraph.height}, " +
                "Textbreite ${paragraph.maxIntrinsicWidth}, Zeilenbreiten [$lines], Vorgaben ${layout.layoutInput.constraints}, " +
                "Überlauf breit=${layout.didOverflowWidth} hoch=${layout.didOverflowHeight}",
        )
        val failure = runCatching { rule.onNodeWithText(text, useUnmergedTree = true).assertFullyReadable() }.exceptionOrNull()
        println("MELDUNG $name: ${failure?.message ?: "lesbar"}")
        if (failure != null && failure !is AssertionError) throw failure
        return failure == null
    }

    private fun shortTextInWideSpace(fontScale: Float) = assertTrue(
        reportedReadable("kurz, viel Platz", fontScale, "Ja") {
            Box(Modifier.width(300.dp)) { Text("Ja", style = MaterialTheme.typography.titleLarge) }
        },
    )

    private fun shortTextFillingWidth(fontScale: Float) = assertTrue(
        reportedReadable("kurz, volle Breite", fontScale, "Ja") {
            Box(Modifier.width(300.dp)) { Text("Ja", Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleLarge) }
        },
    )

    /** Zentriert wie in den Knöpfen, gerade und ungerade Breite: Android rundet dort die Ränder der Zeile nach außen. */
    private fun centeredText(fontScale: Float, width: Int) = assertTrue(
        reportedReadable("zentriert in $width", fontScale, "Auf Karte zeigen") {
            Box(Modifier.width(width.dp)) { Text("Auf Karte zeigen", textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge) }
        },
    )

    private fun tooTall(fontScale: Float) = assertEquals(
        false,
        reportedReadable("zu hoch", fontScale, sentence) {
            Box(Modifier.size(40.dp, 10.dp)) { Text(sentence, style = MaterialTheme.typography.titleLarge) }
        },
    )

    private fun ellipsized(fontScale: Float) = assertEquals(
        false,
        reportedReadable("eine Zeile mit Punkten", fontScale, sentence) {
            Box(Modifier.width(40.dp)) { Text(sentence, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge) }
        },
    )

    private fun cutAtTheSide(fontScale: Float) = assertEquals(
        false,
        reportedReadable("eine Zeile, seitlich abgeschnitten", fontScale, sentence) {
            Box(Modifier.width(40.dp)) { Text(sentence, softWrap = false, style = MaterialTheme.typography.titleLarge) }
        },
    )

    private fun brokenWord(fontScale: Float) = assertEquals(
        false,
        reportedReadable("Wort getrennt", fontScale, longWord) {
            Box(Modifier.width(40.dp)) { Text(longWord, style = MaterialTheme.typography.titleLarge) }
        },
    )

    @Test fun shortTextIsReadableAtNormalFont() = shortTextInWideSpace(1f)

    @Test fun shortTextIsReadableAtDoubleFont() = shortTextInWideSpace(2f)

    @Test fun fillingTextIsReadableAtNormalFont() = shortTextFillingWidth(1f)

    @Test fun fillingTextIsReadableAtDoubleFont() = shortTextFillingWidth(2f)

    @Test fun centeredTextIsReadableAtNormalFont() = centeredText(1f, 400)

    @Test fun centeredTextIsReadableAtDoubleFont() = centeredText(2f, 400)

    @Test fun centeredTextInOddWidthIsReadableAtNormalFont() = centeredText(1f, 401)

    @Test fun centeredTextInOddWidthIsReadableAtDoubleFont() = centeredText(2f, 401)

    @Test fun tooTallIsReportedAtNormalFont() = tooTall(1f)

    @Test fun tooTallIsReportedAtDoubleFont() = tooTall(2f)

    @Test fun ellipsisIsReportedAtNormalFont() = ellipsized(1f)

    @Test fun ellipsisIsReportedAtDoubleFont() = ellipsized(2f)

    @Test fun sideCutIsReportedAtNormalFont() = cutAtTheSide(1f)

    @Test fun sideCutIsReportedAtDoubleFont() = cutAtTheSide(2f)

    @Test fun brokenWordIsReportedAtNormalFont() = brokenWord(1f)

    @Test fun brokenWordIsReportedAtDoubleFont() = brokenWord(2f)

    /**
     * Fühler für echte Schriftmaße: „W“ ist breiter als „i“. Die Platzhalter-Grafik (LEGACY) zählt nur Zeichen; dort sagt die
     * Breitenprüfung nichts, und der Test wird mit Grund übersprungen. In der CI (Umgebungsvariable `CI`) wird er nie übersprungen.
     */
    @Test
    fun lettersAreReallyMeasured() {
        rule.show(1f) {
            Box { Text("iiiiiiii"); Text("WWWWWWWW") }
        }
        val narrow = layoutOf("iiiiiiii").multiParagraph.maxIntrinsicWidth
        val wide = layoutOf("WWWWWWWW").multiParagraph.maxIntrinsicWidth
        println("MASS Schrift: 8×i = $narrow, 8×W = $wide")
        val measured = wide > narrow * 2
        val detail = "hier nicht messbar: 8×i = $narrow, 8×W = $wide"
        if (!measured) println("MASS $detail")
        if (System.getenv("CI") == null) assumeTrue(detail, measured)
        assertTrue(detail, measured)
    }
}
