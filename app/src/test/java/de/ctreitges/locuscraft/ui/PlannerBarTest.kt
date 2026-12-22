package de.ctreitges.locuscraft.ui

import android.content.Context
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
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
import de.ctreitges.locuscraft.measure.MeasureState
import de.ctreitges.locuscraft.navigation.GuidanceView
import de.ctreitges.locuscraft.navigation.UpcomingTurn
import de.ctreitges.locuscraft.planner.PlanError
import de.ctreitges.locuscraft.planner.PlanState
import de.ctreitges.locuscraft.planner.RoutePlan
import de.ctreitges.locuscraft.points.PointRules
import de.ctreitges.locuscraft.recording.LiveFormat
import de.ctreitges.locuscraft.recording.LiveValues
import de.ctreitges.locuscraft.recording.RecordingProblem
import de.ctreitges.locuscraft.routing.Route
import de.ctreitges.locuscraft.routing.RoutePoint
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.routing.TurnCommand
import de.ctreitges.locuscraft.routing.TurnHint
import de.ctreitges.locuscraft.routing.files.DownloadProgress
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
 * Planen und Ziel in der Leiste (map-screen.md §2.3, §2.5): was in welchem Zustand dasteht, was die Knöpfe tun, wie viel
 * Karte bleibt und dass Aufzeichnung und Navigation bedienbar bleiben. 923 dp Höhe, 52 davon Statusleiste, 20 unten.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h923dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlannerBarTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val called = mutableListOf<String>()
    private val a = GeoPoint(50.3434, 6.9524)
    private val b = GeoPoint(50.352, 6.97)
    private val c = GeoPoint(50.36, 6.98)
    private val route = Route(
        RoutingProfile.HIKING, listOf(a, b),
        listOf(RoutePoint(a.lat, a.lon, 400.0), RoutePoint(50.348, 6.96, 470.0), RoutePoint(b.lat, b.lon, 430.0)),
        lengthM = 1_600, durationS = 1_500, ascentM = 70, hints = emptyList(),
    )
    private val ready = PlannerView(RoutePlan(listOf(a, b)), PlanState.Ready(route, emptyList()), canUndo = true)
    private val empty = PlannerView(RoutePlan(), PlanState.Idle)

    private var view by mutableStateOf<PlannerView?>(ready)
    private var target by mutableStateOf<String?>(null)
    private var measuring by mutableStateOf<MeasureState?>(null)
    private var noStart by mutableStateOf(false)
    private var recording by mutableStateOf<RecordingUi>(RecordingUi.Idle)
    private var navigation by mutableStateOf<NavState?>(null)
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
    private val plannerActions = PlannerActions(
        onProfile = { called += it.name },
        onUseLocation = call("Ab hier"),
        onDeleteSelected = call("Löschen"),
        onDeselect = call("Fertig"),
        onLoadTiles = { called += "Laden $it" },
        onCancelLoad = call("Abbrechen"),
        onSave = call("Speichern"),
        onShare = call("Teilen"),
        onClose = call("Beenden"),
        onNavigate = call("Starten"),
        onUndo = call("Rückgängig"),
        onReverse = call("Umkehren"),
        onBackToStart = call("Zurück zum Start"),
        onSearch = call("Ort suchen"),
        onCoordinates = call("Koordinaten"),
        onSpot = { called += "Stelle ${it.altitudeM.toInt()}" },
    )
    private val targetActions =
        TargetActions(call("Als Start"), call("Route hierher"), call("Schließen"), call("Punkt speichern"), call("Richtung zeigen"))

    @Composable
    private fun Screen() = MapScreen(
        mapView = remember { View(ApplicationProvider.getApplicationContext()) },
        state = MapScreenState(hasMap = true, follow = FollowState.OFF, recording = recording),
        actions = MapScreenActions(
            {}, onRecord = call("Aufzeichnen"), onPauseResume = call("Pause"), onStop = call("Stopp"),
            onMenu = call("Menü"), onQuickPoint = call("Punkt hier"),
        ),
        insets = PaddingValues(top = 52.dp, bottom = 20.dp),
        work = target?.let { targetWork(b, it.ifEmpty { null }, noStart, navigating = navigation != null, targetActions) }
            ?: measuring?.let { measureWork(it, call("Rückgängig"), call("Fertig")) }
            ?: view?.let { plannerWork(it, plannerActions) },
        navigation = navigation?.let { NavigationUi(it, call("Navigation beenden"), {}, {}) },
        onOpenPanel = { closePanel = it },
    )

    private fun show(fontScale: Float = 1f) = rule.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) { Screen() }
    }

    private val inBar = hasClickAction() and hasAnyAncestor(hasTestTag(MAP_BAR_TAG))

    /** Platz der Leiste, gefunden über das, was der Vorleser sagt. */
    private fun place(name: String): SemanticsNodeInteraction = rule.onNode(inBar and (hasText(name) or hasContentDescription(name)))
    private fun button(name: String) = rule.onNode(hasText(name) and hasClickAction() and !hasAnyAncestor(hasTestTag(MAP_BAR_TAG)))
    private fun openWork() = rule.onNodeWithTag(WORK_LINE_TAG).performClick()
    private fun openRunning() = rule.onNodeWithTag(RUNNING_LINE_TAG).performClick()
    private fun assertAbsent(text: String) = rule.onNodeWithText(text, substring = true).assertDoesNotExist()
    private fun bounds(tag: String) = rule.onNodeWithTag(tag).getUnclippedBoundsInRoot()
    private fun mapHeight(): Dp = bounds(MAP_AREA_TAG).let { it.bottom - maxOf(it.top, 52.dp) }

    // --- Höhen ---

    /** Alle Abweichungen eines Tests; gemeldet werden sie zusammen, damit ein CI-Lauf jeden Wert zeigt. */
    private val deviations = mutableListOf<String>()

    /** [exact]: ± 5 %. Sonst zählt nur die Untergrenze: Bricht eine Zeile nicht um, bleibt mehr Karte als gerechnet. */
    private fun checkMap(name: String, spec: Float, exact: Boolean, atLeast: Dp = 0.dp, note: () -> String = { "" }) {
        rule.waitForIdle()
        val map = mapHeight()
        val line = "$name: Soll $spec, Ist ${map.value} dp Karte${note()}"
        println("MESSWERT $line (map-screen.md §2.5)")
        val tooLarge = exact && map.value > spec * 1.05f
        if (tooLarge || map.value < spec * 0.95f || map < atLeast) deviations += line
    }

    /** Der Text, wie er auf dem Bildschirm in Zeilen steht: zeigt, ob und wo er bei großer Schrift umbricht. */
    private fun lines(text: String): List<String> {
        val results = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText(text, substring = true, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        val layout = results.single()
        return List(layout.lineCount) { layout.layoutInput.text.text.substring(layout.getLineStart(it), layout.getLineEnd(it)).trim() }
    }

    private fun coordinateLines() = ", Koordinaten in ${lines("N 50,35200°").size} Zeile(n)"

    /** Pausiert ohne Navigation: Neben dem Wort „Pausiert“ ist für Dauer und Strecke weniger Platz als neben dem roten Punkt. */
    private fun pausedLines() =
        if (recording == running.copy(paused = true) && navigation == null) ", Laufzeile: ${lines("0:12:34").joinToString(" / ")}" else ""

    private fun assertHeights(
        names: String, planner: List<Float>, targets: List<Float>, measures: List<Float>? = null, exact: Boolean, atLeast: Dp = 0.dp,
    ) {
        val states = listOf(
            RecordingUi.Idle to null, running to null, running.copy(paused = true) to null,
            RecordingUi.Idle to guiding, running to guiding, running.copy(paused = true) to guiding,
        )
        val labels = listOf("nichts", "Aufzeichnen", "Pausiert", "Navigieren", "Navigieren+Aufzeichnen", "Navigieren+Pausiert")
        states.forEachIndexed { i, (record, nav) ->
            recording = record
            navigation = nav
            target = null
            measuring = null
            checkMap("Planen $names ${labels[i]}", planner[i], exact, if (i == 0) atLeast else 0.dp) { pausedLines() }
            target = "Nürburg"
            checkMap("Ziel $names ${labels[i]}", targets[i], exact) { coordinateLines() + pausedLines() }
            if (measures != null) {
                target = null
                measuring = MeasureState(listOf(a, b))
                checkMap("Messen $names ${labels[i]}", measures[i], exact) { pausedLines() }
            }
        }
        assertTrue("map-screen.md §2.5, ${deviations.size} Abweichungen:\n" + deviations.joinToString("\n"), deviations.isEmpty())
    }

    @Test
    fun mapStaysLargeInEveryState() {
        show()
        assertHeights("100 %", listOf(715f, 659f, 659f, 588f, 588f, 588f), listOf(706f, 650f, 650f, 579f, 579f, 579f), exact = true, atLeast = 715.dp)
    }

    /** Sollwerte gemessen in CI-Lauf 51060793781. */
    @Test
    fun mapStaysLargeAtDoubleFont() {
        show(fontScale = 2f)
        assertHeights(
            "200 %", listOf(668f, 612f, 577f, 516f, 481f, 481f), listOf(623f, 567f, 532f, 471f, 436f, 436f),
            measures = listOf(703f, 647f, 612f, 551f, 516f, 516f), exact = false,
        )
    }

    /** map-screen.md §2.5: Bricht die Laufzeile um, steht „km“ nie allein in der nächsten Zeile. */
    @Test
    fun numberAndUnitStayInOneLineAtDoubleFont() {
        recording = running.copy(paused = true)
        show(fontScale = 2f)
        val lines = lines("0:12:34")
        println("MESSWERT Pausiert 200 %, Laufzeile: ${lines.joinToString(" / ")}")
        assertTrue("$lines", lines.last().contains("1,20") && lines.last().endsWith("km"))
    }

    @Test
    fun openingDoesNotMoveTheMapAndLeaves240dp() {
        recording = running
        navigation = guiding
        show()
        val before = bounds(MAP_AREA_TAG)
        openWork()
        rule.onNodeWithText("Umkehren").assertExists()
        assertEquals(before, bounds(MAP_AREA_TAG))
        assertTrue(bounds(RUNNING_LINE_TAG).top - before.top >= 240.dp)
        openRunning()
        rule.onNodeWithText("Stopp").assertIsDisplayed()
        assertEquals(before, bounds(MAP_AREA_TAG))
        assertTrue("die Planzeile steht unter dem Aufgeklappten", bounds(WORK_LINE_TAG).top >= rule.onNodeWithText("Stopp").getUnclippedBoundsInRoot().bottom)
        assertEquals(bounds(WORK_LINE_TAG).bottom, bounds(MAP_BAR_TAG).top)
    }

    // --- Planen: jeder Zustand ---

    @Test
    fun emptyPlanOffersTheOwnPlace() {
        view = empty
        show()
        rule.onNodeWithText("Start antippen oder „Ab hier“ für deinen Standort").assertIsDisplayed()
        rule.onNodeWithText("Tippen: Start").assertIsDisplayed()
        place("Rückgängig").assertIsNotEnabled()
        place("Mein Standort als Start").assertHeightIsAtLeast(64.dp).performClick()
        place("Planen beenden").performClick()
        assertEquals(listOf("Ab hier", "Beenden"), called)
        openWork()
        listOf("Speichern", "Teilen", "Umkehren", "Höhenprofil", "Zurück zum Start").forEach { button(it).assertIsNotEnabled() }
    }

    @Test
    fun unknownPlaceReplacesTheHint() {
        view = empty.copy(notice = "Dein Standort ist noch nicht bekannt.")
        show()
        rule.onNodeWithText("Dein Standort ist noch nicht bekannt.").assertIsDisplayed()
        assertAbsent("Start antippen")
    }

    @Test
    fun startNeedsARouteAndTheLineSaysWhy() {
        view = empty.copy(plan = RoutePlan(listOf(a)), canUndo = true)
        show()
        rule.onNodeWithText("Jetzt das Ziel auf der Karte antippen").assertIsDisplayed()
        rule.onNodeWithText("Tippen: Ziel").assertIsDisplayed()
        place("Navigation starten").assertIsNotEnabled()
        view = ready.copy(state = PlanState.Computing)
        rule.onNodeWithText("Route wird berechnet …").assertIsDisplayed()
        place("Navigation starten").assertIsNotEnabled()
        view = ready.copy(state = PlanState.Failed(PlanError.NO_ROUTE))
        rule.onNodeWithText("Keine Route gefunden. Setze", substring = true).assertIsDisplayed()
        place("Navigation starten").assertIsNotEnabled()
        view = ready.copy(plan = RoutePlan(listOf(a, a)), state = PlanState.Failed(PlanError.NO_ROUTE))
        rule.onNodeWithText("Start und Ziel sind dieselbe Stelle.", substring = true).assertIsDisplayed()
        assertAbsent("Keine Route gefunden")
    }

    @Test
    fun finishedRouteStartsWithOneTap() {
        show()
        rule.onNodeWithText("25\u00A0min · 70\u00A0m bergauf", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Tippen: Zwischenpunkt").assertIsDisplayed()
        place("Navigation starten").assertIsEnabled().performClick()
        place("Rückgängig").performClick()
        assertEquals(listOf("Starten", "Rückgängig"), called)
        view = ready.copy(storing = true)
        place("Navigation starten").assertIsNotEnabled()
    }

    /** Die Stelle aus dem Höhenprofil steht als Name in der Ziel-Leiste; gespeichert wird sie mit normalen Leerzeichen. */
    @Test
    fun spotFromTheProfileKeepsNumberAndUnitTogether() {
        val name = ApplicationProvider.getApplicationContext<Context>().getString(R.string.elevation_spot, LiveFormat.distance(1_200.0), 98)
        assertEquals("Höhenprofil: 1,20\u00A0km ab Start · 98\u00A0m hoch", name)
        assertEquals("Höhenprofil: 1,20 km ab Start · 98 m hoch", PointRules.newPoint(50.33, 6.95, name, nowMillis = 42).name)
    }

    @Test
    fun missingDataAreLoadedAndCancelled() {
        view = ready.copy(state = PlanState.NeedTiles(listOf("E5_N50")))
        show()
        rule.onNodeWithText("Offline-Routen fehlen (bis 450\u00A0MB je Gebiet)").assertIsDisplayed()
        place("Offline-Routen laden").performClick()
        openWork()
        rule.onNodeWithText("Für dieses Gebiet fehlen die Offline-Routen:", substring = true).assertIsDisplayed()
        assertAbsent("E5_N50")
        openWork()
        view = view!!.copy(progress = DownloadProgress("E5_N50", 50_000_000, 200_000_000))
        rule.onNodeWithText("geladen (25 %)", substring = true).assertIsDisplayed()
        place("Abbrechen").performClick()
        assertEquals(listOf("Laden [E5_N50]", "Abbrechen"), called)
        view = view!!.copy(progress = null, downloadMessage = "Kein Internet")
        rule.onNodeWithText("Kein Internet").assertIsDisplayed()
        place("Offline-Routen laden").assertIsEnabled()
        view = ready.copy(state = PlanState.NeedTiles(listOf("E5_N50"), broken = true))
        rule.onNodeWithText("Offline-Routen sind kaputt", substring = true).assertIsDisplayed()
    }

    @Test
    fun selectedPointIsMovedDeletedOrKept() {
        view = ready.copy(plan = RoutePlan(listOf(a, c, b), selected = 1))
        show()
        rule.onNodeWithText("Tippen: Zwischenpunkt 1 verschieben").assertIsDisplayed()
        place("Fertig").performClick()
        place("Punkt löschen").performClick()
        assertEquals(listOf("Fertig", "Löschen"), called)
        assertAbsent("Beenden")
    }

    @Test
    fun everythingElseIsInTheOpenedLine() {
        show()
        openWork()
        assertAbsent("Tippen:")
        listOf("Rad", "Speichern", "Teilen", "Ort suchen", "Koordinaten").forEach { button(it).performScrollTo().performClick() }
        assertEquals(listOf("BIKE", "Speichern", "Teilen", "Ort suchen", "Koordinaten"), called)
        called.clear()
        // Was die Route ändert, klappt zu, damit das Ergebnis auf der Karte zu sehen ist.
        listOf("Umkehren", "Zurück zum Start").forEach {
            button(it).performScrollTo().performClick()
            assertAbsent("Ort suchen")
            openWork()
        }
        assertEquals(listOf("Umkehren", "Zurück zum Start"), called)
    }

    @Test
    fun roundTripCannotReturnToTheStartAgain() {
        view = ready.copy(plan = RoutePlan(listOf(a, b, a)))
        show()
        openWork()
        button("Zurück zum Start").assertIsNotEnabled()
        button("Umkehren").assertIsEnabled()
    }

    @Test
    fun elevationProfileOfTheRouteOpensAndShowsASpot() {
        show()
        openWork()
        button("Höhenprofil").performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("m bergab", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag(CHART_TAG).performScrollTo().performClick()
        assertTrue("$called", called.single().startsWith("Stelle 4"))
        button("Höhenprofil ausblenden").performScrollTo().performClick()
        rule.onNodeWithTag(CHART_TAG).assertDoesNotExist()
    }

    @Test
    fun menuPointAndRecordingStayReachable() {
        show()
        openWork()
        listOf("Aufzeichnen", "Menü", "Punkt hier").forEach {
            button(it).assertIsDisplayed().assertHeightIsAtLeast(64.dp).performClick()
            assertAbsent("Umkehren")
            openWork()
        }
        assertEquals(listOf("Aufzeichnen", "Menü", "Punkt hier"), called)
        recording = running
        rule.onNodeWithText("Aufzeichnen").assertDoesNotExist()
        button("Menü").assertIsDisplayed()
    }

    // --- Was läuft ---

    @Test
    fun runningThingsAreOperatedWhilePlanningAndAtATarget() {
        recording = running
        navigation = guiding
        show()
        for (name in listOf(null, "Nürburg")) {
            target = name
            called.clear()
            rule.onNodeWithText("Links abbiegen").assertIsDisplayed()
            rule.onNodeWithText("0:12:34 · 1,20\u00A0km").assertIsDisplayed()
            rule.onNodeWithText("noch 2,3\u00A0km · 35\u00A0min").assertIsDisplayed()
            openRunning()
            rule.onNodeWithText("Pause").performScrollTo().performClick()
            rule.onNodeWithText("Navigation beenden").performScrollTo().assertIsDisplayed()
            rule.onNodeWithText("Ansagen").assertExists()
            rule.onNodeWithText("Stopp").performScrollTo().performClick()
            rule.onNodeWithText("Beenden und speichern").performClick()
            assertEquals(listOf("Pause", "Stopp"), called)
        }
    }

    @Test
    fun atDoubleFontStopAndEndingTheNavigationAreReachable() {
        recording = running.copy(waitingForGps = true, problem = RecordingProblem.STORAGE_LOW)
        navigation = guiding
        show(fontScale = 2f)
        openRunning()
        rule.onNodeWithText("Stopp").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Navigation beenden").performScrollTo().assertIsDisplayed()
        place("Navigation starten").assertIsDisplayed()
    }

    @Test
    fun pausedAndMissingGpsAreNamed() {
        recording = running.copy(paused = true)
        show()
        rule.onNodeWithText("Pausiert").assertIsDisplayed()
        rule.onNodeWithText("0:12:34 · 1,20\u00A0km").assertIsDisplayed()
        navigation = guiding
        rule.onNodeWithText("0:12:34").assertIsDisplayed()
        rule.onNodeWithText("noch 2,3\u00A0km").assertIsDisplayed()
        recording = running.copy(waitingForGps = true)
        rule.onNodeWithText("Warte auf GPS").assertIsDisplayed()
        assertAbsent("1,20\u00A0km")
    }

    @Test
    fun arrivalLeavesOnlyTheRecordingInTheLine() {
        recording = running
        navigation = guiding.copy(view = guiding.view.copy(finished = true))
        show()
        rule.onNodeWithText("Ziel erreicht").assertIsDisplayed()
        rule.onNodeWithText("0:12:34 · 1,20\u00A0km").assertIsDisplayed()
        assertAbsent("noch")
        recording = RecordingUi.Idle
        rule.onNodeWithTag(RUNNING_LINE_TAG).assertDoesNotExist()
    }

    // --- Tippen auf die Karte ---

    @Test
    fun tappingTheMapSetsNoPointWhileSomethingIsOpen() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scope = TestScope()
        val planner = PlannerController(
            context, scope, RoutingData(context, scope, dir = Files.createTempDirectory("tiles").toFile()),
            saveRoute = { _, _, _ -> error("hier wird nichts gespeichert") }, showPlan = { _, _, _ -> }, shareFile = { _, _ -> }, onMessage = {},
        ).apply { open() }
        fun tap(index: Int? = null) = rule.runOnIdle { planner.tapMap(c, index, closePanel) }
        recording = running
        navigation = guiding
        show()
        for (open in listOf(::openRunning, ::openWork)) {
            open()
            tap()
            assertTrue("kein Punkt, solange etwas offen ist", planner.plan.points.isEmpty())
            rule.runOnIdle { assertNull("Tippen klappt zu", closePanel) }
        }
        tap()
        assertEquals(listOf(c), planner.plan.points)
        openRunning()
        tap(index = 0)
        assertNull("auch keine Wahl", planner.plan.selected)
        tap(index = 0)
        assertEquals(0, planner.plan.selected)
    }

    // --- Ziel ---

    @Test
    fun targetNamesThePlaceAndOffersTheRoute() {
        target = "Nürburg"
        show()
        rule.onNodeWithText("Nürburg").assertIsDisplayed()
        rule.onNodeWithText("N 50,35200°", substring = true).assertIsDisplayed()
        assertAbsent("Tippen:")
        place("Als Start").performClick()
        place("Route hierher").performClick()
        rule.onNodeWithContentDescription("Schließen").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        assertEquals(listOf("Als Start", "Route hierher", "Schließen"), called)
        navigation = guiding
        place("Neues Ziel").assertIsDisplayed()
        assertAbsent("Route hierher")
    }

    @Test
    fun moreOffersSavingDirectionAndTheMenu() {
        target = "Nürburg"
        show()
        place("Mehr").performClick()
        listOf("Aufzeichnen", "Menü", "Punkt hier").forEach { button(it).assertIsDisplayed() }
        button("Punkt speichern").performClick()
        assertAbsent("Richtung zeigen")
        place("Mehr").performClick()
        button("Richtung zeigen").performClick()
        place("Mehr").performClick()
        place("Mehr").performClick()
        assertAbsent("Richtung zeigen")
        assertEquals(listOf("Punkt speichern", "Richtung zeigen"), called)
    }

    @Test
    fun missingStartIsExplained() {
        target = ""
        noStart = true
        show()
        rule.onNodeWithText("Es fehlt ein Start: Dein Standort ist noch nicht bekannt.", substring = true).assertIsDisplayed()
        rule.onNodeWithText("N 50,35200°", substring = true).assertIsDisplayed()
    }

    @Test
    fun closingTheTargetReturnsToTheFoldedPlan() {
        show()
        openWork()
        target = "Nürburg"
        assertAbsent("bergauf")
        assertAbsent("Umkehren")
        target = null
        rule.onNodeWithText("bergauf", substring = true).assertIsDisplayed()
        assertAbsent("Umkehren")
    }

    /** Befund K8: „Route planen“ aus dem Menü warf das markierte Ziel weg. */
    @Test
    fun markedTargetGoesIntoThePlan() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scope = TestScope()
        val planner = PlannerController(
            context, scope, RoutingData(context, scope, dir = Files.createTempDirectory("tiles").toFile()),
            saveRoute = { _, _, _ -> error("hier wird nichts gespeichert") }, showPlan = { _, _, _ -> }, shareFile = { _, _ -> }, onMessage = {},
        )
        val coords = CoordinatesController().apply { showFound(b, "Nürburg") }
        assertFalse("ohne Start", routeToTarget(coords, planner, here = null))
        assertEquals("das Ziel bleibt markiert", b, coords.target)
        assertEquals(CoordinateNotice.NO_START, coords.notice)
        assertTrue(routeToTarget(coords, planner, here = a))
        assertEquals(listOf(a, b), planner.plan.points)
        assertTrue(planner.active)
        assertNull(coords.target)
    }

    // --- Drehen und Zurück ---

    @Test
    fun openedLineSurvivesRotatingAndBackFoldsIt() {
        val tester = StateRestorationTester(rule)
        tester.setContent { Screen() }
        openWork()
        tester.emulateSavedInstanceStateRestore()
        button("Menü").assertIsDisplayed()
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithText("Menü").assertDoesNotExist()
        assertEquals("Zurück klappt nur zu", emptyList<String>(), called)
    }
}
