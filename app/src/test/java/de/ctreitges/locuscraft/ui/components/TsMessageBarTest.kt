package de.ctreitges.locuscraft.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Meldungsleiste (Audit S8, S15): Fehler bleiben und heißen „Fehler“, Erfolg geht von selbst, alles wird vorgelesen. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TsMessageBarTest {
    @get:Rule
    val rule = createComposeRule()

    private var message by mutableStateOf<TsMessage?>(null)
    private var actions = 0

    private fun show(first: TsMessage, fontScale: Float = 1f) {
        message = first
        rule.mainClock.autoAdvance = false // die Frist selbst steuern
        rule.show(fontScale) { TsMessageBar(message, onDismiss = { message = null }, onAction = { actions++ }) }
        rule.mainClock.advanceTimeByFrame()
    }

    private fun advance(ms: Long) {
        rule.mainClock.advanceTimeBy(ms)
        rule.waitForIdle()
    }

    private fun reads(mode: LiveRegionMode) = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, mode)

    @Test
    fun errorStaysUntilClosed() {
        show(TsMessage(TsMessageKind.ERROR, "Zu wenig Speicherplatz"))
        advance(SUCCESS_MESSAGE_MS * 6)
        rule.onNodeWithText("Zu wenig Speicherplatz").assertIsDisplayed()
            .assert(hasContentDescription("Fehler")).assert(reads(LiveRegionMode.Assertive))
        rule.onNodeWithText("Schließen").performClick()
        advance(100)
        rule.onNodeWithText("Zu wenig Speicherplatz").assertDoesNotExist()
    }

    @Test
    fun successLeavesByItself() {
        show(TsMessage(TsMessageKind.SUCCESS, "Punkt gespeichert"))
        advance(SUCCESS_MESSAGE_MS - 1_000)
        rule.onNodeWithText("Punkt gespeichert").assertIsDisplayed()
            .assert(hasContentDescription("Erledigt")).assert(reads(LiveRegionMode.Polite))
        advance(2_000)
        rule.onNodeWithText("Punkt gespeichert").assertDoesNotExist()
    }

    @Test
    fun successWithActionStays() {
        show(TsMessage(TsMessageKind.SUCCESS, "Punkt gelöscht", actionLabel = "Rückgängig"))
        advance(SUCCESS_MESSAGE_MS * 2)
        rule.onNodeWithText("Rückgängig").performClick()
        assertEquals(1, actions)
        rule.onNodeWithText("Punkt gelöscht").assertIsDisplayed()
    }

    /** Eine neue Erfolgsmeldung bekommt die volle Frist, nicht den Rest der vorigen. */
    @Test
    fun nextMessageStartsItsOwnTime() {
        show(TsMessage(TsMessageKind.SUCCESS, "Erster Punkt"))
        advance(SUCCESS_MESSAGE_MS - 2_000)
        message = TsMessage(TsMessageKind.SUCCESS, "Zweiter Punkt")
        rule.waitForIdle() // Änderung übernehmen, bevor die Uhr weiterläuft
        advance(SUCCESS_MESSAGE_MS - 2_000)
        rule.onNodeWithText("Zweiter Punkt").assertIsDisplayed()
        advance(4_000)
        rule.onNodeWithText("Zweiter Punkt").assertDoesNotExist()
    }

    /** Zweiter Schnellpunkt in derselben Minute hat denselben Text und bekommt trotzdem die volle Frist (Review PR #33). */
    @Test
    fun sameTextAgainStartsItsOwnTime() {
        show(TsMessage(TsMessageKind.SUCCESS, "Punkt gespeichert"))
        advance(SUCCESS_MESSAGE_MS - 2_000)
        message = TsMessage(TsMessageKind.SUCCESS, "Punkt gespeichert")
        rule.waitForIdle()
        advance(SUCCESS_MESSAGE_MS - 2_000)
        rule.onNodeWithText("Punkt gespeichert").assertIsDisplayed()
        advance(4_000)
        rule.onNodeWithText("Punkt gespeichert").assertDoesNotExist()
    }

    @Test
    fun buttonsAreLargeAndReadable() = checkButtons(1f)

    @Test
    fun buttonsAreLargeAndReadableAtDoubleFont() = checkButtons(2f)

    @Test
    fun leastHeightHoldsAWholeLineAndTheButtons() = checkLeastHeight(1f)

    @Test
    fun leastHeightHoldsAWholeLineAndTheButtonsAtLargeFont() = checkLeastHeight(1.3f)

    @Test
    fun leastHeightHoldsAWholeLineAndTheButtonsAtDoubleFont() = checkLeastHeight(2f)

    /** So niedrig, wie die Leiste es zusagt (`minIntrinsicHeight`): eine ganze Zeile und beide Knöpfe, der Rest rollt. */
    private fun checkLeastHeight(fontScale: Float) {
        val text = List(30) { "Die Karte ist älter als ein Jahr." }.joinToString("\n")
        rule.show(fontScale) {
            Box(Modifier.width(300.dp).height(IntrinsicSize.Min)) {
                TsMessageBar(
                    TsMessage(TsMessageKind.INFO, text, actionLabel = "Noch einmal versuchen"), onDismiss = {},
                    textScroll = Modifier.verticalScroll(rememberScrollState()),
                )
            }
        }
        val shown = rule.onNodeWithText(text, useUnmergedTree = true)
        val line = shown.firstLine()
        assertTrue("Text rollt nicht", with(shown.fetchSemanticsNode()) { boundsInRoot.height < size.height })
        assertTrue("nur ${line.visible} Text, eine Zeile braucht ${line.whole}", line.isWhole)
        listOf("Schließen", "Noch einmal versuchen").forEach { label ->
            val button = rule.onNodeWithText(label).assertHeightIsAtLeast(48.dp).fetchSemanticsNode()
            assertEquals("„$label“ sichtbar", button.size.height.toFloat(), button.boundsInRoot.height, 0f)
        }
    }

    private fun checkButtons(fontScale: Float) {
        show(TsMessage(TsMessageKind.INFO, "Die Karte ist älter als ein Jahr.", actionLabel = "Noch einmal versuchen"), fontScale)
        rule.onNodeWithText("Die Karte ist älter als ein Jahr.").assert(hasContentDescription("Hinweis"))
        listOf("Schließen", "Noch einmal versuchen").forEach {
            rule.onNodeWithText(it).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            rule.onNodeWithText(it, useUnmergedTree = true).assertFullyReadable()
        }
    }
}
