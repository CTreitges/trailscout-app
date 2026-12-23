package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.recording.LiveValues
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.components.assertFullyReadable
import de.ctreitges.locuscraft.ui.components.show
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Zwei Knöpfe nebeneinander (Abnahme F4): Bei 100 % stand „Fortsetze/n“ im Knopf. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ButtonPairTest {
    @get:Rule
    val rule = createComposeRule()

    private fun label(text: String) = rule.onNode(hasText(text) and hasAnyAncestor(hasClickAction()), useUnmergedTree = true)

    private fun checkRecording(fontScale: Float) {
        var paused by mutableStateOf(false)
        rule.show(fontScale) { RecordingPanel(RecordingUi.Active(LiveValues(60_000, 100.0), paused, waitingForGps = false), {}, {}) }
        for (first in listOf("Pause", "Fortsetzen")) {
            paused = first == "Fortsetzen"
            rule.waitForIdle()
            for (text in listOf(first, "Stopp")) label(text).assertFullyReadable()
        }
    }

    @Test fun recordingButtonsKeepWholeWordsAt100() = checkRecording(1f)
    @Test fun recordingButtonsKeepWholeWordsAt130() = checkRecording(1.3f)
    @Test fun recordingButtonsKeepWholeWordsAt200() = checkRecording(2f)

    /** Die übrigen Paare: Planer, Foto am Punkt. */
    @Test
    fun otherPairsKeepWholeWords() {
        var fontScale by mutableStateOf(1f)
        var pair by mutableStateOf("Speichern" to "Teilen")
        rule.show(1f) {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                Box(Modifier.width(371.dp)) {
                    ButtonPair(
                        first = { TsSecondaryButton(pair.first, {}, it, R.drawable.ic_save) },
                        second = { TsSecondaryButton(pair.second, {}, it, R.drawable.ic_share) },
                    )
                }
            }
        }
        for (font in listOf(1f, 1.3f, 2f)) for (texts in listOf("Speichern" to "Teilen", "Foto aufnehmen" to "Foto wählen")) {
            fontScale = font
            pair = texts
            rule.waitForIdle()
            texts.toList().forEach { label(it).assertFullyReadable() }
        }
    }

    // --- Verteilung, unabhängig von der Schrift im Test ---

    private var wants by mutableStateOf(100.dp to 100.dp)

    private fun bounds(first: Dp, second: Dp) = run {
        wants = first to second
        rule.waitForIdle()
        listOf("first", "second").map { rule.onNodeWithTag(it).getUnclippedBoundsInRoot() }
    }

    @Test
    fun widthFollowsTheLabelsAndOtherwiseTheyStack() {
        rule.show(1f) {
            Box(Modifier.width(320.dp)) {
                ButtonPair(gap = 20, first = { Wanting(wants.first, it.testTag("first")) }, second = { Wanting(wants.second, it.testTag("second")) })
            }
        }
        fun check(name: String, first: Dp, second: Dp, widths: Pair<Dp, Dp>, stacked: Boolean) {
            val (a, b) = bounds(first, second)
            assertEquals("$name: erster", widths.first.value, (a.right - a.left).value, 0.6f)
            assertEquals("$name: zweiter", widths.second.value, (b.right - b.left).value, 0.6f)
            if (stacked) assertEquals("$name: untereinander", (a.bottom + 20.dp).value, b.top.value, 0.6f)
            else assertTrue("$name: nebeneinander", a.top == b.top && b.left >= a.right + 19.dp)
        }
        check("beide passen", 100.dp, 140.dp, 150.dp to 150.dp, stacked = false)
        check("erster braucht mehr", 180.dp, 100.dp, 180.dp to 120.dp, stacked = false)
        check("zweiter braucht mehr", 100.dp, 180.dp, 120.dp to 180.dp, stacked = false)
        check("zusammen zu breit", 180.dp, 130.dp, 320.dp to 320.dp, stacked = true)
    }
}

/** Füllt seinen Platz, möchte aber [width]: wie ein Knopf mit einer so breiten Beschriftung. */
@androidx.compose.runtime.Composable
private fun Wanting(width: Dp, modifier: Modifier) = Box(modifier) { Box(Modifier.width(width).height(64.dp)) }
