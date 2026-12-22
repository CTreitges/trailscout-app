package de.ctreitges.locuscraft.ui

import android.content.Context
import android.os.Bundle
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.location.LocationAccess
import de.ctreitges.locuscraft.map.ImportProgress
import de.ctreitges.locuscraft.ui.components.show
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Erster Start: ohne Karte, Erlaubnisse einzeln, abgelehnt, zweiter Start (TF-FIRSTRUN: V2, S2, K18, S23, V14, V19). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FirstRunTest {
    @get:Rule
    val rule = createComposeRule()

    private val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences(FirstRunPrefs.NAME, Context.MODE_PRIVATE)
    private val called = mutableListOf<String>()

    /** Das Handy im Test: was gerade erlaubt ist. */
    private var facts = FirstRunFacts(LocationAccess.NONE, notifications = false, powerSaving = false)
    private var steps by mutableStateOf(appStart())

    @Before
    fun freshInstall() {
        prefs.edit().clear().commit()
    }

    /** Neuer Prozess: nur die gespeicherten Merker bleiben. */
    private fun appStart() = FirstRunSteps(
        FirstRunPrefs(prefs), { facts }, { called += "Android: $it" }, { called += "los: $it" }, { called += "abgelehnt: $it" },
    )

    private fun button(text: String) = rule.onNode(hasText(text) and hasClickAction())
    private fun noDialog() = rule.onAllNodes(isDialog()).assertCountEquals(0)
    private fun start(purpose: FirstRunPurpose = FirstRunPurpose.RECORD) = rule.runOnIdle { steps.start(purpose) }

    @Test
    fun withoutMapTwoButtonsLeadToAMap() {
        rule.show(2f) { FirstRunMap(null, { called += "holen" }, { called += "wählen" }, {}) }
        button("Karte holen").assertHeightIsAtLeast(48.dp).performClick()
        button("Karte wählen").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf("holen", "wählen"), called)
    }

    @Test
    fun whileImportingTheProgressReplacesTheButtons() {
        val half = ImportProgress(readBytes = 50_000_000, totalBytes = 100_000_000)
        rule.show(1f) { FirstRunMap(half, {}, {}, { called += "abbrechen" }) }
        rule.onAllNodesWithText("Noch keine Karte").assertCountEquals(0)
        rule.onAllNodesWithText("Karte holen").assertCountEquals(0)
        rule.onNodeWithText("(50 %)", substring = true).assertExists()
        button("Abbrechen").performClick()
        assertEquals(listOf("abbrechen"), called)
    }

    @Test
    fun withAMapNothingOfTheFirstStartIsLeft() {
        rule.show(1f) {
            MapScreen(
                mapView = View(ApplicationProvider.getApplicationContext()),
                state = MapScreenState(hasMap = true, follow = FollowState.OFF),
                actions = MapScreenActions({}),
                emptyMap = { FirstRunMap(null, {}, {}, {}) },
            )
        }
        rule.onAllNodesWithText("Noch keine Karte").assertCountEquals(0)
        rule.onAllNodesWithText("Karte holen").assertCountEquals(0)
    }

    @Test
    fun permissionsComeOneByOneEachWithItsReason() {
        rule.show(2f) { FirstRunDialog(steps) }
        start()
        rule.onNodeWithText("deinen genauen Standort", substring = true).assertExists()
        rule.onAllNodesWithText("Benachrichtigung erlauben?").assertCountEquals(0)
        button("Weiter").performClick()
        assertEquals(listOf("Android: LOCATION"), called)
        noDialog() // solange Android fragt

        facts = facts.copy(access = LocationAccess.PRECISE)
        rule.runOnIdle { steps.onLocationAnswer() }
        rule.onNodeWithText("bei gesperrtem Handy", substring = true).assertExists()
        button("Weiter").performClick()
        facts = facts.copy(notifications = true)
        rule.runOnIdle { steps.onNotificationsAnswer() }
        noDialog()
        assertEquals(listOf("Android: LOCATION", "Android: NOTIFICATIONS", "los: RECORD"), called)
        assertFalse(steps.takeHint())
    }

    @Test
    fun refusedLocationStopsAndNotNowAsksNothing() {
        rule.show(1f) { FirstRunDialog(steps) }
        start()
        button("Nicht jetzt").performClick()
        noDialog()
        assertEquals(emptyList<String>(), called)

        start()
        button("Weiter").performClick()
        facts = facts.copy(access = LocationAccess.APPROXIMATE)
        rule.runOnIdle { steps.onLocationAnswer() }
        noDialog()
        assertEquals(listOf("Android: LOCATION", "abgelehnt: RECORD"), called)
    }

    @Test
    fun refusedNotificationIsExplainedOnceAndNeverAskedAgain() {
        facts = facts.copy(access = LocationAccess.PRECISE)
        rule.show(1f) { FirstRunDialog(steps) }
        start()
        button("Weiter").performClick()
        rule.runOnIdle { steps.onNotificationsAnswer() }
        assertEquals("los: RECORD", called.last()) // die Aufzeichnung geht auch ohne
        assertTrue(steps.takeHint())
        assertFalse(steps.takeHint())

        called.clear()
        rule.runOnIdle { steps = appStart() }
        start()
        noDialog()
        assertEquals(listOf("los: RECORD"), called)
        assertFalse(steps.takeHint())
    }

    @Test
    fun notNowForNotificationsContinuesWithTheHint() {
        facts = facts.copy(access = LocationAccess.PRECISE)
        rule.show(1f) { FirstRunDialog(steps) }
        start()
        button("Nicht jetzt").performClick()
        assertEquals(listOf("los: RECORD"), called)
        assertTrue(steps.takeHint())
    }

    @Test
    fun hintIsDroppedWhenNotificationsAreAllowedMeanwhile() {
        facts = facts.copy(access = LocationAccess.PRECISE)
        rule.show(1f) { FirstRunDialog(steps) }
        start()
        button("Nicht jetzt").performClick()
        facts = facts.copy(notifications = true)
        assertFalse(steps.takeHint())
    }

    @Test
    fun rotationKeepsTheOpenHintAndItsPurpose() {
        facts = facts.copy(access = LocationAccess.PRECISE)
        rule.show(1f) { FirstRunDialog(steps) }
        start(FirstRunPurpose.GUIDE)
        val saved = Bundle()
        rule.runOnIdle {
            steps.saveState(saved)
            steps = appStart().apply { restoreState(saved) }
        }
        rule.onNodeWithText("Benachrichtigung erlauben?").assertExists()
        button("Weiter").performClick()

        // Noch einmal drehen, während Android fragt: Die Antwort kommt in der neuen Activity an.
        rule.runOnIdle {
            steps.saveState(saved)
            steps = appStart().apply { restoreState(saved) }
            steps.onNotificationsAnswer()
        }
        noDialog()
        assertEquals(listOf("Android: NOTIFICATIONS", "los: GUIDE"), called)
    }

    @Test
    fun powerSavingIsMentionedOncePerPeriodAndNeverBlocks() {
        facts = FirstRunFacts(LocationAccess.PRECISE, notifications = true, powerSaving = true)
        rule.show(2f) { FirstRunDialog(steps) }
        start(FirstRunPurpose.GUIDE)
        noDialog()
        start()
        rule.onNodeWithText("Lücken", substring = true).assertExists()
        button("Trotzdem weiter").performClick()
        assertEquals(listOf("los: GUIDE", "los: RECORD"), called)

        rule.runOnIdle { steps = appStart() }
        start()
        noDialog()

        // Zwischendurch aus, dann wieder an: neuer Anlass.
        facts = facts.copy(powerSaving = false)
        start()
        facts = facts.copy(powerSaving = true)
        called.clear()
        start()
        button("Einstellung öffnen").performClick()
        assertEquals(listOf("Android: POWER_SAVING", "los: RECORD"), called)
        noDialog()
    }
}
