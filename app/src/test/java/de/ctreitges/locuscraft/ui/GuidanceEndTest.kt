package de.ctreitges.locuscraft.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.guide.NavState
import de.ctreitges.locuscraft.guide.NavigationHub
import de.ctreitges.locuscraft.navigation.GuidanceView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Abnahme F6: „Ohne Abbiege-Ansagen …“ stand noch da, nachdem die Navigation beendet war. Geprüft an den echten Meldungen der App. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class GuidanceEndTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun text(id: Int) = context.getString(id)
    private val noTurns = text(R.string.match_different_way)
    private var shown by mutableStateOf<ShownNotice?>(null)
    private lateinit var messages: MapMessages

    private fun guiding(finished: Boolean = false) = NavState(
        GuidanceView(
            isTrack = true, title = null, line = emptyList(), lineVersion = 0, nextTurn = null, remainingM = 401.0, remainingS = null,
            off = false, offsetM = 3.0, rerouting = false, beeline = null, finished = finished, waitingForFix = false,
        ),
    )

    @Before
    fun start() {
        NavigationHub.publish(null)
        rule.runOnUiThread { messages = KeptMessages.of(rule.activity).messages }
        rule.setContent { shown = messages.shown(NoticeConditions()) }
    }

    @After
    fun reset() = NavigationHub.publish(null)

    private fun publish(state: NavState?) {
        rule.runOnIdle { NavigationHub.publish(state) }
        rule.waitForIdle()
    }

    private fun standing(): String? {
        rule.waitForIdle()
        return shown?.message?.text
    }

    /** Wie beim Start: Die Meldung kommt, bevor der Dienst seinen ersten Stand meldet. */
    private fun startWithoutTurns() {
        rule.runOnIdle { messages.say(noTurns, whileGuided = true) }
        assertEquals(noTurns, standing())
        publish(guiding())
        assertEquals("steht während der Navigation", noTurns, standing())
    }

    @Test
    fun theHintGoesWhenTheNavigationIsStopped() {
        startWithoutTurns()
        publish(null) // so enden „Navigation beenden“ und die Benachrichtigung
        assertNull(standing())
    }

    @Test
    fun theHintGoesOnArrival() {
        startWithoutTurns()
        publish(guiding(finished = true))
        assertNull(standing())
    }

    /** „Erst die Navigation beenden.“ kommt auch, solange „Ziel erreicht“ noch offen ist. */
    @Test
    fun aHintGivenAfterArrivalGoesWhenTheArrivalIsClosed() {
        startWithoutTurns()
        publish(guiding(finished = true))
        val blocked = text(R.string.shell_blocked_navigating)
        rule.runOnIdle { messages.say(blocked, whileGuided = true) }
        assertEquals(blocked, standing())
        publish(null)
        assertNull(standing())
    }

    @Test
    fun otherMessagesStay() {
        startWithoutTurns()
        val other = text(R.string.quick_point_no_fix)
        rule.runOnIdle { messages.say(other) }
        publish(null)
        assertEquals(other, standing())
    }

    /** Der Hinweis zur Benachrichtigung steht beim Start unter dem anderen; er gilt auch danach. */
    @Test
    fun onlyItsOwnPartGoesFromAJointMessage() {
        val refused = text(R.string.first_notify_refused)
        rule.runOnIdle {
            messages.say(noTurns, whileGuided = true)
            messages.say(refused, keepStanding = true)
        }
        publish(guiding())
        assertEquals("$noTurns\n$refused", standing())
        publish(null)
        assertEquals(refused, standing())
    }

    @Test
    fun theNextNavigationKeepsItsOwnHint() {
        startWithoutTurns()
        publish(null)
        startWithoutTurns()
        publish(guiding(finished = true))
        assertNull(standing())
        startWithoutTurns() // gleich nach der Ankunft
    }
}
