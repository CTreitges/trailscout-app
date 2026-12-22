package de.ctreitges.locuscraft.recording

import de.ctreitges.locuscraft.library.TrackState
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Review-Befund 6: Ohne Standort-Erlaubnis (entzogen, Prozess beendet) darf der Dienst nicht in den Vordergrund. Bisher
 * machte er dann aus jedem Befehl eine Pause — „Stopp“ blieb wirkungslos, der Speichern-Bildschirm kam nie.
 * Erwartet: Stopp beendet (Speichern-Bildschirm), Pause/Neustart pausieren; die Zeit ohne Punkte zählt nicht mit.
 */
class WithoutForegroundTest {
    private val t0 = 1_000_000L
    private val recording = RecordingRules.start(t0, RecordingProfile.WALK, "Runde")

    @Test
    fun stopWithoutPermissionStopsTheRecording() {
        val lastPoint = t0 + 60_000
        val result = RecordingRules.withoutForeground(RecordingService.ACTION_STOP, recording, lastPoint, t0 + 600_000)
        assertEquals(TrackState.STOPPED, result.state)
        assertEquals(60_000L, result.activeMillis) // bis zum letzten Punkt, nicht bis jetzt
        assertEquals(lastPoint, result.endedAtMillis)
    }

    @Test
    fun stopWhilePausedStopsToo() {
        val paused = RecordingRules.pause(recording, t0 + 30_000)
        val result = RecordingRules.withoutForeground(RecordingService.ACTION_STOP, paused, t0 + 30_000, t0 + 600_000)
        assertEquals(TrackState.STOPPED, result.state)
        assertEquals(30_000L, result.activeMillis)
    }

    @Test
    fun pauseAndRestartStillPause() {
        for (action in listOf(RecordingService.ACTION_PAUSE, RecordingService.ACTION_RESTORE)) {
            val result = RecordingRules.withoutForeground(action, recording, t0 + 60_000, t0 + 600_000)
            assertEquals(action, TrackState.PAUSED, result.state)
            assertEquals(action, 60_000L, result.activeMillis)
        }
    }

    @Test
    fun resumeWithoutPermissionStaysPaused() {
        val paused = RecordingRules.pause(recording, t0 + 30_000)
        assertEquals(paused, RecordingRules.withoutForeground(RecordingService.ACTION_RESUME, paused, t0 + 30_000, t0 + 600_000))
    }
}
