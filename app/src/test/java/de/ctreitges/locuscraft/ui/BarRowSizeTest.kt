package de.ctreitges.locuscraft.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.recording.LiveValues
import de.ctreitges.locuscraft.ui.theme.TrailScoutTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.roundToInt

/**
 * Die Leiste in einem Rahmen, der sie vor dem Messen nach ihren Maßen fragt. Compose fragt dabei auch ohne Grenze für die Breite; die
 * Leiste stürzte dann ab („Can't represent a width of 1073741787“, CI-Lauf 28). Genannte und wirkliche Höhe sind gleich.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w320dp-h718dp-540dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BarRowSizeTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private class Case(val name: String, vararg val labels: String, val bar: @Composable () -> Unit)

    private fun place(label: String) = BarPlace(R.drawable.ic_ts_point, label, onClick = {})
    private fun row(name: String, left: String?, middle: String, right: String?) =
        Case(name, *listOfNotNull(left, middle, right).toTypedArray()) { BarRow(left?.let(::place), place(middle), right?.let(::place)) }

    private val undoWhileSearching = row("Suche", "Rückgängig", "Abbrechen", "Beenden")
    private val roundWhileSearching = row("Suche nach einer Runde", "Andere Runde", "Abbrechen", "Beenden")
    private val riding = RecordingUi.Active(LiveValues(754_000, 1_200.0), paused = false, waitingForGps = false)
    private val cases = listOf(
        undoWhileSearching, roundWhileSearching,
        row("Route fertig", "Rückgängig", "Starten", "Beenden"),
        row("Fadenkreuz", null, "Liegt richtig", "Abbrechen"),
        row("Messen", "Rückgängig", "Fertig", null),
        row("nur die Mitte", null, "Fertig", null),
        Case("Karte", "Aufzeichnen", "Menü", "Punkt hier") { MapBar(RecordingUi.Idle, false, MapBarActions({}, {}, {}, {})) },
        Case("Aufzeichnung", "Menü", "Punkt hier") { MapBar(riding, false, MapBarActions({}, {}, {}, {})) },
    )

    /** Was der Rahmen der Leiste beim Messen vorgibt. */
    private enum class Limit { WIDTH_AND_HEIGHT, WIDTH, NONE }

    private var case by mutableStateOf(undoWhileSearching)
    private var font by mutableFloatStateOf(1f)
    private var limit by mutableStateOf(Limit.WIDTH_AND_HEIGHT)
    private val metrics get() = rule.activity.resources.displayMetrics
    private val state get() = "${metrics.densityDpi} dpi, ${(font * 100).roundToInt()} %, ${case.name}, $limit"

    /** Genannte Maße der letzten Messung in Bildpunkten: Höhen bei der Breite des Bildschirms, Breiten mit und ohne Grenze für die Höhe. */
    private var heights = emptyList<Int>()
    private var narrowest = emptyList<Int>()
    private var widest = emptyList<Int>()
    private var size = IntSize.Zero

    private fun show() = rule.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, font)) {
            TrailScoutTheme {
                Layout({ case.bar() }) { measurables, constraints ->
                    val bar = measurables.single()
                    val (width, height) = constraints.maxWidth to constraints.maxHeight
                    heights = listOf(bar.minIntrinsicHeight(width), bar.maxIntrinsicHeight(width))
                    narrowest = listOf(bar.minIntrinsicWidth(height), bar.minIntrinsicWidth(Constraints.Infinity))
                    widest = listOf(bar.maxIntrinsicWidth(height), bar.maxIntrinsicWidth(Constraints.Infinity))
                    bar.minIntrinsicHeight(Constraints.Infinity)
                    bar.maxIntrinsicHeight(Constraints.Infinity)
                    val placed = bar.measure(
                        when (limit) {
                            Limit.WIDTH_AND_HEIGHT -> Constraints(maxWidth = width, maxHeight = height)
                            Limit.WIDTH -> Constraints(maxWidth = width)
                            Limit.NONE -> Constraints()
                        },
                    )
                    size = IntSize(placed.width, placed.height)
                    layout(width, height) { placed.place(0, 0) }
                }
            }
        }
    }

    private fun go(next: Case, fontScale: Float, nextLimit: Limit) {
        case = next
        font = fontScale
        limit = nextLimit
        rule.waitForIdle()
    }

    private fun button(label: String) = rule.onNode(hasText(label) and hasClickAction()).fetchSemanticsNode().let { Rect(it.positionInRoot, it.size.toSize()) }

    private fun lineCount(label: String): Int {
        val results = mutableListOf<TextLayoutResult>()
        rule.onNode(hasText(label), useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.single().lineCount
    }

    private fun saidAndRealHeightAreTheSame() {
        show()
        val wrong = mutableListOf<String>()
        for (scale in listOf(1f, 1.3f, 1.8f, 2f)) for (next in cases) for (nextLimit in listOf(Limit.WIDTH_AND_HEIGHT, Limit.WIDTH)) {
            go(next, scale, nextLimit)
            println("MESSWERT $state: genannt $heights, wirklich $size, Breite $narrowest bis $widest px")
            if (heights.any { it != size.height } || size.width != metrics.widthPixels) wrong += "$state: genannt $heights, wirklich $size"
            if (narrowest.any { it !in 1..metrics.widthPixels } || narrowest[0] > widest[0]) wrong += "$state: Breite $narrowest bis $widest"
        }
        assertEquals("", wrong.joinToString("\n"))
    }

    @Test fun heightAtLargestDisplaySize() = saidAndRealHeightAreTheSame()

    @Test @Config(qualifiers = "w320dp-h718dp-420dpi") fun heightAt420Dpi() = saidAndRealHeightAreTheSame()

    @Test @Config(qualifiers = "w411dp-h923dp-420dpi") fun heightAtNormalDisplaySize() = saidAndRealHeightAreTheSame()

    /** Der Fall, auf den es ankommt: Steht die Mitte in ihrer eigenen Reihe, nennt die Leiste die Höhe beider Reihen. */
    @Test
    fun heightCountsTheRowOfTheMiddle() {
        show()
        for (searching in listOf(undoWhileSearching, roundWhileSearching)) {
            go(searching, 2f, Limit.WIDTH)
            val (side, middle) = searching.labels.map(::button)
            assertTrue("$state: „Abbrechen“ $middle steht nicht über den Seiten $side", middle.bottom <= side.top)
            assertEquals(state, List(2) { size.height }, heights)
            assertTrue("$state: $heights für zwei Reihen", heights[0] >= middle.height + side.height)
        }
    }

    /** In einem Rahmen ohne Breite, etwa einem seitlich rollenden, nimmt sich die Leiste so viel, wie sie für eine Reihe braucht. */
    @Test
    fun withoutAWidthEveryTextIsInOneLine() {
        show()
        for (scale in listOf(1f, 2f)) for (next in cases) {
            go(next, scale, Limit.NONE)
            assertEquals("$state: Breite", widest[1], size.width)
            assertEquals("$state: Zeilen", next.labels.map { 1 }, next.labels.map(::lineCount))
            val boxes = next.labels.map(::button)
            assertTrue("$state: nicht nebeneinander: $boxes", boxes.zipWithNext().all { (one, two) -> one.right <= two.left })
        }
    }
}
