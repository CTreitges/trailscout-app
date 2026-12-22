package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.recording.LiveValues
import de.ctreitges.locuscraft.recording.ProblemAction
import de.ctreitges.locuscraft.recording.RecordingGap
import de.ctreitges.locuscraft.recording.RecordingProblem
import de.ctreitges.locuscraft.recording.RecordingTexts
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Aufzeichnungsfeld: nennt den Grund einer stehenden oder lückenhaften Aufzeichnung und bietet die Abhilfe an. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RecordingPanelTest {
    @get:Rule
    val rule = createComposeRule()

    private var tapped: ProblemAction? = null
    private var resumed = 0

    private fun show(problem: RecordingProblem? = null, gap: RecordingGap? = null, paused: Boolean = false, fontScale: Float = 1f) {
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                Box(Modifier.heightIn(max = 460.dp)) {
                    RecordingPanel(
                        state = RecordingUi.Active(LiveValues(60_000, 100.0), paused, waitingForGps = true, problem = problem, gap = gap),
                        onPauseResume = { resumed++ },
                        onStop = {},
                        onProblemAction = { tapped = it },
                    )
                }
            }
        }
    }

    @Test
    fun locationOffNamesTheReasonAndOpensTheSwitch() {
        show(RecordingProblem.LOCATION_OFF)
        val text = "Der Standort ist am Handy ausgeschaltet. Der Weg wird nicht aufgezeichnet."
        rule.onNodeWithText(text).assertIsDisplayed()
        val announced = SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion).and(hasAnyDescendant(hasText(text)))
        rule.onNode(announced, useUnmergedTree = true).assertExists()
        rule.onNodeWithText("Warte auf GPS-Signal …").assertDoesNotExist()
        rule.onNodeWithText("Standort einschalten").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(ProblemAction.LOCATION_SETTINGS, tapped)
    }

    @Test
    fun missingPermissionOffersToAllowAtLargeFont() {
        show(RecordingProblem.PERMISSION_MISSING, paused = true, fontScale = 2f)
        rule.onNodeWithText("Der genaue Standort ist nicht erlaubt. Die Aufzeichnung steht.").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Erlauben").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(ProblemAction.ALLOW_LOCATION, tapped)
        rule.onNodeWithText("Stopp").assertIsDisplayed()
    }

    @Test
    fun interruptedWhilePausedLeavesOnlyTheBigResumeButton() {
        show(RecordingProblem.INTERRUPTED, paused = true)
        rule.onAllNodesWithText("Fortsetzen").assertCountEquals(1)
        rule.onNodeWithText("Weiter").assertDoesNotExist()
    }

    @Test
    fun standingRecordingSaysSoAndOffersToResume() {
        // Review TF-REC: Nach gescheitertem Fortsetzen hieß der Knopf „Pause“, obwohl niemand aufzeichnete.
        show(RecordingProblem.STANDS, paused = true)
        rule.onNodeWithText("Die Aufzeichnung steht.", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Pause").assertDoesNotExist()
        rule.onNodeWithText("Fortsetzen").assertIsDisplayed().performClick()
        assertEquals(1, resumed)
    }

    @Test
    fun ownPauseKeepsTheWordWeiter() {
        show(paused = true)
        rule.onNodeWithText("Weiter").assertIsDisplayed()
    }

    @Test
    fun gapIsNamedAfterResuming() {
        val gap = RecordingGap(1_700_000_000_000, 1_700_001_680_000)
        val (from, to) = RecordingTexts.gapTimes(gap)
        show(gap = gap)
        rule.onNodeWithText("Aufzeichnung läuft wieder. Lücke von $from bis $to.").assertIsDisplayed()
        rule.onNodeWithText("Warte auf GPS-Signal …").assertIsDisplayed()
    }

    @Test
    fun storageWarningDoesNotHideTheMissingGps() {
        show(RecordingProblem.STORAGE_LOW)
        rule.onNodeWithText("Warte auf GPS-Signal …").assertIsDisplayed()
    }
}
