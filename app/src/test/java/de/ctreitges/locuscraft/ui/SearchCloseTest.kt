package de.ctreitges.locuscraft.ui

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.library.MemoryLibraryDao
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** „Schließen“ in der Suche wirkt wie auf der Karte: Die Meldung kommt dort nicht wieder. Bibliothek und Suche schließen gleich ([closeLibraryMessage]). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
class SearchCloseTest {
    @get:Rule
    val rule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val stage = UndoStage(MemoryLibraryDao())

    private fun ui(block: () -> Unit) {
        rule.runOnUiThread(block)
        rule.waitForIdle()
    }

    private fun gone(text: String) = rule.onNodeWithText(text).assertDoesNotExist()

    private fun pass(millis: Long) {
        rule.mainClock.advanceTimeBy(millis)
        rule.waitForIdle()
    }

    /** [say] meldet [text] unter der Trefferliste; dort geschlossen, dann zurück auf die Karte. */
    private fun closeInTheSearch(text: String, say: () -> Unit) {
        stage.searching = true
        stage.show(rule, map = true)
        ui(say)
        rule.onNodeWithText(text).assertIsDisplayed()
        pass(1_100)
        rule.onNodeWithText("Schließen").performClick()
        rule.waitForIdle()
        gone(text)
        ui { stage.searching = false }
        gone(text)
    }

    @Test
    fun aConfirmationStaysAway() {
        closeInTheSearch("Kopiert.") { stage.say("Kopiert.") }
        pass(60_000)
        gone("Kopiert.")
    }

    /** Das GPS fehlt weiter: Ohne Merken stünde derselbe Satz gleich als Hinweis auf der Karte. */
    @Test
    fun searchingForGpsStaysAway() {
        val text = context.getString(R.string.location_searching)
        closeInTheSearch(text) {
            stage.raise(MapNotice.SEARCHING)
            stage.messages.sayFollow(FollowTap.SEARCH)
        }
        pass(60_000)
        gone(text)
    }

    /** Start gewechselt und zurückgeholt: Der geschlossene Satz zum alten Start kommt nicht wieder. */
    @Test
    fun theStartHintStaysAwayWhenItsStartReturns() {
        val text = "Start an alter Position."
        val old = GeoPoint(50.0, 6.0)
        val other = GeoPoint(50.1, 6.1)
        val hint = StartHint(context.resources, { null }, { null }, { false }, StartNotes()) { stage.messages.sayStart(it) }
        closeInTheSearch(text) { hint.show(old, text) }
        ui { hint.settle(other, null, canUndo = true) }
        ui { hint.settle(old, null, canUndo = true) }
        gone(text)
    }

    /** Eine neue Meldung kam, bevor neu gezeichnet war: Der Tipp galt der alten. */
    @Test
    fun closingHitsOnlyTheMessageThatWasTapped() {
        stage.show(rule, map = true)
        val old = RecentMessage("Kopiert.").also { it.ready = true }
        ui {
            stage.say("Karte gewechselt: Eifel")
            closeLibraryMessage(stage.library, stage.messages, old)
        }
        rule.onNodeWithText("Karte gewechselt: Eifel").assertIsDisplayed()
    }
}
