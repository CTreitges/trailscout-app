package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.measure.MeasureState
import de.ctreitges.locuscraft.planner.PlanState
import de.ctreitges.locuscraft.planner.RoutePlan
import de.ctreitges.locuscraft.recording.LiveValues
import de.ctreitges.locuscraft.routing.Route
import de.ctreitges.locuscraft.routing.RoutePoint
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.components.show
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * Der Hauptknopf der Leiste ist zu sehen, wenn er im laufenden Bild von gesperrt auf frei wechselt (Abnahme F9): „Starten“
 * verlor bei fertiger Route seine helle Fläche. Echte Bildpunkte, weil nur das Gezeichnete falsch war, nicht der Zustand.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h923dp-xhdpi")
// Context7: Robolectric GraphicsMode — NATIVE zeichnet echt (Skia); captureToImage geht über den Hardware-Weg mit Ebenen.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BarMainButtonPixelsTest {
    @get:Rule
    val rule = createComposeRule()

    private val a = GeoPoint(50.3434, 6.9524)
    private val b = GeoPoint(50.352, 6.97)
    private val route = Route(
        RoutingProfile.HIKING, listOf(a, b), listOf(RoutePoint(a.lat, a.lon, 400.0), RoutePoint(b.lat, b.lon, 430.0)),
        lengthM = 1_600, durationS = 1_500, ascentM = 70, hints = emptyList(),
    )
    private val plannerActions = PlannerActions({}, {}, {}, {}, {}, {}, {}, {}, {})
    private val roundActions = RoundActions({}, {}, {}, {}, {}, {}, {}, {}, {})
    private val computing = PlannerView(RoutePlan(listOf(a, b)), PlanState.Computing, canUndo = true)
    private val ready = PlannerView(RoutePlan(listOf(a, b)), PlanState.Ready(route, emptyList()), canUndo = true)

    private var work by mutableStateOf<@Composable () -> BarWork?>({ null })
    private var recording by mutableStateOf<RecordingUi>(RecordingUi.Idle)
    private lateinit var colors: ColorScheme

    private fun showBar() = rule.show(1f) {
        colors = MaterialTheme.colorScheme
        Box(Modifier.background(colors.surfaceContainer)) {
            MapBar(recording, recordingOpen = false, MapBarActions({}, {}, {}, {}), work = work())
        }
    }

    private fun planner(view: PlannerView): @Composable () -> BarWork? = { plannerWork(view, plannerActions) }

    private fun pixels(name: String): PixelMap {
        rule.waitForIdle()
        return rule.onNode(hasClickAction() and hasAnyAncestor(hasTestTag(MAP_BAR_TAG)) and (hasText(name) or hasContentDescription(name)))
            .captureToImage().toPixelMap()
    }

    private fun near(x: Color, y: Color) = abs(x.red - y.red) < 0.03f && abs(x.green - y.green) < 0.03f && abs(x.blue - y.blue) < 0.03f

    private fun contrast(x: Color, y: Color): Float {
        val (dark, light) = listOf(x.luminance(), y.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }

    private fun hex(color: Color) = "#%08X".format(color.toArgb())

    /** Fläche in der Hauptfarbe, Schrift darauf lesbar, Knopf hebt sich von der Leiste ab. */
    private fun checkMainButton(step: String, name: String) {
        val map = pixels(name)
        // Im Rand links neben dem Text (22 dp) liegt auf halber Höhe nur die Fläche.
        val x = with(rule.density) { 11.dp.roundToPx() }
        val face = map[x, map.height / 2]
        val all = (0 until map.width).flatMap { column -> (0 until map.height).map { map[column, it] } }
        val text = all.count { near(it, colors.onPrimary) }
        val report = "$step, „$name“: Knopf ${map.width} × ${map.height}, Fläche bei ($x, ${map.height / 2}) ${hex(face)}, Hauptfarbe " +
            "${hex(colors.primary)}, Schriftfarbe ${hex(colors.onPrimary)} an $text Bildpunkten, Leiste ${hex(colors.surfaceContainer)}; " +
            "Bildpunkte in Hauptfarbe: ${all.count { near(it, colors.primary) }} von ${all.size}"
        assertTrue("Fläche fehlt. $report", near(face, colors.primary))
        assertTrue("Schrift fehlt. $report", text > 0)
        assertTrue("Schrift nicht lesbar. $report", contrast(face, colors.onPrimary) >= 4.5f)
        assertTrue("Knopf hebt sich nicht ab. $report", contrast(face, colors.surfaceContainer) >= 3f)
    }

    /** Erst gesperrt zeichnen, dann im selben Bild freigeben: Neu aufgebaut wäre der Knopf auch mit dem Fehler richtig. */
    @Test
    fun startIsReadableWhenTheRouteGetsReady() {
        work = planner(computing)
        showBar()
        val locked = pixels("Navigation starten")
        assertTrue("gesperrt blasser", (0 until locked.width).none { x -> (0 until locked.height).any { near(locked[x, it], colors.onPrimary) } })

        work = planner(ready)
        checkMainButton("Route fertig", "Navigation starten")

        work = planner(computing)
        pixels("Navigation starten")
        work = planner(ready)
        checkMainButton("Route zum zweiten Mal fertig", "Navigation starten")

        work = planner(ready.copy(storing = true))
        pixels("Navigation starten")
        work = planner(ready)
        checkMainButton("Route gespeichert", "Navigation starten")
    }

    /** Dieselbe Leiste in jeder anderen Arbeit, jedes Mal direkt nach dem gesperrten „Starten“. */
    @Test
    fun everyMainButtonIsReadableAfterALockedOne() {
        showBar()
        val controller = MapPointController(FakePlacingMap(a)) {}
        val steps = listOf<Triple<String, String, @Composable () -> BarWork?>>(
            Triple("Karte", "Menü") { null },
            Triple("Messen", "Messen beenden") { measureWork(MeasureState(listOf(a, b)), {}, {}) },
            Triple("Punkt setzen", "Liegt richtig") { mapPointWork(controller, planning = false) },
            Triple("Ziel", "Route hierher") { targetWork(b, "Hütte", noStart = false, navigating = false, TargetActions()) },
            Triple("Navigieren", "Neues Ziel") { targetWork(b, "Hütte", noStart = false, navigating = true, TargetActions()) },
            Triple("Rundtour", "Runde suchen") { roundWork(RoundView(), roundActions) },
        )
        for (active in listOf(false, true)) {
            recording = if (active) RecordingUi.Active(LiveValues(60_000, 100.0), paused = false, waitingForGps = false) else RecordingUi.Idle
            for ((step, name, next) in steps) {
                work = planner(computing)
                pixels("Navigation starten")
                work = next
                checkMainButton(if (active) "$step beim Aufzeichnen" else step, name)
            }
        }
    }
}
