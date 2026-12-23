package de.ctreitges.locuscraft.ui

import android.content.Context
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.guide.NavState
import de.ctreitges.locuscraft.measure.MeasureState
import de.ctreitges.locuscraft.navigation.Beeline
import de.ctreitges.locuscraft.navigation.GuidanceView
import de.ctreitges.locuscraft.navigation.UpcomingTurn
import de.ctreitges.locuscraft.planner.PlanState
import de.ctreitges.locuscraft.planner.RoutePlan
import de.ctreitges.locuscraft.recording.LiveValues
import de.ctreitges.locuscraft.routing.Route
import de.ctreitges.locuscraft.routing.RoutePoint
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.routing.TurnCommand
import de.ctreitges.locuscraft.routing.TurnHint
import de.ctreitges.locuscraft.routing.files.DownloadProgress
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.theme.TrailScoutTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Jedes Wort der Leiste ist ganz zu lesen, mit den Bildpunktdichten echter Handys: Bei 320 und 330 dp und Schrift ab 180 % standen neben
 * „Abbrechen“ nur „Rück / gän“ und „An / dere“. Die Leiste beim Setzen eines Punktes prüft [CrosshairDensityTest].
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w320dp-h718dp-540dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlannerBarLabelsTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val a = GeoPoint(50.3434, 6.9524)
    private val b = GeoPoint(50.352, 6.97)
    private val route = Route(
        RoutingProfile.HIKING, listOf(a, b), listOf(RoutePoint(a.lat, a.lon, 400.0), RoutePoint(b.lat, b.lon, 430.0)),
        lengthM = 1_600, durationS = 1_500, ascentM = 70, hints = emptyList(),
    )
    private val called = mutableListOf<String>()
    private fun call(name: String): () -> Unit = { called += name }
    private val plannerActions = PlannerActions(
        {}, {}, {}, {}, {}, {}, {}, {}, onClose = call("Beenden"),
        onUndo = call("Rückgängig"), onAnotherRound = call("Andere Runde"), onCancelSearch = call("Abbrechen"),
    )
    private val roundActions = RoundActions({}, {}, {}, {}, {}, {}, {}, {}, {})
    private val plan = RoutePlan(listOf(a, b))
    private val ready = PlannerView(plan, PlanState.Ready(route, emptyList()), canUndo = true)
    private val round = ready.copy(anotherRound = true)
    private val noTiles = PlannerView(plan, PlanState.NeedTiles(listOf("E5_N50")), canUndo = true)

    /** Ein Zustand der Leiste und was auf ihren Plätzen steht. */
    private class Case(val name: String, vararg val labels: String, val recording: RecordingUi = RecordingUi.Idle, val work: @Composable () -> BarWork?)

    private fun planning(name: String, view: PlannerView, vararg labels: String) = Case(name, *labels) { plannerWork(view, plannerActions) }

    private val searchingRoute = planning("andere Strecke gesucht", ready.copy(searchingRoute = true), "Rückgängig", "Abbrechen", "Beenden")
    private val searchingRound = planning("andere Runde gesucht", round.copy(searchingRound = true), "Andere Runde", "Abbrechen", "Beenden")
    private val routeReady = planning("Route fertig", ready, "Rückgängig", "Starten", "Beenden")
    private val roundReady = planning("Runde fertig", round, "Andere Runde", "Starten", "Beenden")
    private val cases = listOf(
        searchingRoute, searchingRound, routeReady, roundReady,
        planning("rechnet", ready.copy(state = PlanState.Computing), "Rückgängig", "Starten", "Beenden"),
        planning("leer", PlannerView(RoutePlan(), PlanState.Idle), "Rückgängig", "Ab hier", "Beenden"),
        planning("Punkt gewählt", ready.copy(plan = plan.copy(selected = 1)), "Rückgängig", "Fertig", "Löschen"),
        planning("Daten fehlen", noTiles, "Rückgängig", "Laden", "Beenden"),
        planning("Daten laden", noTiles.copy(progress = DownloadProgress("E5_N50", 50_000_000, 100_000_000)), "Rückgängig", "Abbrechen", "Beenden"),
        Case("Messen leer", "Rückgängig", "Fertig") { measureWork(MeasureState(), {}, {}) },
        Case("Messen", "Rückgängig", "Fertig") { measureWork(MeasureState(listOf(a, b)), {}, {}) },
        Case("Rundtour", "Ändern", "Suchen", "Beenden") { roundWork(RoundView(), roundActions) },
        Case("Rundtour gesucht", "Ändern", "Abbrechen", "Beenden") { roundWork(RoundView(state = RoundState.Searching), roundActions) },
        Case("Ziel", "Als Start", "Route hierher", "Mehr") { targetWork(b, "Hütte", noStart = false, navigating = false, TargetActions()) },
        Case("Karte", "Aufzeichnen", "Menü", "Punkt hier") { null },
        Case("Aufzeichnung", "0:12:34", "Menü", "Punkt hier", recording = RecordingUi.Active(LiveValues(754_000, 1_200.0), paused = false, waitingForGps = false)) { null },
    )

    private var case by mutableStateOf(routeReady)
    private var font by mutableFloatStateOf(1f)
    private var navigation by mutableStateOf<NavState?>(null)
    private var running by mutableStateOf<RecordingUi>(RecordingUi.Idle)
    private val metrics get() = rule.activity.resources.displayMetrics
    private val state get() = "${metrics.densityDpi} dpi, ${(font * 100).roundToInt()} %, ${case.name}"

    private fun show(fontScale: Float = 1f) {
        font = fontScale
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, font)) {
                TrailScoutTheme {
                    MapScreen(
                        mapView = remember { View(ApplicationProvider.getApplicationContext<Context>()) },
                        state = MapScreenState(hasMap = true, follow = FollowState.OFF, recording = if (running is RecordingUi.Active) running else case.recording),
                        actions = MapScreenActions({}, {}, {}, onRecord = {}, onPauseResume = {}, onStop = {}, onMenu = {}, onQuickPoint = {}),
                        insets = PaddingValues(top = 52.dp, bottom = 20.dp),
                        work = case.work(),
                        navigation = navigation?.let { NavigationUi(it, {}, {}, {}) },
                    )
                }
            }
        }
    }

    private fun go(next: Case, fontScale: Float = font) {
        case = next
        font = fontScale
        rule.waitForIdle()
    }

    private val inBar = hasAnyAncestor(hasTestTag(MAP_BAR_TAG))
    private fun button(label: String) = rule.onNode(hasText(label) and hasClickAction() and inBar)
    private fun SemanticsNodeInteraction.box() = fetchSemanticsNode().let { Rect(it.positionInRoot, it.size.toSize()) }
    private fun dp(px: Float) = px / metrics.density
    private fun mapHeight() = dp(rule.onNodeWithTag(MAP_AREA_TAG).box().let { it.bottom - maxOf(it.top, 52 * metrics.density) })

    /** Was von einer Beschriftung zu sehen ist, Zeile für Zeile. */
    private fun lines(label: String): List<String> {
        val results = mutableListOf<TextLayoutResult>()
        rule.onNode(hasText(label) and inBar, useUnmergedTree = true)
            .assertIsDisplayed().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        val layout = results.single()
        return List(layout.lineCount) { label.substring(layout.getLineStart(it), layout.getLineEnd(it)).trim() }
    }

    private fun letters(text: String) = text.filterNot { it.isWhitespace() }

    /** In jedem Zustand und bei jeder Schriftgröße; Zeilenumbrüche mit Trennstrich sind erlaubt, fehlende Buchstaben nicht. */
    private fun everyLabelIsReadableInFull() {
        show()
        val cut = mutableListOf<String>()
        for (scale in listOf(1f, 1.15f, 1.3f, 1.5f, 1.8f, 2f)) for (next in cases) {
            go(next, scale)
            val seen = next.labels.map { lines(it) }
            val boxes = next.labels.map { button(it).box() }
            println("MESSWERT $state: $seen ${boxes.map { "${it.left.toInt()},${it.top.toInt()} ${it.width.toInt()}×${it.height.toInt()}" }} px, Karte ${mapHeight().roundToInt()} dp")
            next.labels.zip(seen).filter { (label, lines) -> letters(lines.joinToString("")) != letters(label) }.forEach { (_, lines) -> cut += "$state: $lines" }
            val overlaps = boxes.indices.any { i -> (0 until i).any { boxes[i].overlaps(boxes[it]) } }
            assertTrue("$state: Knöpfe liegen übereinander oder neben dem Bildschirm: $boxes", !overlaps && boxes.all { it.left >= 0f && it.right <= metrics.widthPixels })
        }
        assertEquals("in der Leiste nicht ganz zu lesen", "", cut.joinToString("\n"))
    }

    @Test fun labelsAtLargestDisplaySize() = everyLabelIsReadableInFull()

    @Test @Config(qualifiers = "w320dp-h718dp-538dpi") fun labelsAt538Dpi() = everyLabelIsReadableInFull()

    @Test @Config(qualifiers = "w320dp-h718dp-480dpi") fun labelsAt480Dpi() = everyLabelIsReadableInFull()

    @Test @Config(qualifiers = "w320dp-h718dp-460dpi") fun labelsAt460Dpi() = everyLabelIsReadableInFull()

    @Test @Config(qualifiers = "w320dp-h718dp-420dpi") fun labelsAt420Dpi() = everyLabelIsReadableInFull()

    @Test @Config(qualifiers = "w330dp-h740dp-540dpi") fun labelsAt330DpAnd540Dpi() = everyLabelIsReadableInFull()

    @Test @Config(qualifiers = "w330dp-h740dp-538dpi") fun labelsAt330DpAnd538Dpi() = everyLabelIsReadableInFull()

    @Test @Config(qualifiers = "w330dp-h740dp-480dpi") fun labelsAt330DpAnd480Dpi() = everyLabelIsReadableInFull()

    @Test @Config(qualifiers = "w330dp-h740dp-460dpi") fun labelsAt330DpAnd460Dpi() = everyLabelIsReadableInFull()

    @Test @Config(qualifiers = "w330dp-h740dp-420dpi") fun labelsAt330DpAnd420Dpi() = everyLabelIsReadableInFull()

    @Test @Config(qualifiers = "w411dp-h923dp-420dpi") fun labelsAtNormalDisplaySize() = everyLabelIsReadableInFull()

    /** Die Suche macht keinen Knopf kleiner als vor und nach ihr, und jeder tut das Seine. */
    @Test
    fun buttonsKeepTheirSizeWhileSearching() {
        show(fontScale = 2f)
        for ((searching, done) in listOf(searchingRoute to routeReady, searchingRound to roundReady)) {
            go(done)
            val before = done.labels.associateWith { button(it).box() }
            go(searching)
            assertEquals("$state: ganz zu lesen", letters(searching.labels[0]), letters(lines(searching.labels[0]).joinToString("")))
            for (label in listOf(searching.labels[0], "Beenden")) {
                val (old, new) = before.getValue(label) to button(label).box()
                assertTrue("$state, „$label“: vorher ${old.size}, jetzt ${new.size}", new.width >= old.width && new.height >= old.height)
            }
            val cancel = button("Abbrechen").box()
            assertTrue("$state: „Abbrechen“ ${cancel.size}", cancel.width >= before.getValue("Starten").width && dp(cancel.height) >= 64f)
        }
        go(searchingRoute)
        listOf("Rückgängig", "Abbrechen", "Beenden").forEach { button(it).performClick() }
        assertEquals(listOf("Rückgängig", "Abbrechen", "Beenden"), called)
    }

    private val recordings = mapOf(
        "Aufzeichnen" to RecordingUi.Active(LiveValues(754_000, 1_200.0), paused = false, waitingForGps = false),
        "lange Aufzeichnung" to RecordingUi.Active(LiveValues(45_296_000, 123_400.0), paused = false, waitingForGps = false),
    )
    private val guiding = NavState(
        GuidanceView(
            isTrack = false, title = null, line = emptyList(), lineVersion = 0,
            nextTurn = UpcomingTurn(3, TurnHint(10, TurnCommand.LEFT, null, 0), 118.0, "Links abbiegen"),
            remainingM = 2300.0, remainingS = 2100.0, off = false, offsetM = 3.0, rerouting = false, beeline = null,
            finished = false, waitingForFix = false,
        ),
    )
    private val ways = mapOf("Navigieren" to guiding, "abseits" to NavState(guiding.view.copy(off = true, offsetM = 60.0, beeline = Beeline(120.0, 40.0))))

    /**
     * Texte über den drei Knöpfen: Wortlaut und wie viele ihrer Bildpunkte in der Höhe zu sehen sind. Was in der Laufzeile keinen Platz mehr
     * hat, legt Compose nicht mehr hin, nennt aber weiter seine alte Lage; darum zählt es hier als 0.
     */
    private fun textsAbove() = listOf(RUNNING_LINE_TAG, WORK_LINE_TAG).map { tag ->
        rule.onAllNodes(hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true).fetchSemanticsNodes().mapNotNull { node ->
            val seen = if (node.layoutInfo.isPlaced) node.boundsInRoot.height else 0f
            node.config.getOrNull(SemanticsProperties.Text)?.let { Triple(it.joinToString(""), seen, node.size.height.toFloat()) }
        }
    }

    /**
     * Am engsten ist es, wenn Navigation und Aufzeichnung mitlaufen: Auch dann stehen die drei Knöpfe ganz da. Auf der Route bleibt Karte
     * übrig, und die Zeilen über den Knöpfen sind ganz da; abseits füllen Abbiege-Karte und Zeilen den Bildschirm auch ohne Suche.
     */
    @Test
    fun searchingWhileNavigatingAndRecordingKeepsButtonsAndMap() {
        show(fontScale = 2f)
        val wrong = mutableListOf<String>()
        for ((way, nav) in ways) for ((ride, record) in recordings) for (next in listOf(routeReady, searchingRoute, searchingRound)) {
            navigation = nav
            running = record
            go(next)
            val boxes = next.labels.map { button(it).box() }
            val map = mapHeight()
            val rows = listOf(RUNNING_LINE_TAG, WORK_LINE_TAG).map { dp(rule.onNodeWithTag(it).box().height).roundToInt() }
            println("MESSWERT $state, $way, $ride: ${boxes.map { "${it.top.toInt()} bis ${it.bottom.toInt()}" }} von ${metrics.heightPixels} px, Zeilen $rows dp, Karte ${map.roundToInt()} dp")
            val texts = textsAbove()
            println("MESSTEXT $state, $way, $ride: $texts")
            if (boxes.any { it.bottom > metrics.heightPixels || dp(it.height) < 64f }) wrong += "$state, $way, $ride: $boxes"
            if (way == "Navigieren" && map < 48f) wrong += "$state, $way, $ride: nur $map dp Karte"
            if (way == "Navigieren" && texts.any { line -> line.isEmpty() || line.any { (_, seen, all) -> seen < all - 1f } }) wrong += "$state, $way, $ride: $texts"
        }
        assertEquals("", wrong.joinToString("\n"))
    }

    /** Wo die Wörter nebeneinander passen, bleibt es bei einer Reihe; bei Schrift 100 % ist die Leiste [height] hoch. */
    private fun placesStayInOneRow(fonts: List<Float>, height: ClosedFloatingPointRange<Float>) {
        show()
        for (scale in fonts) for (next in cases) {
            go(next, scale)
            val centers = next.labels.map { button(it).box().center.y }
            assertTrue("$state: nicht in einer Reihe: $centers", centers.all { abs(it - centers[0]) <= 1f })
            val bar = dp(rule.onNodeWithTag(MAP_BAR_TAG).box().height)
            if (scale == 1f) assertTrue("$state: Höhe der Leiste $bar", bar in height)
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h923dp-420dpi")
    fun oneRowAtNormalDisplaySize() = placesStayInOneRow(listOf(1f, 1.3f, 2f), 79.5f..80.5f)

    /** „Andere Runde“ steht neben „Abbrechen“ schon immer in zwei Zeilen, dann ist die Leiste knapp 83 hoch. */
    @Test
    fun oneRowWithNormalFontOnANarrowScreen() = placesStayInOneRow(listOf(1f, 1.3f), 79.5f..83f)
}
