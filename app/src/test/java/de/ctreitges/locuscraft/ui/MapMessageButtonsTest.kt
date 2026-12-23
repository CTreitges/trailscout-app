package de.ctreitges.locuscraft.ui

import android.content.Context
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.guide.NavState
import de.ctreitges.locuscraft.navigation.GuidanceView
import de.ctreitges.locuscraft.recording.LiveValues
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
 * Abnahme F5: Bei Schrift 200 % und langer Meldung war „Schließen“ beim Navigieren abgeschnitten. In jedem Zustand und jeder
 * Größe stehen alle Knöpfe der Meldung ganz da, ohne zu rollen, und darüber mindestens eine Zeile Text.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MapMessageButtonsTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun text(id: Int) = context.getString(id)

    private var fontScale by mutableStateOf(1f)
    private var state by mutableStateOf(MapScreenState(hasMap = true, follow = FollowState.OFF))
    private var navigation by mutableStateOf<NavState?>(null)
    private var work by mutableStateOf<BarWork?>(null)
    private val called = mutableListOf<String>()

    private val recording = RecordingUi.Active(LiveValues(durationMillis = 108_000, distanceM = 665.0), paused = false, waitingForGps = false)
    private val guiding = NavState(
        GuidanceView(
            isTrack = true, title = null, line = emptyList(), lineVersion = 0, nextTurn = null, remainingM = 401.0, remainingS = null,
            off = false, offsetM = 3.0, rerouting = false, beeline = null, finished = false, waitingForFix = false,
        ),
    )

    /** Die längste Meldung der App; die aus dem Fund mit dem Hinweis zur Benachrichtigung darunter; dieselbe allein. */
    private val texts = listOf(
        text(R.string.location_denied),
        text(R.string.match_different_way) + "\n" + text(R.string.first_notify_refused),
        text(R.string.match_different_way),
    )

    private fun visibleHeight(label: String) = with(rule.density) {
        rule.onNode(hasText(label) and hasAnyAncestor(hasTestTag(MAP_MESSAGE_TAG))).fetchSemanticsNode().boundsInRoot.height.toDp()
    }

    private fun checkEveryState() {
        rule.show(1f) {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                MapScreen(
                    mapView = remember { View(context) },
                    state = state,
                    actions = MapScreenActions({}, onMessageClose = { called += "close" }, onMessageAction = { called += "action" }),
                    insets = PaddingValues(top = 40.dp, bottom = 24.dp),
                    work = work,
                    navigation = navigation?.let { NavigationUi(it, {}, {}, {}) },
                )
            }
        }
        val failures = mutableListOf<String>()
        for (font in listOf(1f, 1.3f, 2f)) for (guided in listOf(false, true)) for (planning in listOf(false, true)) {
            for (message in texts) for (action in listOf(null, text(R.string.location_open_settings), text(R.string.rec_action_location_on))) {
                rule.runOnIdle {
                    fontScale = font
                    navigation = guiding.takeIf { guided }
                    work = if (planning) sampleWork("Planer") else null
                    state = state.copy(recording = recording, message = TsMessage(TsMessageKind.INFO, message, action))
                }
                rule.waitForIdle()
                val name = "${(font * 100).toInt()} %, Navigation $guided, Planer $planning, ${message.take(12)}…, Knopf $action"
                for (label in listOfNotNull(text(R.string.base_message_close), action)) {
                    val node = rule.onNode(hasText(label) and hasClickAction() and hasAnyAncestor(hasTestTag(MAP_MESSAGE_TAG)))
                    val full = with(rule.density) { node.fetchSemanticsNode().size.height.toDp() }
                    val seen = visibleHeight(label)
                    if (full < 47.5.dp || seen < full - 0.5.dp) failures += "$name: „$label“ nur $seen von $full"
                    called.clear()
                    node.performClick()
                    if (called != listOf(if (label == action) "action" else "close")) failures += "$name: „$label“ wirkt nicht"
                }
                val line = rule.onNode(hasText(message) and hasAnyAncestor(hasTestTag(MAP_MESSAGE_TAG)), useUnmergedTree = true).firstLine()
                if (!line.isWhole) failures += "$name: nur ${line.visible} Text, eine Zeile braucht ${line.whole}"
            }
        }
        assertTrue("${failures.size} Fehler:\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun buttonsAreWholeUpright() = checkEveryState()
    @Test @Config(qualifiers = "w320dp-h680dp") fun buttonsAreWholeOnTheLargestDisplaySize() = checkEveryState()
    @Test @Config(qualifiers = "w411dp-h450dp") fun buttonsAreWholeOnASplitScreen() = checkEveryState()
    @Test @Config(qualifiers = "w923dp-h411dp-land") fun buttonsAreWholeInLandscape() = checkEveryState()
}
