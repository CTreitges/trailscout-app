package de.ctreitges.locuscraft.ui

import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.recording.AliveMark
import de.ctreitges.locuscraft.recording.RecordingProblem
import de.ctreitges.locuscraft.recording.RecordingProfile
import de.ctreitges.locuscraft.recording.RecordingRules
import de.ctreitges.locuscraft.recording.RecordingStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Anzeige einer Aufzeichnung, die laut Datenbank läuft, während der Dienst steht (Prüfer TF-REC): Bisher zählte die
 * Dauer weiter und der Knopf hieß „Pause“.
 */
class RecordingUiStateTest {
    private val minute = 60_000L
    private val t0 = 1_700_000_000_000L
    private val track = RecordingRules.start(t0, RecordingProfile.WALK, "Runde").copy(id = 7)
    private val points = listOf(TrackPointEntity(trackId = 7, lat = 50.0, lon = 7.0, timeMillis = t0 + 12 * minute, altitudeM = null, segment = 0))

    private fun shown(problem: RecordingProblem?, precise: Boolean = true, locationOn: Boolean = true, freshFix: Boolean = true) =
        recordingUi(track, points, t0 + 40 * minute, RecordingStatus(problem), precise, locationOn, freshFix) as RecordingUi.Active

    @Test
    fun runningRecordingCountsOn() {
        val ui = shown(null)
        assertEquals(40 * minute, ui.values.durationMillis)
        assertFalse(ui.paused)
        assertTrue(shown(null, freshFix = false).waitingForGps)
    }

    @Test
    fun standingRecordingStopsTheClockAtTheLastPoint() {
        for (problem in listOf(RecordingProblem.STANDS, RecordingProblem.INTERRUPTED)) {
            val ui = shown(problem, freshFix = false)
            assertEquals(12 * minute, ui.values.durationMillis)
            assertTrue(ui.paused)
            assertFalse(ui.waitingForGps)
            assertEquals(problem, ui.problem)
        }
    }

    /** Rast vor dem Abbruch (F19): Der Dienst lebte bis Minute 17, der letzte Punkt kam in Minute 12. */
    @Test
    fun standingRecordingShowsTheTimeUpToTheCrash() {
        val status = RecordingStatus(RecordingProblem.STANDS, mark = AliveMark(7, t0, t0 + 17 * minute))
        val ui = recordingUi(track, points, t0 + 40 * minute, status, precise = true, locationOn = true, freshFix = false) as RecordingUi.Active
        assertEquals(17 * minute, ui.values.durationMillis)
        assertTrue(ui.paused)
    }

    /** Die gezeigte Ursache ist eine andere, die Uhr steht trotzdem. */
    @Test
    fun clockStandsEvenWhenAnotherCauseIsShown() {
        val ui = shown(RecordingProblem.STANDS, precise = false)
        assertEquals(RecordingProblem.PERMISSION_MISSING, ui.problem)
        assertEquals(12 * minute, ui.values.durationMillis)
    }

    @Test
    fun finishedOrMissingRecordingShowsNothing() {
        val stopped = RecordingRules.stop(track, t0 + minute)
        for (t in listOf(null, stopped)) {
            assertEquals(RecordingUi.Idle, recordingUi(t, points, t0, RecordingStatus(null), precise = true, locationOn = true, freshFix = true))
        }
    }

    @Test
    fun screenStaysOnOnlyWithTheSwitchAndWhileRecording() {
        assertTrue(keepsScreenOn(shown(null), switchedOn = true))
        assertFalse(keepsScreenOn(shown(null), switchedOn = false))
        assertFalse(keepsScreenOn(shown(RecordingProblem.STANDS), switchedOn = true))
        assertFalse(keepsScreenOn(RecordingUi.Idle, switchedOn = true))
    }
}
