package de.ctreitges.locuscraft.ui

import android.content.Context
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.guide.NavState
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackState
import de.ctreitges.locuscraft.navigation.Beeline
import de.ctreitges.locuscraft.navigation.GuidanceView
import de.ctreitges.locuscraft.recording.LiveValues
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.components.LocalHelp
import de.ctreitges.locuscraft.ui.components.TsMessage
import de.ctreitges.locuscraft.ui.components.TsMessageKind
import de.ctreitges.locuscraft.ui.components.firstLine
import de.ctreitges.locuscraft.ui.components.show
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Nichts ist aufgeklappt, die Zeilen über der Leiste sind aber hoch („Es fehlt ein Start: …“ bei Schrift 200 % rund 540 dp). Kommt eine
 * Meldung dazu, stehen eine Zeile Text und alle ihre Knöpfe trotzdem ganz im Bild, „noch 828 m“ auch, und jeder Platz der Leiste ist da oder
 * durch Rollen erreichbar (docs/design/ux-spec.md §4). Die Leiste schob die Meldung sonst samt „Schließen“ aus dem Bild (TF-FIXES8, K2).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w320dp-h645dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CollapsedBarMessageTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun text(id: Int) = context.getString(id)

    private var fontScale by mutableStateOf(1f)
    private var navigation by mutableStateOf<NavState?>(null)
    private var work by mutableStateOf<(@Composable () -> BarWork)?>(null)
    private var active by mutableStateOf<RecordingUi>(RecordingUi.Idle)
    private var message by mutableStateOf<TsMessage?>(null)

    /** Jeder Fall beginnt frisch und nicht gerollt. */
    private var round by mutableIntStateOf(0)
    private val failures = mutableListOf<String>()

    private val recording = RecordingUi.Active(LiveValues(durationMillis = 754_000, distanceM = 1_200.0), paused = false, waitingForGps = false)
    private val onTrack = NavState(
        GuidanceView(
            isTrack = true, title = "Moselsteig", line = emptyList(), lineVersion = 0, nextTurn = null, remainingM = 828.0, remainingS = null,
            off = false, offsetM = 3.0, rerouting = false, beeline = null, finished = false, waitingForFix = false,
        ),
    )
    private val ways = mapOf(
        "aus" to null,
        "auf dem Track" to onTrack,
        "abseits" to NavState(onTrack.view.copy(off = true, offsetM = 60.0, beeline = Beeline(120.0, 40.0))),
    )
    private val messages = listOf(
        TsMessage(TsMessageKind.INFO, text(R.string.match_no_data)),
        TsMessage(TsMessageKind.INFO, text(R.string.location_denied), text(R.string.location_open_settings)),
    )
    private val place = GeoPoint(50.3434, 6.9524)
    private val saved = FinishedRecording(TrackEntity(id = 2, name = "Ahrtal", startedAtMillis = 10, state = TrackState.SAVED), 4_200.0, 3_600_000)

    private fun target(name: String?, noStart: Boolean): @Composable () -> BarWork =
        { targetWork(place, name, noStart = noStart, navigating = navigation != null, TargetActions()) }

    /** Was in der Leiste steht und ob dazu aufgezeichnet wird. */
    private val works = listOf(
        Triple("Ziel, es fehlt ein Start", target("Nürburg", noStart = true), false),
        Triple("Ziel, es fehlt ein Start, mit Aufzeichnung", target("Nürburg", noStart = true), true),
        Triple("Ziel nur mit Koordinaten, mit Aufzeichnung", target(null, noStart = false), true),
        Triple("Rundtour mit Aufzeichnung", @Composable { roundWork(RoundView(startOnMap = true), RoundActions({}, {}, {}, {}, {}, {}, {}, {}, {})) }, true),
    )

    private val inMessage = hasAnyAncestor(hasTestTag(MAP_MESSAGE_TAG))
    private val inBar = hasAnyAncestor(hasTestTag(MAP_BAR_TAG))

    private fun SemanticsNodeInteraction.whole() = with(rule.density) { fetchSemanticsNode().size.height.toDp() }
    private fun SemanticsNodeInteraction.visible() = with(rule.density) { fetchSemanticsNode().boundsInRoot.height.toDp() }
    private fun SemanticsNodeInteraction.notWhole() = visible() < whole() - 0.5.dp || whole() < 47.5.dp

    private fun checkMessage(name: String, shown: TsMessage) {
        val line = rule.onNode(hasText(shown.text) and inMessage, useUnmergedTree = true).firstLine()
        if (!line.isWhole) failures += "$name: nur ${line.visible} Meldung, eine Zeile braucht ${line.whole}"
        for (label in listOfNotNull(text(R.string.base_message_close), shown.actionLabel)) {
            val button = rule.onNode(hasText(label) and hasClickAction() and inMessage)
            if (button.notWhole()) failures += "$name: „$label“ der Meldung nur ${button.visible()} von ${button.whole()}"
        }
    }

    /** Solange niemand gerollt hat, steht die Zeile mit der Reststrecke ganz da; danach ist jeder Platz der Leiste zu erreichen. */
    private fun checkBar(name: String) {
        if (navigation != null) {
            val rest = rule.onNode(hasText("noch 828", substring = true) and hasAnyAncestor(hasTestTag(RUNNING_LINE_TAG)), useUnmergedTree = true)
            val line = runCatching { rest.firstLine() }.getOrNull()
            if (line?.isWhole != true || rest.visible() < rest.whole() - 0.5.dp) failures += "$name: „noch 828 m“ nur ${line?.visible} von ${line?.whole}"
        }
        val places = rule.onAllNodes(hasClickAction() and inBar)
        for (index in places.fetchSemanticsNodes().indices) {
            if (places[index].notWhole()) runCatching { places[index].performScrollTo() }
            if (places[index].notWhole()) failures += "$name: Platz ${index + 1} der Leiste nicht erreichbar, nur ${places[index].visible()} von ${places[index].whole()}"
        }
    }

    /** [afterStop]: Eben wurde „Stopp“ getippt, die gespeicherte Aufzeichnung steht über den Zeilen. */
    private fun check(fonts: List<Float>, afterStop: Boolean = false, part: (String, TsMessage) -> Unit) {
        val help = silentHelp()
        rule.show(1f) {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale), LocalHelp provides help) {
                key(round) {
                    MapScreen(
                        mapView = remember { View(context) },
                        state = MapScreenState(hasMap = true, follow = FollowState.OFF, recording = active, message = message),
                        actions = MapScreenActions({}),
                        insets = PaddingValues(top = 40.dp, bottom = 24.dp),
                        work = work?.invoke(),
                        navigation = navigation?.let { NavigationUi(it, {}, {}, {}) },
                        finishedPanel = if (afterStop) ({ FinishedRecordingPanel(saved, FinishedRecordingActions({}, {}, {}, {}, {}, {}, {})) }) else null,
                    )
                }
            }
        }
        for (font in fonts) for ((way, nav) in ways) for ((doing, bar, records) in works) for (shown in messages) {
            if (afterStop && records) continue
            rule.runOnIdle {
                fontScale = font
                navigation = nav
                work = bar
                active = if (records) recording else RecordingUi.Idle
                message = shown
                round++
            }
            rule.waitForIdle()
            part("${(font * 100).toInt()} %, Navigation $way, $doing, „${shown.text.take(20)} …“", shown)
        }
        assertTrue("${failures.size} Fehler:\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    private val large = listOf(1.3f, 1.5f, 1.8f, 2f)

    @Test fun theMessageStaysWhole() = check(large, part = ::checkMessage)
    @Test @Config(qualifiers = "w320dp-h718dp-540dpi") fun theMessageStaysWholeWithTheDensityOfThePhone() = check(large, part = ::checkMessage)
    @Test @Config(qualifiers = "w411dp-h923dp-420dpi") fun theMessageStaysWholeOnTheNormalDisplaySize() = check(listOf(2f), part = ::checkMessage)
    @Test fun theMessageStaysWholeAboveAFinishedRecording() = check(large, afterStop = true, part = ::checkMessage)

    @Test fun theBarStaysReachable() = check(listOf(1.8f, 2f)) { name, _ -> checkBar(name) }
    @Test @Config(qualifiers = "w320dp-h718dp-540dpi") fun theBarStaysReachableWithTheDensityOfThePhone() = check(listOf(2f)) { name, _ -> checkBar(name) }
}
