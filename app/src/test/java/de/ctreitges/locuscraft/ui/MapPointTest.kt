package de.ctreitges.locuscraft.ui

import android.content.Context
import android.os.Bundle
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.guide.NavState
import de.ctreitges.locuscraft.navigation.Beeline
import de.ctreitges.locuscraft.navigation.GuidanceView
import de.ctreitges.locuscraft.navigation.UpcomingTurn
import de.ctreitges.locuscraft.recording.LiveValues
import de.ctreitges.locuscraft.routing.TurnCommand
import de.ctreitges.locuscraft.routing.TurnHint
import de.ctreitges.locuscraft.routing.files.RoutingData
import de.ctreitges.locuscraft.track.GeoPoint
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.nio.file.Files

/**
 * „Punkt auf der Karte“ (map-screen.md §2.8): Menü → Fadenkreuz → „Liegt richtig“; dazu, was mit einem markierten Ziel
 * geschieht, bis der Punkt gespeichert bzw. der Start gesetzt ist. 923 dp Höhe, 52 davon Statusleiste, 20 unten.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h923dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MapPointTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val a = GeoPoint(50.3434, 6.9524)
    private val b = GeoPoint(50.352, 6.97)
    private val map = FakePlacingMap(a)

    /** Stellen, mit denen das Punkt-Formular aufging. */
    private val placed = mutableListOf<GeoPoint>()
    private val called = mutableListOf<String>()
    private val mapPoint = MapPointController(map, clock = map::now, onPlace = { placed += it })
    private val coords = CoordinatesController(onMarked = mapPoint::close)
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val scope = TestScope()
    private val routing = RoutingData(context, scope, dir = Files.createTempDirectory("tiles").toFile())
    private val planner = PlannerController(
        context, scope, routing,
        saveRoute = { _, _, _ -> error("hier wird nichts gespeichert") }, showPlan = { _, _, _ -> }, shareFile = { _, _ -> }, onMessage = {},
    )
    private val round = RoundTripController(context, scope, planner, routing, { null }, noHint(), { _, _, _ -> })
    private val route = RouteFromHere(planner, WorkSwitch(planner, round, MeasureController { _, _, _ -> }, mapPoint, coords), noHint())

    private fun routeToFound(here: GeoPoint?, routed: Boolean) {
        var result: Boolean? = null
        routeToPlace(b, "Nürburg", coords, route, here) { result = it }
        assertEquals(routed, result)
    }
    private var recording by mutableStateOf<RecordingUi>(RecordingUi.Idle)
    private var navigation by mutableStateOf<NavState?>(null)
    private var menu by mutableStateOf(false)
    private var font by mutableFloatStateOf(1f)
    private var closePanel: (() -> Unit)? = null

    private val running = RecordingUi.Active(LiveValues(durationMillis = 754_000, distanceM = 1_200.0), paused = false, waitingForGps = false)
    private val guiding = NavState(
        GuidanceView(
            isTrack = false, title = null, line = emptyList(), lineVersion = 0,
            nextTurn = UpcomingTurn(3, TurnHint(10, TurnCommand.LEFT, null, 0), 118.0, "Links abbiegen"),
            remainingM = 2300.0, remainingS = 2100.0, off = false, offsetM = 3.0, rerouting = false, beeline = null,
            finished = false, waitingForFix = false,
        ),
    )

    private fun call(name: String): () -> Unit = { called += name }

    /** Wie in der Activity: Fadenkreuz vor Ziel vor Planer. */
    @Composable
    private fun work(): BarWork? = if (mapPoint.active) {
        mapPointWork(mapPoint, planning = planner.active)
    } else {
        targetWork(
            coords, planner, route, navigating = false, here = { null }, onUsed = {},
            onSavePoint = { point, _ -> placed += point }, onDirection = { _, _ -> },
        )
    }

    private fun show(fontScale: Float = 1f) = rule.setContent {
        remember { font = fontScale }
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, font)) {
            MapScreen(
                mapView = remember { View(ApplicationProvider.getApplicationContext()) },
                state = MapScreenState(hasMap = true, follow = FollowState.OFF, recording = recording),
                actions = MapScreenActions(
                    {}, {}, {}, onRecord = call("Aufzeichnen"), onPauseResume = call("Pause"), onStop = call("Stopp"),
                    onMenu = { menu = true }, onQuickPoint = call("Punkt hier"),
                ),
                insets = PaddingValues(top = 52.dp, bottom = 20.dp),
                work = work(),
                navigation = navigation?.let { NavigationUi(it, call("Navigation beenden"), {}, {}) },
                onOpenPanel = { closePanel = it },
            )
            if (menu) ToolboxContent(emptyMap(), onPick = { entry -> entry.run(menuActions); menu = false }, onClose = { menu = false })
        }
    }

    private val menuActions = MenuActions(
        {}, {}, {}, onPlanRoute = { planFromMenu(coords, planner, here = null, noHint()) }, onRoundTrip = {}, onMeasure = {}, onWeather = {}, onRide = {}, onParking = {}, onMapPoint = mapPoint::open, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {},
    )

    private fun place(name: String) =
        rule.onNode(hasClickAction() and hasAnyAncestor(hasTestTag(MAP_BAR_TAG)) and (hasText(name) or hasContentDescription(name)))
    private fun button(name: String) = rule.onNode(hasText(name) and hasClickAction() and !hasAnyAncestor(hasTestTag(MAP_BAR_TAG)))
    private fun crosshair() = rule.onNodeWithTag(CROSSHAIR_TAG)
    private fun bounds(tag: String) = rule.onNodeWithTag(tag).getUnclippedBoundsInRoot()
    private fun mapHeight(): Dp = bounds(MAP_AREA_TAG).let { it.bottom - maxOf(it.top, 52.dp) }

    private fun assertCrosshairInTheMiddle(state: String) {
        val (cross, map) = bounds(CROSSHAIR_TAG) to bounds(MAP_AREA_TAG)
        assertEquals("$state, waagerecht", (map.left + map.right).value / 2, (cross.left + cross.right).value / 2, 0.6f)
        assertEquals("$state, senkrecht", (map.top + map.bottom).value / 2, (cross.top + cross.bottom).value / 2, 0.6f)
    }

    // --- Weg vom Menü bis zum Formular ---

    @Test
    fun menuEntryShowsTheCrosshairAndPlacesTheMapCentre() {
        show()
        crosshair().assertDoesNotExist()
        place("Menü").performClick()
        rule.onNode(hasText("Punkt auf der Karte") and hasClickAction()).performClick()
        crosshair().assertIsDisplayed()
        rule.onNodeWithText("Zieh den Ort ins Kreuz.").assertIsDisplayed()
        map.drag(GeoPoint(50.123456789, 7.987654321))
        place("Liegt richtig").performClick()
        assertEquals(listOf(GeoPoint(50.123456789, 7.987654321)), placed)
    }

    @Test
    fun endingPlacesNothing() {
        mapPoint.open()
        show()
        place("Abbrechen").performClick()
        crosshair().assertDoesNotExist()
        place("Menü").assertIsDisplayed()
        assertEquals(emptyList<GeoPoint>(), placed)
    }

    @Test
    fun cancelledFormKeepsTheCrosshairSavedFormEndsIt() {
        mapPoint.open()
        show()
        place("Liegt richtig").performClick()
        crosshair().assertIsDisplayed()
        rule.runOnIdle { newPointSaved(placed.single(), mapPoint, coords) }
        crosshair().assertDoesNotExist()
    }

    @Test
    fun withoutAMapPositionNothingHappens() {
        map.at = null
        mapPoint.open()
        mapPoint.place()
        assertEquals(emptyList<GeoPoint>(), placed)
        assertTrue(mapPoint.active)
    }

    @Test
    fun crosshairSurvivesRotating() {
        mapPoint.open()
        val saved = Bundle().also(mapPoint::saveState)
        assertTrue(MapPointController(map) {}.apply { restoreState(saved) }.active)
        assertFalse(MapPointController(map) {}.apply { restoreState(null) }.active)
    }

    // --- Lage und Leiste ---

    @Test
    fun crosshairMarksTheMiddleOfTheMapInEveryState() {
        mapPoint.open()
        show()
        assertCrosshairInTheMiddle("Ruhe")
        rule.onNodeWithTag(WORK_LINE_TAG).performClick()
        rule.onNodeWithText("Punkt setzen: lange auf die Karte tippen.").assertIsDisplayed()
        assertCrosshairInTheMiddle("aufgeklappt")
        recording = running
        navigation = guiding
        rule.waitForIdle()
        assertCrosshairInTheMiddle("Aufzeichnen und Navigieren")
    }

    @Test
    fun mapStaysAsLargeAsSpecified() {
        mapPoint.open()
        show()
        fun check(name: String, spec: Float) {
            rule.waitForIdle()
            println("MESSWERT $name: ${mapHeight()} (map-screen.md §2.5: $spec)")
            assertEquals("$name, map-screen.md §2.5", spec, mapHeight().value, spec * 0.05f)
        }
        check("nichts", 715f)
        recording = running
        check("Aufzeichnen", 659f)
        navigation = guiding
        check("Navigieren + Aufzeichnen", 588f)
        recording = RecordingUi.Idle
        check("Navigieren", 588f)
    }

    /** Sollwerte gemessen in CI-Lauf 51068617242. Wie in [PlannerBarTest] zählt bei 200 % nur die Untergrenze: Ohne Umbruch bleibt mehr Karte. */
    @Test
    fun mapStaysLargeAtDoubleFont() {
        mapPoint.open()
        show(fontScale = 2f)
        val paused = running.copy(paused = true)
        val deviations = mutableListOf<String>()
        fun check(name: String, record: RecordingUi, nav: NavState?, spec: Float) {
            recording = record
            navigation = nav
            rule.waitForIdle()
            val line = "Punkt auf der Karte 200 % $name: Soll $spec, Ist ${mapHeight().value} dp Karte"
            println("MESSWERT $line (map-screen.md §2.5)")
            if (mapHeight().value < spec * 0.95f) deviations += line
        }
        check("nichts", RecordingUi.Idle, null, 703f)
        check("Aufzeichnen", running, null, 647f)
        check("Pausiert", paused, null, 612f)
        check("Navigieren", RecordingUi.Idle, guiding, 551f)
        check("Navigieren+Aufzeichnen", running, guiding, 516f)
        check("Navigieren+Pausiert", paused, guiding, 516f)
        assertTrue("map-screen.md §2.5:\n" + deviations.joinToString("\n"), deviations.isEmpty())
    }

    @Test
    fun pauseAndStopStayReachable() {
        recording = running
        mapPoint.open()
        show()
        rule.onNodeWithTag(RUNNING_LINE_TAG).performClick()
        button("Pause").assertIsDisplayed().performClick()
        button("Stopp").assertIsDisplayed().performClick()
        assertTrue("Pause ausgelöst: $called", "Pause" in called)
        assertTrue("das Fadenkreuz bleibt", mapPoint.active)
        place("Liegt richtig").assertIsDisplayed()
    }

    @Test
    fun menuAndPointHereAreInTheOpenedLine() {
        mapPoint.open()
        show()
        rule.onNodeWithTag(WORK_LINE_TAG).performClick()
        listOf("Aufzeichnen", "Menü").forEach { button(it).assertIsDisplayed() }
        button("Punkt hier").performClick()
        assertEquals(listOf("Punkt hier"), called)
    }

    @Test
    fun everythingIsReachableAtDoubleFont() {
        recording = running
        navigation = guiding
        mapPoint.open()
        show(fontScale = 2f)
        println("MESSWERT 200 %, Navigieren + Aufzeichnen: ${mapHeight()}")
        assertTrue("nur ${mapHeight()} Karte", mapHeight() >= 480.dp * 0.95f)
        crosshair().assertIsDisplayed()
        rule.onNodeWithText("Zieh den Ort ins Kreuz.").assertIsDisplayed()
        rule.onNodeWithTag(RUNNING_LINE_TAG).performClick()
        listOf("Pause", "Stopp", "Navigation beenden").forEach { button(it).performScrollTo().assertIsDisplayed() }
        listOf("Liegt richtig", "Abbrechen").forEach { place(it).assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp) }
        place("Liegt richtig").performClick()
        assertEquals(listOf(a), placed)
    }

    /** Größte Anzeige und größte Schrift: Der Rat, näher heranzugehen, lag mit einem längeren Satz auf dem Fadenkreuz. */
    @Test
    @Config(qualifiers = "w320dp-h718dp")
    fun adviceToZoomInLeavesTheCrosshairFreeOnANarrowScreen() {
        map.level = 13.0
        mapPoint.open()
        show(fontScale = 2f)
        for ((name, record) in listOf("nichts" to RecordingUi.Idle, "Aufzeichnen" to running)) {
            recording = record
            rule.waitForIdle()
            val advice = rule.onNodeWithText(context.getString(R.string.pointplace_closer)).assertIsDisplayed().getUnclippedBoundsInRoot()
            val free = bounds(CROSSHAIR_TAG).top - (advice.bottom + 8.dp)
            println("MESSWERT 320 dp, 200 %, $name: zwischen Rat und Kreuz $free")
            assertTrue("$name: Der Rat verdeckt das Kreuz um ${-free}", free >= 0.dp)
        }
    }

    private val offTrack = NavState(guiding.view.copy(off = true, offsetM = 60.0, beeline = Beeline(120.0, 40.0)))

    /**
     * Alle Zustände bei jeder Schriftgröße, mit den mehrzeiligen Abbiege-Karten und Laufzeilen der echten Schrift. Liefert die Zustände, in
     * denen der Rat zu sehen ist; in keinem davon darf seine Fläche das Kreuz berühren.
     */
    private fun adviceSeen(): List<String> {
        val long = running.copy(values = LiveValues(durationMillis = 45_296_000, distanceM = 123_400.0))
        val records = mapOf("nichts" to RecordingUi.Idle, "Aufzeichnen" to running, "lange Aufzeichnung" to long, "Pausiert" to running.copy(paused = true))
        val ways = mapOf("" to null, "Navigieren" to guiding, "abseits" to offTrack)
        val seen = mutableListOf<String>()
        val covered = mutableListOf<String>()
        map.level = 13.0
        mapPoint.open()
        show()
        for (scale in listOf(1f, 1.3f, 2f)) for ((way, nav) in ways) for ((ride, record) in records) {
            font = scale
            recording = record
            navigation = nav
            rule.waitForIdle()
            val state = "${(scale * 100).toInt()} % $ride $way".trim()
            val advice = rule.onNodeWithText(context.getString(R.string.pointplace_closer))
            if (!advice.isDisplayed()) {
                println("MESSWERT $state: ohne Rat, Karte ${mapHeight()}")
                continue
            }
            seen += state
            // 16 seitlich und 8 unten: So weit reicht die Fläche des Rats über seinen Text hinaus.
            val (text, cross) = advice.getUnclippedBoundsInRoot() to bounds(CROSSHAIR_TAG)
            val (below, beside) = cross.top - (text.bottom + 8.dp) to cross.left - (text.right + 16.dp)
            println("MESSWERT $state: Rat $below über und $beside neben dem Kreuz, Karte ${mapHeight()}")
            if (below < 0.dp && beside < 0.dp) covered += "$state: ${-below}"
        }
        assertEquals("Der Rat verdeckt das Fadenkreuz", emptyList<String>(), covered)
        return seen
    }

    @Test
    @Config(qualifiers = "w320dp-h718dp")
    fun adviceNeverCoversTheCrosshairOnANarrowScreen() {
        val seen = adviceSeen()
        assertTrue("mit Platz ist der Rat da: $seen", seen.containsAll(listOf("100 % nichts", "100 % Aufzeichnen Navigieren", "200 % nichts", "200 % Aufzeichnen")))
    }

    @Test
    fun adviceIsAlwaysThereOnANormalScreen() {
        assertEquals("411 dp: in jedem Zustand", 36, adviceSeen().size)
    }

    /** Quer ist über dem Kreuz nie Platz. Der Rat steht links davon, bis er bei 200 % auch dafür zu breit ist. */
    @Test
    @Config(qualifiers = "w923dp-h411dp-land")
    fun adviceStaysBesideTheCrosshairInLandscape() {
        assertEquals("quer: in jedem Zustand bis 130 %", mapOf("100 %" to 12, "130 %" to 12), adviceSeen().groupingBy { it.substringBefore(" %") + " %" }.eachCount())
    }

    /** Zeilen einer Beschriftung in der Leiste; nichts davon darf fehlen. Ein Trennstrich am Zeilenende zählt nicht als Verlust. */
    private fun barLabel(text: String): List<String> {
        val results = mutableListOf<TextLayoutResult>()
        rule.onNode(hasText(text) and hasAnyAncestor(hasTestTag(MAP_BAR_TAG)), useUnmergedTree = true)
            .assertIsDisplayed().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        val layout = results.single()
        val lines = List(layout.lineCount) { text.substring(layout.getLineStart(it), layout.getLineEnd(it)).trim() }
        println("MESSWERT ${(font * 100).toInt()} %: $lines, abgeschnitten ${layout.didOverflowHeight}, Karte ${mapHeight()}")
        assertFalse("${(font * 100).toInt()} %: „$text“ ist abgeschnitten, zu sehen ist $lines", layout.didOverflowHeight)
        return lines
    }

    /** Kleine Anzeige und große Schrift: „Abbrechen“ brauchte drei Zeilen, gezeigt wurden zwei. */
    @Test
    @Config(qualifiers = "w320dp-h718dp")
    fun bothLabelsAreReadableInFullOnANarrowScreen() {
        mapPoint.open()
        show()
        for (scale in listOf(1f, 1.15f, 1.3f, 1.5f, 1.8f, 2f)) {
            font = scale
            rule.waitForIdle()
            assertEquals("höchstens einmal getrennt", "Abbrechen", barLabel("Abbrechen").also { assertTrue("$it", it.size <= 2) }.joinToString(""))
            assertEquals("nur zwischen den Wörtern getrennt", "Liegt richtig", barLabel("Liegt richtig").joinToString(" "))
        }
    }

    // --- Tippen auf die Karte ---

    /** Befund K12: Langes Tippen öffnete auch beim Planen das Punkt-Formular. */
    @Test
    fun longPressSetsNoPointWhilePlanning() {
        planner.open()
        mapPoint.longPress(b, planning = planner.active)
        assertFalse("beim Planen kein Kreuz", mapPoint.active)
        assertEquals("die Karte bleibt stehen", a, map.at)
        assertEquals(emptyList<GeoPoint>(), placed)
    }

    @Test
    fun tappingUnderTheCrosshairLeavesThePlanAlone() {
        planner.open()
        assertFalse("ohne Fadenkreuz gehört das Tippen dem Planer", mapPoint.tapMap(null))
        mapPoint.open()
        show()
        rule.onNodeWithTag(WORK_LINE_TAG).performClick()
        rule.onNodeWithText("Punkt setzen: lange auf die Karte tippen.").assertDoesNotExist()
        rule.runOnIdle { assertTrue(mapPoint.tapMap(closePanel)) }
        rule.runOnIdle { assertNull("Tippen klappt zu", closePanel) }
        assertTrue(planner.plan.points.isEmpty())
        place("Abbrechen").performClick()
        assertTrue("der Planer ist unverändert da", planner.active)
    }

    // --- Markiertes Ziel ---

    /** TF-PANELS2, Review 1: Das Ziel war schon vor dem Formular weg, ein Abbruch verlor es. */
    @Test
    fun savingTheTargetClearsItOnlyAfterwards() {
        coords.showFound(b, "Nürburg")
        show()
        place("Mehr").performClick()
        button("Punkt speichern").performClick()
        assertEquals(listOf(b), placed)
        assertEquals("Formular offen oder abgebrochen: Ziel bleibt", b, coords.target)
        rule.runOnIdle { newPointSaved(a, mapPoint, coords) }
        assertEquals("ein anderer Punkt lässt das Ziel stehen", b, coords.target)
        rule.runOnIdle { newPointSaved(b, mapPoint, coords) }
        assertNull("gespeichert: Ziel ist erledigt", coords.target)
    }

    /** TF-PANELS2, Review 1: Ohne Standort öffnete „Route planen“ den Planer nicht, solange ein Ziel markiert war. */
    @Test
    fun planningWithoutALocationKeepsTheTargetUntilTheStartIsSet() {
        coords.showFound(b, "Nürburg")
        show()
        rule.runOnIdle { planFromMenu(coords, planner, here = null, noHint()) }
        rule.runOnIdle { settleHeldTarget(coords, planner) }
        assertTrue("der Planer ist offen", planner.active)
        assertNull("die Leiste gehört dem Planer", coords.target)
        assertEquals("das Ziel bleibt auf der Karte", b, coords.marked)
        planner.tapMap(a, null, null)
        settleHeldTarget(coords, planner)
        assertEquals("Start gesetzt: das Ziel kommt dazu", listOf(a, b), planner.plan.points)
        assertNull(coords.marked)
    }

    @Test
    fun endingThePlannerWithoutAStartBringsTheTargetBack() {
        coords.showFound(b, "Nürburg")
        planFromMenu(coords, planner, here = null, noHint())
        val restored = CoordinatesController().apply { restoreState(Bundle().also(coords::saveState)) }
        assertEquals("übersteht das Drehen", b, restored.marked)
        planner.requestClose()
        settleHeldTarget(restored, planner)
        assertEquals(b, restored.target)
        assertEquals("Nürburg", restored.label)
    }

    @Test
    fun aRouteToAnotherPlaceReplacesTheHeldTarget() {
        coords.showFound(b, "Nürburg")
        planFromMenu(coords, planner, here = null, noHint())
        val other = GeoPoint(50.4, 7.0)
        coords.showFound(other, "Adenau")
        assertTrue(routeToTarget(coords, planner, here = a))
        settleHeldTarget(coords, planner)
        assertEquals(listOf(a, other), planner.plan.points)
        assertNull(coords.marked)
    }

    // --- Neue Arbeit bei offenem Fadenkreuz (Review 1 und 2) ---

    /** Der Planer ging unter dem Fadenkreuz auf: Leiste „Liegt richtig“, Tippen auf die Karte ohne Wirkung. */
    @Test
    fun routeToAFoundPlaceEndsTheCrosshair() {
        mapPoint.open()
        show()
        rule.runOnIdle { routeToFound(here = a, routed = true) }
        crosshair().assertDoesNotExist()
        assertEquals(listOf(a, b), planner.plan.points)
        assertFalse("Tippen gehört wieder dem Planer", mapPoint.tapMap(null))
    }

    @Test
    fun aNewlyMarkedPlaceEndsTheCrosshairAndShowsItsBar() {
        mapPoint.open()
        show()
        rule.runOnIdle { routeToFound(here = null, routed = false) }
        crosshair().assertDoesNotExist()
        rule.onNodeWithText("Nürburg").assertIsDisplayed()
        rule.runOnIdle { mapPoint.open(); coords.edit("50.3 6.9"); coords.submit() }
        crosshair().assertDoesNotExist()
        place("Als Start").assertIsDisplayed()
    }

    @Test
    fun aTargetMarkedBeforeStaysUnderTheCrosshair() {
        coords.showFound(b, "Nürburg")
        mapPoint.open()
        show()
        crosshair().assertIsDisplayed()
        place("Abbrechen").performClick()
        rule.onNodeWithText("Nürburg").assertIsDisplayed()
    }

    // --- Wartendes Ziel (Review 3 und 4) ---

    private fun holdTargetAndTapStart() {
        coords.showFound(b, "Nürburg")
        planFromMenu(coords, planner, here = null, noHint())
        settleHeldTarget(coords, planner)
        planner.tap(a)
        settleHeldTarget(coords, planner)
        assertEquals(listOf(a, b), planner.plan.points)
    }

    /** Start falsch getippt, „Rückgängig“: Vorher war der Plan nach dem zweiten Mal leer und das Ziel verloren. */
    @Test
    fun undoingTheStartKeepsTheTargetWaiting() {
        holdTargetAndTapStart()
        planner.undo()
        settleHeldTarget(coords, planner)
        assertTrue("Start und Ziel sind ein Schritt", planner.plan.points.isEmpty())
        assertEquals("das Ziel steht wieder auf der Karte", b, coords.marked)
        val start = GeoPoint(50.33, 6.94)
        planner.tap(start)
        settleHeldTarget(coords, planner)
        assertEquals("der nächste Start bekommt das Ziel", listOf(start, b), planner.plan.points)
    }

    @Test
    fun endingThePlannerAfterUndoingTheStartMarksTheTargetAgain() {
        holdTargetAndTapStart()
        planner.undo()
        settleHeldTarget(coords, planner)
        planner.requestClose()
        settleHeldTarget(coords, planner)
        assertEquals(b, coords.target)
        assertEquals("Nürburg", coords.label)
    }

    @Test
    fun aDestinationTakenOverDoesNotComeBack() {
        holdTargetAndTapStart()
        planner.select(1)
        planner.deleteSelected()
        settleHeldTarget(coords, planner)
        assertEquals("gelöschtes Ziel bleibt gelöscht", listOf(a), planner.plan.points)
        planner.close()
        settleHeldTarget(coords, planner)
        assertNull("der Plan ist verworfen, das Ziel auch", coords.marked)
    }

    @Test
    fun theCompassPointsToTheWaitingTargetByName() {
        coords.showFound(b, "Nürburg")
        planFromMenu(coords, planner, here = null, noHint())
        assertEquals("Nürburg", coords.markedLabel)
        coords.showFound(a, "Adenau")
        assertEquals("ein neues Ziel geht vor", "Adenau", coords.markedLabel)
    }
}
