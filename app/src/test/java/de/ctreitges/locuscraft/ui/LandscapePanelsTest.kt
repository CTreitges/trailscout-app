package de.ctreitges.locuscraft.ui

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.guide.NavState
import de.ctreitges.locuscraft.navigation.Beeline
import de.ctreitges.locuscraft.navigation.GuidanceView
import de.ctreitges.locuscraft.navigation.UpcomingTurn
import de.ctreitges.locuscraft.recording.LiveValues
import de.ctreitges.locuscraft.recording.RecordingProblem
import de.ctreitges.locuscraft.routing.TurnCommand
import de.ctreitges.locuscraft.routing.TurnHint
import de.ctreitges.locuscraft.ui.components.TsMessage
import de.ctreitges.locuscraft.ui.components.TsMessageKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Handy quer (923 × 411 dp): Die ganze Leiste rollt, „Stopp“ und „Navigation beenden“ sind bei jeder Schriftgröße in
 * voller Höhe erreichbar und wirken, und eine Meldung ist in jedem Zustand lesbar (map-screen.md §2.7).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w923dp-h411dp-land")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LandscapePanelsTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var stopped = 0
    private var navigationStopped = 0
    private var menu = 0
    private var undone = 0
    private var fontScale by mutableStateOf(1f)
    private var state by mutableStateOf(MapScreenState(hasMap = true, follow = FollowState.OFF))
    private var navigation by mutableStateOf<NavState?>(null)
    private var work by mutableStateOf<BarWork?>(null)

    private val recording = RecordingUi.Active(LiveValues(durationMillis = 754_000, distanceM = 1_200.0), paused = false, waitingForGps = false)
    private val lowStorage = recording.copy(waitingForGps = true, problem = RecordingProblem.STORAGE_LOW)
    private val guiding = NavState(
        GuidanceView(
            isTrack = false, title = null, line = emptyList(), lineVersion = 0,
            nextTurn = UpcomingTurn(3, TurnHint(10, TurnCommand.LEFT, null, 0), 118.0, "Links abbiegen"),
            remainingM = 2300.0, remainingS = 2100.0, off = false, offsetM = 3.0, rerouting = false, beeline = null,
            finished = false, waitingForFix = false,
        ),
    )

    private fun show(font: Float) {
        fontScale = font
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                MapScreen(
                    mapView = remember { View(ApplicationProvider.getApplicationContext()) },
                    state = state,
                    actions = MapScreenActions({}, onMessageAction = { undone++ }, onStop = { stopped++ }, onMenu = { menu++ }),
                    insets = PaddingValues(top = 24.dp, bottom = 20.dp),
                    work = work,
                    navigation = navigation?.let { NavigationUi(it, { navigationStopped++ }, {}, {}) },
                )
            }
        }
    }

    /** Rollt den Knopf ins Bild, soweit etwas rollt, und misst, wie viel davon im Fenster zu sehen ist. */
    private fun assertReachable(node: SemanticsMatcher, name: String, minHeight: Float) {
        val rolls = rule.onAllNodes(node and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isNotEmpty()
        if (rolls) rule.onNode(node).performScrollTo()
        fun visible() = with(rule.density) { rule.onNode(node).fetchSemanticsNode().boundsInRoot.height.toDp() }
        // performScrollTo rollt nur den innersten Bereich; liegt einer im anderen, wischt der Nutzer einfach weiter.
        repeat(12) {
            if (visible().value < minHeight - 0.5f) {
                rule.onRoot().performTouchInput { swipe(Offset(centerX, height - 30f), Offset(centerX, height - 110f), 400) }
            }
        }
        val visible = visible()
        println("MESSWERT quer ${(fontScale * 100).toInt()} % $name: $visible")
        assertTrue("$name: nur $visible sichtbar", visible.value >= minHeight - 0.5f)
    }

    private fun button(text: String) = hasText(text) and hasClickAction()
    private fun tap(node: SemanticsMatcher) {
        if (rule.onAllNodes(node and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isNotEmpty()) rule.onNode(node).performScrollTo()
        rule.onNode(node).performClick()
    }

    private fun checkStop(font: Float, active: RecordingUi.Active, guided: Boolean) {
        state = state.copy(recording = active)
        navigation = guiding.takeIf { guided }
        show(font)
        tap(hasText("0:12:34") and hasClickAction() and hasAnyAncestor(hasTestTag(MAP_BAR_TAG)))
        assertReachable(button("Stopp"), "Stopp", 64f)
        assertReachable(button("Pause"), "Pause", 64f)
        tap(button("Stopp"))
        rule.onNode(button("Beenden und speichern") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(1, stopped)
    }

    private fun checkNavigationStop(font: Float, active: RecordingUi) {
        state = state.copy(recording = active)
        navigation = guiding
        show(font)
        if (rule.onAllNodes(hasTestTag(REST_LINE_TAG) and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isNotEmpty()) {
            rule.onNodeWithTag(REST_LINE_TAG).performScrollTo()
        }
        rule.onNodeWithTag(REST_LINE_TAG, useUnmergedTree = true).performClick()
        assertReachable(button("Navigation beenden"), "Navigation beenden", 48f)
        tap(button("Navigation beenden"))
        rule.onNode(button("Navigation beenden") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(1, navigationStopped)
    }

    @Test fun stopWhileNavigatingAt100() = checkStop(1f, recording, guided = true)
    @Test fun stopWhileNavigatingAt150() = checkStop(1.5f, recording, guided = true)
    @Test fun stopWhileNavigatingAt200() = checkStop(2f, recording, guided = true)
    @Test fun stopAt150() = checkStop(1.5f, recording, guided = false)
    @Test fun stopAt200() = checkStop(2f, recording, guided = false)
    @Test fun stopWithLowStorageAt100() = checkStop(1f, lowStorage, guided = true)
    @Test fun stopWithLowStorageAt150() = checkStop(1.5f, lowStorage, guided = true)
    @Test fun stopWithLowStorageAt200() = checkStop(2f, lowStorage, guided = true)

    /** Drei lange Werte, im geteilten Bildschirm (480 dp) untereinander: Knöpfe und Zuklappen bleiben erreichbar. */
    private fun checkLongValues(guided: Boolean, stacked: Boolean) {
        state = state.copy(recording = recording.copy(values = LiveValues(durationMillis = 84_255_000, distanceM = 112_340.0)))
        navigation = guiding.takeIf { guided }
        show(2f)
        val place = hasText("23:24:15") and hasClickAction() and hasAnyAncestor(hasTestTag(MAP_BAR_TAG))
        val inValues = hasAnyAncestor(hasTestTag(RECORDING_VALUES_TAG))
        tap(place)
        listOf("23:24:15", "112,34\u00A0km", "4,8\u00A0km/h").forEach { assertReachable(hasText(it) and inValues, it, 24f) }
        val height = with(rule.density) { rule.onNodeWithTag(RECORDING_VALUES_TAG).fetchSemanticsNode().size.height.toDp() }
        println("MESSWERT quer 200 % lange Werte: zusammen $height hoch")
        if (stacked) assertTrue("Werte nebeneinander ($height hoch)", height > 150.dp)
        assertReachable(button("Pause"), "Pause", 64f)
        assertReachable(button("Stopp"), "Stopp", 64f)
        assertReachable(place, "Zuklappen", 64f)
        tap(place)
        rule.onNodeWithTag(RECORDING_VALUES_TAG).assertDoesNotExist()
        tap(place)
        tap(button("Stopp"))
        rule.onNode(button("Beenden und speichern") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(1, stopped)
    }

    @Test fun longValuesAt200() = checkLongValues(guided = false, stacked = false)
    @Test fun longValuesWhileNavigatingAt200() = checkLongValues(guided = true, stacked = false)
    @Test @Config(qualifiers = "w480dp-h411dp-land") fun stackedValuesAt200() = checkLongValues(guided = false, stacked = true)
    @Test @Config(qualifiers = "w480dp-h411dp-land") fun stackedValuesWhileNavigatingAt200() = checkLongValues(guided = true, stacked = true)

    @Test fun endNavigationAt100() = checkNavigationStop(1f, recording)
    @Test fun endNavigationAt150() = checkNavigationStop(1.5f, recording)
    @Test fun endNavigationAt200() = checkNavigationStop(2f, recording)
    @Test fun endNavigationWithLowStorageAt100() = checkNavigationStop(1f, lowStorage)
    @Test fun endNavigationWithLowStorageAt150() = checkNavigationStop(1.5f, lowStorage)
    @Test fun endNavigationWithLowStorageAt200() = checkNavigationStop(2f, lowStorage)

    @Test
    fun stopAndMenuStayReachableWhilePlanningAt200() {
        state = state.copy(recording = lowStorage)
        navigation = guiding
        work = BarWork("planner", BarPlace(R.drawable.ic_check, "Links"), BarPlace(R.drawable.ic_check, "Mitte"), BarPlace(R.drawable.ic_check, "Rechts"),
            line = { Text("Planer") }, details = { Box(Modifier.fillMaxWidth().height(300.dp)) { Text("Inhalt") } })
        show(2f)
        tap(hasTestTag(WORK_LINE_TAG))
        assertReachable(button("Menü"), "Menü", 64f)
        tap(button("Menü"))
        assertEquals(1, menu)
        tap(hasTestTag(RUNNING_LINE_TAG))
        assertReachable(button("Stopp"), "Stopp", 64f)
        assertReachable(button("Navigation beenden"), "Navigation beenden", 48f)
    }

    // --- Meldung: eine Zeile und ihre Knöpfe sind immer ganz zu sehen, Stopp bleibt dabei erreichbar ---

    private class Case(val name: String, val recording: RecordingUi, val navigation: NavState?, val work: String? = null)

    /** Abbiege-Karte mit den meisten Zeilen: abseits der Route, Richtung zurück und „Neue Route“. */
    private val offRoute = guiding.copy(view = guiding.view.copy(off = true, offsetM = 240.0, beeline = Beeline(240.0, 90.0), newRoute = true))

    private val cases = buildList {
        add(Case("nur Navigation", RecordingUi.Idle, guiding))
        add(Case("Navigation + Aufzeichnung", recording, guiding))
        RecordingProblem.entries.forEach { add(Case("Navigation + $it", recording.copy(problem = it), guiding)) }
        add(Case("abseits + wenig Speicher", lowStorage, offRoute))
        add(Case("Aufzeichnung + wenig Speicher", lowStorage, null))
        for (id in listOf("Planer", "Ziel")) {
            add(Case("$id + Navigation", RecordingUi.Idle, guiding, id))
            add(Case("$id + Navigation + wenig Speicher", lowStorage, guiding, id))
            add(Case("$id + abseits + wenig Speicher", lowStorage, offRoute, id))
        }
    }

    private val inMessage = hasAnyAncestor(hasTestTag(MAP_MESSAGE_TAG))

    private fun visibleHeight(node: SemanticsMatcher) = with(rule.density) { rule.onNode(node).fetchSemanticsNode().boundsInRoot.height.toDp() }

    /** Eine Meldung mit einer Zeile ist ohne Rollen ganz da; von einer langen rollt nur der Text, die Knöpfe bleiben stehen. */
    private fun checkMessage(name: String, failures: MutableList<String>) {
        fun check(ok: Boolean, text: String) {
            if (!ok) failures += "$name: $text"
        }
        val buttons = listOf("Schließen", "Rückgängig")
        rule.runOnIdle { state = state.copy(message = TsMessage(TsMessageKind.SUCCESS, "Gespeichert.", "Rückgängig")) }
        val line = visibleHeight(hasText("Gespeichert.") and inMessage)
        val full = with(rule.density) { rule.onNode(hasText("Gespeichert.") and inMessage).fetchSemanticsNode().size.height.toDp() }
        val heights = buttons.map { visibleHeight(button(it) and inMessage) }
        val box = rule.onNodeWithTag(MAP_MESSAGE_TAG).getUnclippedBoundsInRoot()
        println("MESSWERT Meldung quer ${(fontScale * 100).toInt()} % $name: ${box.bottom - box.top} hoch, Zeile $line, Knöpfe $heights")
        check(line >= full - 0.5.dp, "Zeile nur $line von $full")
        check(heights.all { it >= 47.5.dp }, "Knöpfe nur $heights")
        check(box.top >= 23.5.dp, "Meldung unter der Statusleiste (${box.top})")

        val long = (1..6).joinToString("\n") { "Zeile $it" }
        rule.runOnIdle { state = state.copy(message = TsMessage(TsMessageKind.ERROR, long, "Rückgängig")) }
        val start = visibleHeight(hasText(long) and inMessage)
        check(start >= full - 0.5.dp, "lange Meldung zeigt nur $start Text")
        fun checkButtons(at: String) = buttons.forEach {
            val height = visibleHeight(button(it) and inMessage)
            check(height >= 47.5.dp, "$it an der langen Meldung $at nur $height")
        }
        checkButtons("ohne Rollen")
        val text = rule.onNode(hasText(long) and inMessage)
        repeat(12) { text.performTouchInput { swipe(Offset(centerX, visibleSize.height - 2f), Offset(centerX, 2f), 400) } }
        val end = text.getUnclippedBoundsInRoot().bottom
        val above = rule.onNode(button("Rückgängig") and inMessage).getUnclippedBoundsInRoot().top
        check(end <= above + 1.dp, "das Ende der langen Meldung bleibt verdeckt ($end, Knöpfe ab $above)")
        checkButtons("nach dem Rollen")
        val before = undone
        rule.onNode(button("Rückgängig") and inMessage).performClick()
        rule.runOnIdle { check(undone == before + 1, "Rückgängig wirkt nicht") }
    }

    private fun openLine(case: Case) = when {
        case.work != null -> hasTestTag(RUNNING_LINE_TAG)
        case.recording is RecordingUi.Active -> hasText("0:12:34") and hasClickAction() and hasAnyAncestor(hasTestTag(MAP_BAR_TAG))
        else -> hasTestTag(REST_LINE_TAG)
    }

    private fun checkMessages(font: Float) {
        show(font)
        val failures = mutableListOf<String>()
        for (maps in listOf(false, true)) for (case in cases) {
            rule.runOnIdle {
                navigation = case.navigation
                work = case.work?.let { id ->
                    BarWork(id, BarPlace(R.drawable.ic_check, "Links"), BarPlace(R.drawable.ic_check, "Mitte"), BarPlace(R.drawable.ic_check, "Rechts"),
                        line = { Text(id) }, details = { Text("Inhalt") })
                }
                state = state.copy(recording = case.recording, openAndroMaps = maps, message = null)
            }
            val name = "${case.name}, ${if (maps) "OpenAndroMaps" else "MapLibre"}"
            checkMessage("$name, zugeklappt", failures)
            tap(openLine(case))
            checkMessage("$name, aufgeklappt", failures)
            if (case.recording is RecordingUi.Active) assertReachable(button("Stopp"), "Stopp mit Meldung, $name", 64f)
            if (case.navigation != null && (case.work != null || case.recording !is RecordingUi.Active)) {
                assertReachable(button("Navigation beenden"), "Navigation beenden mit Meldung, $name", 48f)
            }
            tap(openLine(case))
        }
        assertTrue("${failures.size} Fehler:\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun messageIsReadableInEveryStateAt100() = checkMessages(1f)
    @Test fun messageIsReadableInEveryStateAt150() = checkMessages(1.5f)
    @Test fun messageIsReadableInEveryStateAt200() = checkMessages(2f)

    /** Kleinste Anzeigegröße eines Pixel 9 und die erste Höhe, die nicht mehr als niedrig gilt (Prüfer TF-SHELL2, R6). */
    @Test @Config(qualifiers = "w1087dp-h484dp-land") fun messageOnTheSmallestDisplaySizeAt100() = checkMessages(1f)
    @Test @Config(qualifiers = "w1087dp-h484dp-land") fun messageOnTheSmallestDisplaySizeAt150() = checkMessages(1.5f)
    @Test @Config(qualifiers = "w1087dp-h484dp-land") fun messageOnTheSmallestDisplaySizeAt200() = checkMessages(2f)
    @Test @Config(qualifiers = "w1200dp-h600dp-land") fun messageJustAboveALowScreenAt100() = checkMessages(1f)

    /** „Navigation beenden“ über die Restzeile, während die Meldung steht. */
    private fun checkNavigationStopWithMessage(font: Float) {
        state = state.copy(message = TsMessage(TsMessageKind.INFO, "Gespeichert.", "Rückgängig"))
        checkNavigationStop(font, lowStorage)
    }

    @Test fun endNavigationBesideAMessageAt100() = checkNavigationStopWithMessage(1f)
    @Test fun endNavigationBesideAMessageAt150() = checkNavigationStopWithMessage(1.5f)
    @Test fun endNavigationBesideAMessageAt200() = checkNavigationStopWithMessage(2f)

    /** Ohne laufende Arbeit passt alles: nichts muss gerollt werden, und die Karte bleibt groß. */
    @Test
    fun idleShowsTheWholeBarWithoutRolling() {
        show(1f)
        listOf("Aufzeichnen", "Menü", "Punkt hier").forEach { rule.onNodeWithText(it).assertIsDisplayed() }
        val map = rule.onNodeWithTag(MAP_AREA_TAG).getUnclippedBoundsInRoot()
        assertTrue("nur ${map.bottom - map.top} Karte", map.bottom - map.top >= 240.dp)
        assertEquals(rule.onNodeWithTag(MAP_BAR_TAG).getUnclippedBoundsInRoot().bottom.value, 411f - 20f, 1f)
    }
}
