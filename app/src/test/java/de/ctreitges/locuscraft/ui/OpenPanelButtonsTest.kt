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
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.guide.NavState
import de.ctreitges.locuscraft.measure.MeasureState
import de.ctreitges.locuscraft.navigation.Beeline
import de.ctreitges.locuscraft.navigation.GuidanceView
import de.ctreitges.locuscraft.planner.PlanState
import de.ctreitges.locuscraft.planner.RoutePlan
import de.ctreitges.locuscraft.recording.LiveValues
import de.ctreitges.locuscraft.recording.RecordingProblem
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
 * Abnahme F22: 320 dp breit, Schrift 200 %, abseits vom Track, eine Meldung steht. „Pause“ und „Stopp“ der aufgeklappten Aufzeichnung waren
 * nicht zu sehen, auch nicht durch Rollen, und zugeklappt fehlte „noch 828 m“. In jedem Format, bei jeder Schrift und neben jeder Meldung ist
 * jeder Knopf des aufgeklappten Bereichs und der Leiste ganz zu sehen oder durch Rollen ganz erreichbar, und die Zeile mit der Reststrecke
 * steht ganz da, solange niemand gerollt hat (docs/design/ux-spec.md §4). Auf hohem Bildschirm muss zum Aufklappen nur rollen, wer
 * wirklich zu wenig Platz hat: Die Leiste reicht dann schon bis an die Abbiege-Karte oder an eine Meldung, die nicht weiter weichen kann.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w320dp-h680dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OpenPanelButtonsTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun text(id: Int) = context.getString(id)

    private var fontScale by mutableStateOf(1f)
    private var navigation by mutableStateOf<NavState?>(null)
    private var work by mutableStateOf<(@Composable () -> BarWork)?>(null)
    private var message by mutableStateOf<TsMessage?>(null)

    /** Jeder Fall beginnt frisch: zugeklappt und nicht gerollt. */
    private var round by mutableIntStateOf(0)
    private val called = mutableListOf<String>()

    /** Höhen je Schrift und Knopf. Ein zusammengedrückter Knopf wäre „ganz zu sehen“, aber niedriger als derselbe Knopf in einem anderen Fall. */
    private val heights = mutableMapOf<String, MutableMap<Dp, String>>()
    private val failures = mutableListOf<String>()

    private val recording = RecordingUi.Active(LiveValues(durationMillis = 754_000, distanceM = 1_200.0), paused = false, waitingForGps = false)
    private val lowStorage = recording.copy(waitingForGps = true, problem = RecordingProblem.STORAGE_LOW)
    private var active by mutableStateOf(recording)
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
    private val messages = mapOf(
        "ohne" to null,
        "Ohne Abbiege-Ansagen" to TsMessage(TsMessageKind.INFO, text(R.string.match_no_data)),
        "Standort abgelehnt" to TsMessage(TsMessageKind.INFO, text(R.string.location_denied), text(R.string.location_open_settings)),
    )

    private val plan = RoutePlan(listOf(GeoPoint(50.3434, 6.9524), GeoPoint(50.352, 6.97)))
    private val planner = PlannerView(plan, PlanState.Ready(sampleRoute(plan, 3_000), emptyList()), canUndo = true)
    private val plannerActions = PlannerActions({}, {}, {}, {}, {}, {}, {}, {}, { called += "planner_close" }, onNavigate = { called += "planner_start" })
    private val roundActions = RoundActions({}, {}, {}, {}, { called += "round_search" }, {}, {}, {}, { called += "round_close" })

    /** Ein aufgeklappter Bereich: womit er aufgeht, seine Knöpfe und welche davon etwas auslösen. */
    private inner class Area(
        val name: String,
        val opens: SemanticsMatcher,
        val buttons: List<Int>,
        val effects: Map<Int, String>,
        val work: (@Composable () -> BarWork)? = null,
        /** Beenden mit Rückfrage: Knopf, Antwort und Wirkung. */
        val ends: Triple<Int, Int, String>? = null,
    )

    private val inMessage = hasAnyAncestor(hasTestTag(MAP_MESSAGE_TAG))
    private val inBar = hasAnyAncestor(hasTestTag(MAP_BAR_TAG))
    private val stop = Triple(R.string.recording_stop, R.string.panel_stop_confirm, "stop")
    private val stopNavigation = Triple(R.string.panel_nav_stop, R.string.panel_nav_stop, "navigation_stop")
    private val foot = listOf(R.string.shell_menu, R.string.quick_point)

    private fun areas(nav: NavState?) = buildList {
        val recordingButtons = listOf(R.string.recording_pause, R.string.recording_stop, R.string.view_help)
        val pause = mapOf(R.string.recording_pause to "pause")
        val navigationButtons = listOf(R.string.panel_voice, R.string.panel_nav_stop)
        add(Area("Aufzeichnung", hasText("0:12:34") and hasClickAction() and inBar, recordingButtons + foot, pause, ends = stop))
        if (nav != null) add(Area("Navigation", hasTestTag(REST_LINE_TAG), navigationButtons + R.string.view_help + foot, emptyMap(), ends = stopNavigation))
        val plannerWork = @Composable { plannerWork(planner, plannerActions) }
        add(
            Area(
                "Planer", hasTestTag(WORK_LINE_TAG),
                listOf(
                    R.string.planner_bike, R.string.planner_save, R.string.share, R.string.panel_profile, R.string.rtui_other_route, R.string.panel_reverse,
                    R.string.panel_back_to_start, R.string.coordinates_open, R.string.view_help, R.string.panel_start, R.string.planner_close,
                ) + foot,
                mapOf(R.string.panel_start to "planner_start", R.string.planner_close to "planner_close"), plannerWork,
            ),
        )
        add(
            Area(
                "Laufzeile beim Planen", hasTestTag(RUNNING_LINE_TAG),
                recordingButtons.filter { it != R.string.view_help } + (if (nav == null) emptyList() else navigationButtons) + R.string.planner_close,
                pause, plannerWork, if (nav == null) stop else stopNavigation,
            ),
        )
        add(
            Area(
                "Rundtour", hasTestTag(WORK_LINE_TAG),
                listOf(R.string.planner_hiking, R.string.rtui_north_west, R.string.planner_use_location, R.string.view_help, R.string.rtui_search, R.string.planner_close) + foot,
                mapOf(R.string.rtui_search to "round_search", R.string.planner_close to "round_close"),
                { roundWork(RoundView(startOnMap = true), roundActions) },
            ),
        )
        add(
            Area(
                "Messen", hasTestTag(WORK_LINE_TAG), listOf(R.string.panel_undo, R.string.planner_done) + foot, mapOf(R.string.planner_done to "measure_done"),
                { measureWork(MeasureState(plan.points), {}, { called += "measure_done" }) },
            ),
        )
    }

    private fun showMap() {
        val help = silentHelp()
        rule.show(1f) {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale), LocalHelp provides help) {
                key(round) {
                    MapScreen(
                        mapView = remember { View(context) },
                        state = MapScreenState(hasMap = true, follow = FollowState.OFF, recording = active, message = message),
                        actions = MapScreenActions({}, onPauseResume = { called += "pause" }, onStop = { called += "stop" }),
                        insets = PaddingValues(top = STATUS_BAR, bottom = 24.dp),
                        work = work?.invoke(),
                        navigation = navigation?.let { NavigationUi(it, { called += "navigation_stop" }, {}, {}) },
                    )
                }
            }
        }
    }

    private fun SemanticsNodeInteraction.whole() = with(rule.density) { fetchSemanticsNode().size.height.toDp() }
    private fun SemanticsNodeInteraction.visible() = with(rule.density) { fetchSemanticsNode().boundsInRoot.height.toDp() }
    private fun SemanticsNodeInteraction.notWhole() = visible() < whole() - 0.5.dp || whole() < 47.5.dp

    private fun button(id: Int) =
        rule.onNode(hasText(text(id)) and (hasClickAction() or isToggleable()) and !inMessage and !hasAnyAncestor(isDialog()))

    /** Holt den Knopf heran, wenn er nicht ganz da ist; so findet ihn auch der Vorleser. */
    private fun reach(id: Int, name: String): SemanticsNodeInteraction? {
        val node = button(id)
        val label = text(id)
        if (runCatching { node.fetchSemanticsNode() }.isFailure) {
            failures += "$name: „$label“ fehlt"
            return null
        }
        if (node.notWhole()) runCatching { node.performScrollTo() }
        if (node.notWhole()) {
            failures += "$name: „$label“ nicht erreichbar, nur ${node.visible()} von ${node.whole()}"
            return null
        }
        heights.getOrPut("${name.substringBefore(',')}, „$label“, ${node.fetchSemanticsNode().size.width} breit") { mutableMapOf() }.putIfAbsent(node.whole(), name)
        return node
    }

    /** „noch 828 m“ steht ganz da, auf- und zugeklappt. Nur wenn schon zum Aufklappen gerollt wurde ([rolled], niedriger Bildschirm), holt Rollen sie zurück. */
    private fun checkRestLine(tag: String, name: String, rolled: Boolean = false) {
        val line = rule.onNode(hasText("noch 828", substring = true) and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true)
        if (rolled) runCatching { line.performScrollTo() }
        val first = runCatching { line.firstLine() }.getOrNull()
        if (first?.isWhole != true || line.visible() < line.whole() - 0.5.dp) {
            failures += "$name: „noch 828 m“ nur ${first?.visible} von ${first?.whole} zu sehen"
        }
    }

    /**
     * Höher kann die rollende Leiste nicht werden: Sie beginnt gleich unter der Abbiege-Karte, ohne Navigation unter der Statusleiste. Oder die
     * Meldung direkt über ihr ist schon auf eine Zeile gekürzt und beginnt unter der Statusleiste.
     */
    private fun stripUsesAllSpace(shown: TsMessage?): Boolean {
        val strip = runCatching { rule.onNode(hasScrollAction() and hasAnyDescendant(hasTestTag(MAP_BAR_TAG))).fetchSemanticsNode() }.getOrNull() ?: return false
        val statusBar = with(rule.density) { STATUS_BAR.toPx() }
        val above = if (navigation == null) statusBar else rule.onNode(hasTestTag(TURN_CARD_TAG)).fetchSemanticsNode().boundsInRoot.bottom
        if (strip.boundsInRoot.top <= above + 1f) return true
        if (shown == null) return false
        val line = rule.onNode(hasText(shown.text) and inMessage, useUnmergedTree = true)
        val box = rule.onNode(hasTestTag(MAP_MESSAGE_TAG)).fetchSemanticsNode().boundsInRoot
        val between = with(rule.density) { (strip.boundsInRoot.top - box.bottom).toDp() }
        return line.visible() < line.firstLine().whole * 1.5f && box.top <= statusBar + 1f && between < 9.dp
    }

    private fun checkMessage(shown: TsMessage, name: String) {
        val line = rule.onNode(hasText(shown.text) and inMessage, useUnmergedTree = true).firstLine()
        if (!line.isWhole) failures += "$name: nur ${line.visible} Meldung, eine Zeile braucht ${line.whole}"
        for (label in listOfNotNull(text(R.string.base_message_close), shown.actionLabel)) {
            val node = rule.onNode(hasText(label) and hasClickAction() and inMessage)
            if (node.notWhole()) failures += "$name: „$label“ der Meldung nur ${node.visible()} von ${node.whole()}"
        }
    }

    private fun checkArea(area: Area, name: String) {
        for (id in area.buttons) reach(id, name)
        for ((id, effect) in area.effects) {
            called.clear()
            reach(id, name)?.performClick()
            if (called != listOf(effect)) failures += "$name: „${text(id)}“ wirkt nicht ($called)"
        }
        val (end, answer, effect) = area.ends ?: return
        called.clear()
        reach(end, name)?.performClick() ?: return
        val asked = runCatching { rule.onNode(hasText(text(answer)) and hasClickAction() and hasAnyAncestor(isDialog())).performClick() }.isSuccess
        rule.waitForIdle()
        if (!asked || called != listOf(effect)) failures += "$name: „${text(end)}“ wirkt nicht (Rückfrage $asked, $called)"
    }

    /** Alle Bereiche; mit wenig Speicher nur die mit der Aufzeichnung, dort steht ein Knopf mehr. */
    private fun checkEverything() {
        showMap()
        for (font in listOf(1f, 1.3f, 1.8f, 2f)) for ((said, shown) in messages) for ((way, nav) in ways) for (area in areas(nav)) for (low in listOf(false, true)) {
            if (font in 1.3f..1.8f && said == "Standort abgelehnt" || low && (font != 2f || R.string.recording_pause !in area.buttons)) continue
            val name = "${(font * 100).toInt()} %, Meldung $said, Navigation $way, ${area.name}" + if (low) " mit wenig Speicher" else ""
            rule.runOnIdle {
                fontScale = font
                active = if (low) lowStorage else recording
                navigation = nav
                work = area.work
                message = shown
                round++
            }
            rule.waitForIdle()
            val high = context.resources.configuration.screenHeightDp > 640
            val lineTag = if (area.work == null) REST_LINE_TAG else RUNNING_LINE_TAG
            if (nav != null && !low) checkRestLine(lineTag, "$name, zugeklappt")
            val opener = rule.onNode(area.opens)
            val rolled = opener.notWhole()
            if (rolled && high && !stripUsesAllSpace(shown)) failures += "$name: ohne Rollen nicht aufzuklappen, obwohl über der Leiste Platz ist"
            if (rolled) runCatching { opener.performScrollTo() }
            if (runCatching { opener.performClick() }.isFailure) {
                failures += "$name: lässt sich nicht aufklappen"
                continue
            }
            rule.waitForIdle()
            shown?.let { checkMessage(it, name) }
            if (nav != null && !low) checkRestLine(lineTag, "$name, aufgeklappt", rolled)
            if (low) reach(R.string.rec_action_storage, name)
            checkArea(area, name)
        }
        for ((button, seen) in heights) if (seen.size > 1) failures += "$button: verschieden hoch, also zusammengedrückt: $seen"
        println("MESSWERT Knopfhöhen: " + heights.map { (button, seen) -> "$button ${seen.keys}" }.joinToString("; "))
        assertTrue("${failures.size} Fehler:\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun everyButtonIsReachableOnTheLargestDisplaySize() = checkEverything()
    /** Mit der Dichte des Pixel 9: Erst dort zeigen sich Rundungsfehler. */
    @Test @Config(qualifiers = "w320dp-h718dp-540dpi") fun everyButtonIsReachableWithTheDensityOfThePhone() = checkEverything()
    @Test @Config(qualifiers = "w320dp-h645dp") fun everyButtonIsReachableJustAboveALowScreen() = checkEverything()
    @Test @Config(qualifiers = "w411dp-h450dp") fun everyButtonIsReachableOnASplitScreen() = checkEverything()
    @Test @Config(qualifiers = "w640dp-h360dp-land") fun everyButtonIsReachableInLandscape() = checkEverything()
}

private val STATUS_BAR = 40.dp
