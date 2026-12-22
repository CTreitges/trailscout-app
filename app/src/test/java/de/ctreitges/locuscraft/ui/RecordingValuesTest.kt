package de.ctreitges.locuscraft.ui

import android.content.Context
import android.content.res.Configuration
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.guide.NavState
import de.ctreitges.locuscraft.navigation.GuidanceView
import de.ctreitges.locuscraft.navigation.UpcomingTurn
import de.ctreitges.locuscraft.recording.LiveValues
import de.ctreitges.locuscraft.routing.TurnCommand
import de.ctreitges.locuscraft.routing.TurnHint
import de.ctreitges.locuscraft.ui.components.assertFullyReadable
import de.ctreitges.locuscraft.ui.theme.TsDimens
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Aufgeklappte Aufzeichnung: Dauer, Strecke und Tempo stehen bei jeder Schriftgröße samt Einheit in einer Zeile,
 * nebeneinander oder untereinander. Pause und Stopp bleiben dabei antippbar.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h923dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RecordingValuesTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** Von wo aus aufgeklappt wird. */
    private enum class Way { LEFT_PLACE, RUNNING_LINE, WITH_NAVIGATION }

    private var paused = 0
    private var stopped = 0
    private var fontScale by mutableStateOf(1f)
    private var recording by mutableStateOf(recording(1.20, 4.8))
    private var work by mutableStateOf<BarWork?>(null)
    private var navigation by mutableStateOf<NavState?>(null)

    private val guiding = NavState(
        GuidanceView(
            isTrack = false, title = null, line = emptyList(), lineVersion = 0,
            nextTurn = UpcomingTurn(3, TurnHint(10, TurnCommand.LEFT, null, 0), 118.0, "Links abbiegen"),
            remainingM = 2300.0, remainingS = 2100.0, off = false, offsetM = 3.0, rerouting = false, beeline = null,
            finished = false, waitingForFix = false,
        ),
    )

    private fun recording(km: Double, kmh: Double) =
        RecordingUi.Active(LiveValues(Math.round(km / kmh * 3_600_000), km * 1000), paused = false, waitingForGps = false)

    /** Wie auf dem Gerät: Ab Android 14 wächst große Schrift weniger als kleine; `Density(dichte, faktor)` rechnet das nicht. */
    private fun density(scale: Float): Density {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return Density(context.createConfigurationContext(Configuration(context.resources.configuration).apply { fontScale = scale }))
    }

    private fun show() = rule.setContent {
        CompositionLocalProvider(LocalDensity provides density(fontScale)) {
            MapScreen(
                mapView = remember { View(ApplicationProvider.getApplicationContext()) },
                state = MapScreenState(hasMap = true, follow = FollowState.OFF, recording = recording),
                actions = MapScreenActions({}, onPauseResume = { paused++ }, onStop = { stopped++ }),
                insets = PaddingValues(top = 24.dp, bottom = 20.dp),
                work = work,
                navigation = navigation?.let { NavigationUi(it, {}, {}, {}) },
            )
        }
    }

    private val inValues = hasAnyAncestor(hasTestTag(RECORDING_VALUES_TAG))
    private fun button(text: String) = hasText(text) and hasClickAction()

    /** Zeilen eigens prüfen: `assertFullyReadable` hält das geschützte Leerzeichen vor der Einheit für eine erlaubte Trennstelle. */
    private fun valueProblem(text: String): String? {
        val node = rule.onNode(hasText(text) and inValues)
        val results = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        val layout = results.single()
        val lines = (0 until layout.lineCount).map { text.substring(layout.getLineStart(it), layout.getLineEnd(it)) }
        if (lines != listOf(text)) return "„${lines.joinToString(" | ")}“ statt einer Zeile"
        return runCatching { node.assertFullyReadable() }.exceptionOrNull()?.message
    }

    /** Pause und Stopp stehen fest; nur zusammen mit der Navigation rollt alles gemeinsam. */
    private fun buttonProblem(name: String): String? {
        val node = rule.onNode(button(name))
        if (rule.onAllNodes(button(name) and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isNotEmpty()) {
            if (navigation == null) return "$name rollt mit"
            node.performScrollTo()
        }
        val visible = with(rule.density) { node.fetchSemanticsNode().boundsInRoot.height.toDp().value }
        return "$name nur $visible dp zu sehen".takeIf { visible < 63.5f }
    }

    private fun checkWay(way: Way) {
        if (way != Way.LEFT_PLACE) {
            work = BarWork(
                "planner", BarPlace(R.drawable.ic_check, "Links"), BarPlace(R.drawable.ic_check, "Mitte"), BarPlace(R.drawable.ic_check, "Rechts"),
                line = { Text("Planer") }, details = { Text("Inhalt") },
            )
        }
        if (way == Way.WITH_NAVIGATION) navigation = guiding
        show()
        val opener = if (way == Way.LEFT_PLACE) hasText("0:15:00") and hasClickAction() and hasAnyAncestor(hasTestTag(MAP_BAR_TAG)) else hasTestTag(RUNNING_LINE_TAG)
        rule.onNode(opener).performClick()

        val failures = mutableListOf<String>()
        for (scale in listOf(1f, 1.3f, 1.5f, 1.8f, 2f)) for (km in listOf(1.20, 12.34, 112.34)) for (kmh in listOf(4.8, 12.5)) {
            rule.runOnIdle {
                fontScale = scale
                recording = recording(km, kmh)
            }
            val seconds = recording.values.durationMillis / 1000
            val values = listOf(
                "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60),
                "%.2f\u00A0km".format(Locale.GERMANY, km),
                "%.1f\u00A0km/h".format(Locale.GERMANY, kmh),
            )
            val case = "$way ${(scale * 100).toInt()} % ${values.joinToString(" · ")}"
            fun fail(text: String) {
                failures += "$case: $text"
            }
            values.forEach { value -> valueProblem(value)?.let(::fail) }
            val bounds = values.map { rule.onNode(hasText(it) and inValues).getUnclippedBoundsInRoot() }
            val beside = bounds.map { it.top }.distinct().size == 1
            println("MESSWERT Werte $case: ${if (beside) "nebeneinander" else "untereinander"}, Breiten ${bounds.map { (it.right - it.left).value.toInt() }}")
            if (!beside && bounds.zipWithNext().any { (upper, lower) -> lower.top < upper.bottom }) fail("Werte überdecken sich")
            // Bei üblicher Schrift bleiben es drei Spalten.
            if (scale == 1f && km < 100 && kmh < 10 && !beside) fail("untereinander, obwohl Platz ist")

            listOf("Pause", "Stopp").forEach { name -> buttonProblem(name)?.let(::fail) }
            val before = paused
            rule.onNode(button("Pause")).performClick()
            rule.runOnIdle { if (paused != before + 1) fail("Pause wirkt nicht") }
        }
        assertTrue("${failures.size} Fehler:\n" + failures.joinToString("\n"), failures.isEmpty())
        rule.onNode(button("Stopp")).performClick()
        rule.onNode(button("Beenden und speichern") and hasAnyAncestor(isDialog())).performClick()
        rule.runOnIdle { assertEquals(1, stopped) }
    }

    /** Die gemessene Breite entscheidet: ein Hauch zu schmal für den breitesten Wert, und alle drei stehen untereinander. */
    @Test
    fun oneValueTooWideStacksAllThree() {
        var width by mutableStateOf(400.dp)
        rule.setContent { Box(Modifier.width(width)) { RecordingPanel(recording(112.34, 12.5), {}, {}) } }
        val values = listOf("8:59:13", "112,34\u00A0km", "12,5\u00A0km/h")
        fun bounds() = values.map { rule.onNode(hasText(it) and inValues).getUnclippedBoundsInRoot() }
        val widest = bounds().maxOf { it.right - it.left }
        val edges = TsDimens.screenPadding * 2

        rule.runOnIdle { width = edges + widest * 3 + 16.dp }
        values.forEach { assertEquals(null, valueProblem(it)) }
        assertEquals("nebeneinander", 1, bounds().map { it.top }.distinct().size)

        rule.runOnIdle { width = edges + (widest - 2.dp) * 3 }
        values.forEach { assertEquals(null, valueProblem(it)) }
        bounds().zipWithNext { upper, lower -> assertTrue("untereinander: $upper, $lower", lower.top >= upper.bottom) }
    }

    @Test fun valuesStayWholeFromTheLeftPlace() = checkWay(Way.LEFT_PLACE)
    @Test fun valuesStayWholeFromTheRunningLine() = checkWay(Way.RUNNING_LINE)
    @Test fun valuesStayWholeWithNavigation() = checkWay(Way.WITH_NAVIGATION)

    @Test @Config(qualifiers = "w360dp-h800dp") fun narrowPhoneFromTheLeftPlace() = checkWay(Way.LEFT_PLACE)
    @Test @Config(qualifiers = "w360dp-h800dp") fun narrowPhoneFromTheRunningLine() = checkWay(Way.RUNNING_LINE)
    @Test @Config(qualifiers = "w360dp-h800dp") fun narrowPhoneWithNavigation() = checkWay(Way.WITH_NAVIGATION)
}
