package de.ctreitges.locuscraft.ui

import android.content.Context
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.guide.NavState
import de.ctreitges.locuscraft.navigation.GuidanceView
import de.ctreitges.locuscraft.recording.LiveValues
import de.ctreitges.locuscraft.ui.components.LocalHelp
import de.ctreitges.locuscraft.ui.components.show
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * Abnahme F24: 411 dp breit, Schrift 200 %, Aufzeichnung aufgeklappt, dann „Pause“ getippt: „Pausiert“ stand auf der Karte statt auf der Leiste,
 * und das blieb so. Was unter der Karte beginnt, hat in
 * jedem aufgeklappten Bereich bis zum unteren Rand eine Fläche, und die Karte endet genau dort, wo sie auch frisch aufgebaut endet.
 * Echte Bildpunkte, weil nur das Gezeichnete falsch war.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OpenPanelGroundTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val mapColor = Color.Magenta
    private val running = RecordingUi.Active(LiveValues(durationMillis = 73_000, distanceM = 412.0), paused = false, waitingForGps = false)
    private val paused = running.copy(paused = true)
    private val guiding = NavState(
        GuidanceView(
            isTrack = true, title = "Moselsteig", line = emptyList(), lineVersion = 0, nextTurn = null, remainingM = 828.0, remainingS = null,
            off = false, offsetM = 3.0, rerouting = false, beeline = null, finished = false, waitingForFix = false,
        ),
    )

    private var active by mutableStateOf(running)
    private var navigation by mutableStateOf<NavState?>(null)
    private var work by mutableStateOf<BarWork?>(null)
    private var round by mutableIntStateOf(0)

    /** [taps]: Der Bereich hat selbst „Pause“ und „Fortsetzen“; sonst kommt die Änderung von außen, etwa aus der Benachrichtigung. */
    private class Area(val name: String, val opens: SemanticsMatcher, val navigation: NavState? = null, val work: BarWork? = null, val taps: Boolean = true)

    private val planner = sampleWork("Planer", "Was der Planer noch kann")
    private val areas = listOf(
        Area("Aufzeichnung", hasText("0:01:13", substring = true) and hasClickAction() and hasAnyAncestor(hasTestTag(MAP_BAR_TAG))),
        Area("Navigation", hasTestTag(REST_LINE_TAG), guiding, taps = false),
        Area("Laufzeile beim Planen", hasTestTag(RUNNING_LINE_TAG), work = planner),
        Area("Laufzeile mit Navigation", hasTestTag(RUNNING_LINE_TAG), guiding, planner),
        Area("Planer", hasTestTag(WORK_LINE_TAG), work = planner, taps = false),
    )

    private fun mapHeight() = rule.onNode(hasTestTag(MAP_AREA_TAG)).fetchSemanticsNode().size.height

    /** Am linken Rand liegt auf der Karte nichts: Von oben gesehen hört sie einmal auf und kommt darunter nicht wieder. */
    private fun mapInsideTheStrip(): List<Int> {
        val image = rule.onRoot().captureToImage().toPixelMap()
        val isMap = (0 until image.height).map { y ->
            val pixel = image[2, y]
            abs(pixel.red - mapColor.red) < 0.03f && abs(pixel.green - mapColor.green) < 0.03f && abs(pixel.blue - mapColor.blue) < 0.03f
        }
        assertTrue("Keine Karte im Bild", true in isMap)
        val first = isMap.indexOf(true)
        val end = (first until isMap.size).firstOrNull { !isMap[it] } ?: isMap.size
        return (end until isMap.size).filter { isMap[it] }
    }

    /** Frisch aufgebaut und dann aufgeklappt. */
    private fun open(area: Area, recording: RecordingUi.Active) {
        rule.runOnIdle {
            active = recording
            navigation = area.navigation
            work = area.work
            round++
        }
        rule.waitForIdle()
        rule.onNode(area.opens).performClick()
        rule.waitForIdle()
    }

    @Test fun theMapNeverShinesThroughTheStrip() = checkGround()
    @Test @Config(qualifiers = "w411dp-h923dp-420dpi") fun theMapNeverShinesThroughTheStripWithTheDensityOfThePhone() = checkGround()

    private fun checkGround() {
        val help = silentHelp()
        rule.show(2f) {
            CompositionLocalProvider(LocalHelp provides help) { key(round) {
                MapScreen(
                    mapView = remember { View(context).apply { setBackgroundColor(mapColor.toArgb()) } },
                    state = MapScreenState(hasMap = true, follow = FollowState.OFF, recording = active),
                    actions = MapScreenActions({}, onPauseResume = { active = active.copy(paused = !active.paused) }),
                    insets = PaddingValues(top = 24.dp, bottom = 48.dp),
                    work = work,
                    navigation = navigation?.let { NavigationUi(it, {}, {}, {}) },
                )
            } }
        }
        val failures = mutableListOf<String>()
        for (area in areas) for ((change, before, after) in listOf(Triple("pausiert", running, paused), Triple("läuft weiter", paused, running))) {
            open(area, after)
            val fresh = mapHeight()
            open(area, before)
            if (area.taps) {
                val label = context.getString(if (before.paused) R.string.recording_resume else R.string.recording_pause)
                val button = rule.onNode(hasText(label) and hasClickAction())
                runCatching { button.performScrollTo() }
                button.performClick()
            } else {
                rule.runOnIdle { active = after }
            }
            rule.waitForIdle()
            assertEquals("${area.name}, $change", after, active)
            val shining = mapInsideTheStrip()
            if (shining.isNotEmpty()) failures += "${area.name}, $change: Karte in der Leiste von ${shining.first()} bis ${shining.last()} (Bildpunkte)"
            if (mapHeight() != fresh) failures += "${area.name}, $change: Karte ${mapHeight()} hoch, frisch aufgebaut $fresh"
        }
        assertTrue("${failures.size} Fehler:\n" + failures.joinToString("\n"), failures.isEmpty())
    }
}
