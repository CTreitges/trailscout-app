package de.ctreitges.locuscraft.ui

import de.ctreitges.locuscraft.guide.Announcer
import de.ctreitges.locuscraft.guide.VoiceStatus
import de.ctreitges.locuscraft.navigation.Announcement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import androidx.test.ext.junit.runners.AndroidJUnit4

/** Test-Ansage in den Einstellungen (M3b Teil 3, Review PR #30). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class VoiceTestControllerTest {
    private class FakeVoice : Announcer {
        val said = mutableListOf<String>()
        var shutDown = false
        override fun say(announcements: List<Announcement>) {
            said += announcements.map { it.text }
        }
        override fun shutdown() {
            shutDown = true
        }
    }

    private val made = mutableListOf<FakeVoice>()
    private val callbacks = mutableListOf<(VoiceStatus) -> Unit>()

    /** Attrappe: [immediately] = Zustand schon im Konstruktor melden, wie Android ohne Sprach-Engine (dispatchOnInit ERROR). */
    private fun controller(immediately: VoiceStatus? = null) = VoiceTestController { onStatus ->
        callbacks += onStatus
        immediately?.let(onStatus)
        FakeVoice().also { made += it }
    }

    /**
     * Review PR #30: ohne Sprach-Engine meldet TextToSpeech MISSING noch im Konstruktor — vorher stürzte die App ab
     * (lateinit-Stimme gelesen, bevor sie zugewiesen war).
     */
    @Test
    fun voiceMissingAlreadyWhileCreatingShowsMissingInsteadOfCrashing() {
        val c = controller(immediately = VoiceStatus.MISSING)
        c.test("Hallo")
        assertEquals(VoiceStatus.MISSING, c.status)
        assertEquals(listOf("Hallo"), made.single().said)
    }

    @Test
    fun secondTapReusesTheReadyVoice() {
        val c = controller()
        c.test("eins")
        assertEquals(VoiceStatus.STARTING, c.status)
        callbacks.single()(VoiceStatus.READY)
        c.test("zwei")
        assertEquals(VoiceStatus.READY, c.status)
        assertEquals(listOf("eins", "zwei"), made.single().said)
    }

    /** Review PR #30: nach „keine deutsche Stimme“ versucht der nächste Tipp eine neue Stimme (Stimme inzwischen geladen). */
    @Test
    fun tapAfterMissingTriesAFreshVoice() {
        val c = controller()
        c.test("eins")
        callbacks.single()(VoiceStatus.MISSING)
        c.test("zwei")
        assertEquals(2, made.size)
        assertEquals(true, made[0].shutDown)
        assertEquals(listOf("zwei"), made[1].said)
        assertEquals(VoiceStatus.STARTING, c.status)
    }

    @Test
    fun lateStatusOfAReleasedVoiceIsIgnored() {
        val c = controller()
        c.test("eins")
        c.stop()
        assertEquals(true, made.single().shutDown)
        callbacks.single()(VoiceStatus.READY)
        assertNull(c.status)
    }
}
