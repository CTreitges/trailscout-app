package de.ctreitges.locuscraft.ui

import android.content.Context
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.recording.LiveValues
import de.ctreitges.locuscraft.ui.components.TsMessage
import de.ctreitges.locuscraft.ui.components.TsMessageKind
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.components.show
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Eine Meldung kommt und geht, während ein Bereich aufgeklappt ist. Wird es eng, rollt mit ihr die ganze Leiste, ohne sie wieder nur der Bereich
 * (Abnahme F22). Dabei springt nichts, die Rollstelle und eine offene Rückfrage bleiben. Geprüft wird bei jeder Höhe, die über der Leiste schon
 * belegt sein kann; hier belegt sie die Statusleiste statt der Abbiege-Karte.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w320dp-h680dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OpenPanelSwitchTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun text(id: Int) = context.getString(id)

    private var covered by mutableStateOf(40.dp)
    private var message by mutableStateOf<TsMessage?>(null)
    private val hint = TsMessage(TsMessageKind.INFO, text(R.string.match_no_data))
    private val longer = TsMessage(TsMessageKind.INFO, List(6) { "Kurz" }.joinToString("\n"))

    /** Mit ihren Knöpfen höher als der kleinste Bereich: Zeilen und Leiste sind dann kurz höher als der Platz neben ihr. */
    private val withAction = TsMessage(TsMessageKind.INFO, text(R.string.location_denied), text(R.string.location_open_settings))
    private var stopped = 0

    /** Oberkante des aufgeklappten Inhalts jetzt und nach jeder fertigen Anordnung seit der letzten Änderung. */
    private var top = 0f
    private val tops = mutableSetOf<Float>()

    private fun showMap(work: BarWork?, recording: RecordingUi, fontScale: Float = 2f) = rule.show(fontScale) {
        MapScreen(
            mapView = remember { View(context) },
            state = MapScreenState(hasMap = true, follow = FollowState.OFF, recording = recording, message = message),
            actions = MapScreenActions({}, onStop = { stopped++ }),
            insets = PaddingValues(top = covered, bottom = 24.dp),
            work = work,
        )
    }

    private val inMessage = hasAnyAncestor(hasTestTag(MAP_MESSAGE_TAG))
    private fun stripRolls() = rule.onAllNodes(hasTestTag(MAP_BAR_TAG) and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isNotEmpty()

    /** So weit ist gerollt, was gerade rollt: der Bereich oder die ganze Leiste. */
    private fun scrolled() =
        rule.onNode(hasScrollAction() and !inMessage).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

    private fun change(to: TsMessage?) {
        rule.runOnIdle { tops.clear(); message = to }
        rule.waitForIdle()
    }

    /** Kommt die Meldung, gibt es nur die neue Stelle. Geht sie, steht danach alles wie vorher, dazwischen höchstens noch die alte Stelle. */
    private fun checkComingAndGoing(name: String, coming: TsMessage) {
        val alone = top
        val place = scrolled()
        change(coming)
        val beside = top
        assertEquals("$name, Sprung, als die Meldung kam", emptySet<Float>(), tops - beside)
        assertEquals("$name, Rollstelle neben der Meldung", place, scrolled())
        change(null)
        assertEquals("$name, nach der Meldung", alone, top)
        assertEquals("$name, Sprung, als die Meldung ging", emptySet<Float>(), tops - beside - alone)
        assertEquals("$name, Rollstelle danach", place, scrolled())
    }

    private fun reach(label: String, name: String) {
        val node = rule.onNode(hasText(label) and hasClickAction() and !inMessage)
        fun missing() = node.fetchSemanticsNode().let { it.size.height - it.boundsInRoot.height }
        if (missing() > 0.5f) runCatching { node.performScrollTo() }
        assertTrue("$name: „$label“ nicht erreichbar, es fehlen ${missing()} Bildpunkte", missing() <= 0.5f)
    }

    @Test fun nothingJumpsAndThePlaceStays() = checkPlace()
    @Test @Config(qualifiers = "w320dp-h718dp-540dpi") fun nothingJumpsAndThePlaceStaysWithTheDensityOfThePhone() = checkPlace()

    private val longWork = sampleWork("Planer").let { sample ->
        BarWork(sample.id, sample.left, sample.middle, sample.right, line = sample.line, details = {
            Spacer(Modifier.onGloballyPositioned { top = it.positionInRoot().y; tops += top }.fillMaxWidth().height(400.dp))
            TsSecondaryButton("Mitten im Bereich", {}, Modifier.fillMaxWidth())
            Spacer(Modifier.height(700.dp))
        })
    }

    /** Wird nur die Meldung höher, bleibt der kleinste Platz neben ihr gleich; der Bereich rückt trotzdem sofort. */
    @Test
    @Config(qualifiers = "w411dp-h914dp")
    fun aLongerMessageMovesTheAreaAtOnce() {
        showMap(longWork, RecordingUi.Idle, fontScale = 1f)
        rule.onNode(hasTestTag(WORK_LINE_TAG)).performClick()
        val oneLine = TsMessage(TsMessageKind.INFO, "Kurz")
        change(oneLine)
        val short = top
        change(longer)
        assertTrue("Der Bereich macht der längeren Meldung keinen Platz: $short, $top", top > short + 1)
        assertEquals("Sprung, als die Meldung länger wurde", setOf(top), tops)
        change(oneLine)
        assertEquals("Sprung, als sie wieder kürzer wurde", setOf(short), tops)
    }

    private fun checkPlace() {
        showMap(longWork, RecordingUi.Idle)
        val switches = mutableListOf<Boolean>()
        for (height in 40..360 step 40) {
            val name = "$height dp belegt"
            rule.runOnIdle { covered = height.dp }
            rule.onNode(hasTestTag(WORK_LINE_TAG)).performClick()
            rule.waitForIdle()
            val alone = stripRolls()
            for (coming in listOf(hint, withAction)) checkComingAndGoing("$name, „${coming.text}“", coming)
            reach("Mitten im Bereich", name)
            assertTrue("$name: nicht gerollt", scrolled() > 0f)
            for (coming in listOf(hint, withAction)) checkComingAndGoing("$name, gerollt, „${coming.text}“", coming)

            change(hint)
            switches += stripRolls() != alone
            for (label in listOf("Mitten im Bereich", text(R.string.shell_menu), text(R.string.quick_point))) reach(label, "$name, neben der Meldung")
            change(null)
            val line = rule.onNode(hasTestTag(WORK_LINE_TAG))
            runCatching { line.performScrollTo() }
            line.performClick()
            rule.waitForIdle()
        }
        assertTrue("Mit der Meldung schaltet nichts um: $switches", true in switches && false in switches)
    }

    @Test
    fun theQuestionStays() {
        showMap(null, RecordingUi.Active(LiveValues(durationMillis = 754_000, distanceM = 1_200.0), paused = false, waitingForGps = false))
        rule.onNode(hasText("0:12:34") and hasClickAction()).performClick()
        rule.waitForIdle()
        val stop = text(R.string.recording_stop)
        val answer = rule.onNode(hasText(text(R.string.panel_stop_confirm)) and hasClickAction() and hasAnyAncestor(isDialog()))
        val switches = mutableListOf<Boolean>()
        for (height in 40..320 step 40) {
            rule.runOnIdle { covered = height.dp }
            reach(stop, "$height dp belegt")
            val alone = stripRolls()
            rule.onNode(hasText(stop) and hasClickAction()).performClick()
            change(hint)
            answer.assertExists("$height dp belegt: Rückfrage weg, als die Meldung kam")
            switches += stripRolls() != alone
            change(null)
            answer.assertExists("$height dp belegt: Rückfrage weg, als die Meldung ging")
            rule.onNode(hasText(text(R.string.save_continue)) and hasAnyAncestor(isDialog())).performClick()
            change(hint)
            reach(stop, "$height dp belegt, neben der Meldung")
            change(null)
        }
        assertTrue("Mit der Meldung schaltet nichts um: $switches", true in switches)
        reach(stop, "am Ende")
        rule.onNode(hasText(stop) and hasClickAction()).performClick()
        answer.performClick()
        rule.waitForIdle()
        assertEquals("Stopp wirkt", 1, stopped)
    }
}
