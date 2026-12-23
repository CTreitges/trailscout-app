package de.ctreitges.locuscraft.ui

import android.content.Context
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.track.GeoPoint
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
 * Das Fadenkreuz mit den Bildpunktdichten echter Handys. Bei Dichte 1, wie in [MapPointTest], fallen Rundungen auf ganze Bildpunkte nicht
 * auf: „Abbrechen“ war dort ganz zu lesen und auf dem Pixel 9 mit größter Anzeige (320 dp, 540 dpi) nicht.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w320dp-h718dp-540dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CrosshairDensityTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val map = FakePlacingMap(GeoPoint(50.3434, 6.9524))
    private val mapPoint = MapPointController(map, clock = map::now, onPlace = {})
    private var font by mutableFloatStateOf(1f)

    /** So viele Bildpunkte ist die Karte niedriger als sonst. */
    private var lower by mutableIntStateOf(0)
    private val metrics get() = rule.activity.resources.displayMetrics
    private val state get() = "${metrics.densityDpi} dpi, ${(font * 100).roundToInt()} %"

    private fun show() {
        mapPoint.open()
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, font)) {
                TrailScoutTheme {
                    MapScreen(
                        mapView = remember { View(context) },
                        state = MapScreenState(hasMap = true, follow = FollowState.OFF),
                        actions = MapScreenActions({}, {}, {}, onRecord = {}, onPauseResume = {}, onStop = {}, onMenu = {}, onQuickPoint = {}),
                        insets = PaddingValues(top = 52.dp, bottom = 20.dp + (lower / metrics.density).dp),
                        work = mapPointWork(mapPoint, planning = false),
                    )
                }
            }
        }
    }

    /** Was von einer Beschriftung der Leiste zu sehen ist, Zeile für Zeile. */
    private fun lines(text: String): List<String> {
        val results = mutableListOf<TextLayoutResult>()
        rule.onNode(hasText(text) and hasAnyAncestor(hasTestTag(MAP_BAR_TAG)), useUnmergedTree = true)
            .assertIsDisplayed().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        val layout = results.single()
        return List(layout.lineCount) { text.substring(layout.getLineStart(it), layout.getLineEnd(it)).trim() }
    }

    private fun bothLabelsAreReadableInFull() {
        show()
        val cut = mutableListOf<String>()
        for (scale in listOf(1f, 1.15f, 1.3f, 1.5f, 1.8f, 2f)) {
            font = scale
            rule.waitForIdle()
            val (place, cancel) = lines("Liegt richtig") to lines("Abbrechen")
            println("MESSWERT $state: $place $cancel")
            // Nur zwischen den Wörtern getrennt; „Abbre- / chen“ mit Trennstrich ist erlaubt.
            if (place.joinToString(" ") != "Liegt richtig" || cancel.joinToString("") != "Abbrechen") cut += "$state: $place $cancel"
        }
        assertEquals("in der Leiste nicht ganz zu lesen", emptyList<String>(), cut)
    }

    private fun SemanticsNodeInteraction.box() = fetchSemanticsNode().let { Rect(it.positionInRoot, it.size.toSize()) }

    /** Bildpunkt für Bildpunkt niedriger, bis der Rat das Kreuz berühren würde: Bis dahin steht er da, danach nicht mehr. */
    private fun adviceStaysUntilItTouchesTheCrosshair() {
        map.level = 13.0
        show()
        val advice = rule.onNodeWithText(context.getString(R.string.pointplace_closer))
        // Unterkante seiner Fläche: 8 dp unter dem Text, aber nie höher als die der Nadel neben ihm (beide mindestens 56 dp hoch).
        fun room() = rule.onNodeWithTag(CROSSHAIR_TAG).box().top -
            maxOf(advice.box().bottom + (8 * metrics.density).roundToInt(), rule.onNodeWithTag(NEEDLE_TAG).box().bottom)
        for (scale in listOf(1f, 1.3f)) {
            font = scale
            lower = 0
            rule.waitForIdle()
            advice.assertIsDisplayed()
            val untilTouching = room().toInt() * 2
            val rooms = (-4..4).mapNotNull {
                lower = untilTouching + it
                rule.waitForIdle()
                if (advice.isDisplayed()) room() else null
            }
            println("MESSWERT $state: Rat bei $rooms Bildpunkten bis zum Kreuz")
            assertTrue("$state: Der Rat verdeckt das Kreuz: $rooms", rooms.all { it >= 0f })
            assertTrue("$state: Der Rat fehlt, obwohl Platz ist: $rooms", rooms.size >= 4)
            assertTrue("$state: Der Rat bleibt ohne Platz stehen: $rooms", rooms.size < 9)
        }
    }

    @Test fun labelsAtLargestDisplaySize() = bothLabelsAreReadableInFull()

    @Test @Config(qualifiers = "w320dp-h718dp-538dpi") fun labelsAt538Dpi() = bothLabelsAreReadableInFull()

    @Test @Config(qualifiers = "w320dp-h718dp-480dpi") fun labelsAt480Dpi() = bothLabelsAreReadableInFull()

    @Test @Config(qualifiers = "w320dp-h718dp-460dpi") fun labelsAt460Dpi() = bothLabelsAreReadableInFull()

    @Test @Config(qualifiers = "w320dp-h718dp-420dpi") fun labelsAt420Dpi() = bothLabelsAreReadableInFull()

    @Test @Config(qualifiers = "w411dp-h923dp-420dpi") fun labelsAtNormalDisplaySize() = bothLabelsAreReadableInFull()

    @Test fun adviceAtLargestDisplaySize() = adviceStaysUntilItTouchesTheCrosshair()

    @Test @Config(qualifiers = "w320dp-h718dp-538dpi") fun adviceAt538Dpi() = adviceStaysUntilItTouchesTheCrosshair()

    @Test @Config(qualifiers = "w320dp-h718dp-480dpi") fun adviceAt480Dpi() = adviceStaysUntilItTouchesTheCrosshair()

    @Test @Config(qualifiers = "w320dp-h718dp-460dpi") fun adviceAt460Dpi() = adviceStaysUntilItTouchesTheCrosshair()

    @Test @Config(qualifiers = "w320dp-h718dp-420dpi") fun adviceAt420Dpi() = adviceStaysUntilItTouchesTheCrosshair()
}
