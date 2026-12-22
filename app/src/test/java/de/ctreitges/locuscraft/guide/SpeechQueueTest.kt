package de.ctreitges.locuscraft.guide

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Review PR #23: frühe Ansagen gingen verloren, Musik wurde zwischen zwei Ansagen wieder laut. */
class SpeechQueueTest {
    @Test
    fun announcementsBeforeTheVoiceIsReadyAreSpokenOnceItIs() {
        val q = SpeechQueue()
        assertTrue(q.offer("Navigation gestartet.").isEmpty())
        assertTrue(q.offer("In 120 Metern links abbiegen.").isEmpty())
        assertEquals(listOf("Navigation gestartet.", "In 120 Metern links abbiegen."), q.becameReady())
        assertEquals(listOf("Jetzt links abbiegen."), q.offer("Jetzt links abbiegen."))
        assertTrue("nichts doppelt", q.becameReady().isEmpty())
    }

    @Test
    fun onlyTheNewestWaitingAnnouncementsAreKept() {
        val q = SpeechQueue()
        (1..8).forEach { q.offer("A$it") }
        assertEquals((4..8).map { "A$it" }, q.becameReady())
    }

    @Test
    fun withoutVoiceNothingPilesUp() {
        val q = SpeechQueue()
        q.offer("A")
        q.unavailable()
        assertTrue(q.becameReady().isEmpty())
    }

    @Test
    fun focusIsReleasedOnlyAfterTheLastQueuedAnnouncement() {
        val q = SpeechQueue()
        q.started()
        q.started()
        assertFalse("zweite Ansage steht noch aus", q.finished())
        assertTrue(q.finished())
        assertTrue("zu viele Fertig-Meldungen schaden nicht", q.finished())
    }
}
