package de.ctreitges.locuscraft.recording

import de.ctreitges.locuscraft.library.TrackActivity
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.library.TrackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecordingRulesTest {
    private val t0 = 1_000_000L

    private fun point(timeMillis: Long, segment: Int) =
        TrackPointEntity(id = 3, trackId = 7, lat = 50.0, lon = 7.0, timeMillis = timeMillis, altitudeM = 400.0, segment = segment)

    @Test
    fun startUsesProfileAsActivityAndCountsFromNow() {
        val track = RecordingRules.start(t0, RecordingProfile.BIKE, "Runde")
        assertEquals(TrackState.RECORDING, track.state)
        assertEquals(TrackActivity.BIKE, track.activity)
        assertEquals(5_000L, RecordingRules.activeMillis(track, t0 + 5_000))
    }

    @Test
    fun pauseDoesNotCountAsMovingTime() {
        var track = RecordingRules.start(t0, RecordingProfile.WALK, "x")
        track = RecordingRules.pause(track, t0 + 60_000) // 1 min gelaufen
        assertEquals(TrackState.PAUSED, track.state)
        assertEquals(60_000L, RecordingRules.activeMillis(track, t0 + 600_000)) // 9 min Pause zählen nicht
        track = RecordingRules.resume(track, t0 + 600_000)
        assertEquals(TrackState.RECORDING, track.state)
        track = RecordingRules.stop(track, t0 + 630_000) // 30 s weiter
        assertEquals(TrackState.STOPPED, track.state)
        assertEquals(90_000L, track.activeMillis)
        assertNull(track.resumedAtMillis)
        assertEquals(t0 + 630_000, track.endedAtMillis)
    }

    @Test
    fun stopWhilePausedKeepsMovingTime() {
        var track = RecordingRules.start(t0, RecordingProfile.WALK, "x")
        track = RecordingRules.pause(track, t0 + 10_000)
        track = RecordingRules.stop(track, t0 + 99_000)
        assertEquals(10_000L, track.activeMillis)
    }

    @Test
    fun repeatedCommandsChangeNothing() {
        val recording = RecordingRules.start(t0, RecordingProfile.WALK, "x")
        assertEquals(recording, RecordingRules.resume(recording, t0 + 5))
        val paused = RecordingRules.pause(recording, t0 + 10)
        assertEquals(paused, RecordingRules.pause(paused, t0 + 20))
        val saved = paused.copy(state = TrackState.SAVED)
        assertEquals(saved, RecordingRules.stop(saved, t0 + 30))
    }

    @Test
    fun resumeAfterStopContinuesRecording() {
        var track = RecordingRules.start(t0, RecordingProfile.WALK, "x")
        track = RecordingRules.stop(track, t0 + 1_000)
        track = RecordingRules.resume(track, t0 + 5_000)
        assertEquals(TrackState.RECORDING, track.state)
        assertNull(track.endedAtMillis)
        assertEquals(3_000L, RecordingRules.activeMillis(track, t0 + 7_000))
    }

    @Test
    fun restartActionPerState() {
        val track = RecordingRules.start(t0, RecordingProfile.WALK, "x")
        assertEquals(RestartAction.RESUME_RECORDING, RecordingRules.restartAction(track))
        assertEquals(RestartAction.SHOW_PAUSED, RecordingRules.restartAction(RecordingRules.pause(track, t0 + 1)))
        assertEquals(RestartAction.STOP_SERVICE, RecordingRules.restartAction(RecordingRules.stop(track, t0 + 1)))
        assertEquals(RestartAction.STOP_SERVICE, RecordingRules.restartAction(track.copy(state = TrackState.SAVED)))
        assertEquals(RestartAction.STOP_SERVICE, RecordingRules.restartAction(null))
    }

    @Test
    fun processDeathMidSegmentKeepsSegmentAndFilterReference() {
        val track = RecordingRules.start(t0, RecordingProfile.BIKE, "x").copy(id = 7)
        val state = RecordingRules.restore(track, point(t0 + 9_000, segment = 2))
        assertEquals(7L, state.trackId)
        assertEquals(RecordingProfile.BIKE, state.profile)
        assertEquals(2, state.segment)
        assertEquals(Sample(50.0, 7.0, t0 + 9_000, null, 400.0), state.last)
    }

    @Test
    fun withoutPointsStartsAtSegmentZero() {
        val track = RecordingRules.start(t0, RecordingProfile.WALK, "x").copy(id = 7)
        val state = RecordingRules.restore(track, null)
        assertEquals(0, state.segment)
        assertNull(state.last)
    }

    /** Regression (Review): Prozessende nach „Weiter“, bevor der erste neue Punkt geschrieben war. */
    @Test
    fun afterPauseNewSegmentIsDerivedFromDatabaseAlone() {
        var track = RecordingRules.start(t0, RecordingProfile.WALK, "x").copy(id = 7)
        track = RecordingRules.pause(track, t0 + 60_000)
        track = RecordingRules.resume(track, t0 + 600_000)
        // letzter Punkt vor der Pause; der Dienst kennt nach dem Prozessende nur Track und Punkt aus der DB
        val state = RecordingRules.restore(track, point(t0 + 59_000, segment = 0))
        assertEquals(1, state.segment)
        assertNull("neuer Abschnitt ohne Filterbezug", state.last)
    }

    /** Regression (Review): zweites „Weiter“ bei laufender Aufzeichnung darf keinen neuen Abschnitt beginnen. */
    @Test
    fun secondResumeWhileRecordingStaysInSegment() {
        var track = RecordingRules.start(t0, RecordingProfile.WALK, "x").copy(id = 7)
        track = RecordingRules.pause(track, t0 + 60_000)
        track = RecordingRules.resume(track, t0 + 600_000)
        val firstAfterResume = point(t0 + 603_000, segment = 1)
        track = RecordingRules.resume(track, t0 + 610_000) // ändert nichts
        assertEquals(1, RecordingRules.restore(track, firstAfterResume).segment)
    }

    @Test
    fun gpsTimeSlightlyBeforeResumeIsNotAPause() {
        val track = RecordingRules.start(t0, RecordingProfile.WALK, "x").copy(id = 7)
        val justBefore = point(t0 - RecordingRules.CLOCK_TOLERANCE_MS + 1, segment = 0)
        assertEquals(0, RecordingRules.restore(track, justBefore).segment)
    }

    /** Regression (Review): verweigerter Neustart pausiert am letzten Punkt — die Zwangspause zählt nicht. */
    @Test
    fun pauseAtLastPointExcludesDowntime() {
        val track = RecordingRules.start(t0, RecordingProfile.WALK, "x")
        val paused = RecordingRules.pause(track, t0 + 120_000) // letzter Punkt 2 min nach Start
        assertEquals(120_000L, RecordingRules.activeMillis(paused, t0 + 10 * 3_600_000L))
        val resumed = RecordingRules.resume(paused, t0 + 10 * 3_600_000L)
        assertEquals(1, RecordingRules.restore(resumed.copy(id = 7), point(t0 + 120_000, segment = 0)).segment)
    }

    @Test
    fun pointGetsTrackAndSegment() {
        val state = RecorderState(trackId = 4, profile = RecordingProfile.WALK, segment = 3, last = null)
        val p = RecordingRules.point(state, Sample(50.1, 7.2, t0, 4f, 321.0))
        assertEquals(TrackPointEntity(trackId = 4, lat = 50.1, lon = 7.2, timeMillis = t0, altitudeM = 321.0, segment = 3), p)
    }

    @Test
    fun saveTakesInputsAndKeepsStartNameWhenBlank() {
        val track = RecordingRules.stop(RecordingRules.start(t0, RecordingProfile.WALK, "Aufzeichnung 1"), t0 + 5)
        val form = RecordingRules.saveForm(track, "Meine Tracks")
        assertEquals(SaveForm("Aufzeichnung 1", "", TrackActivity.WALK, "Meine Tracks"), form)

        val saved = RecordingRules.save(track, SaveForm("  Eifel-Runde ", " schön ", TrackActivity.BIKE, "x"), folderId = 9)
        assertEquals("Eifel-Runde", saved.name)
        assertEquals("schön", saved.description)
        assertEquals(TrackActivity.BIKE, saved.activity)
        assertEquals(9L, saved.folderId)
        assertEquals(TrackState.SAVED, saved.state)

        assertEquals("Aufzeichnung 1", RecordingRules.save(track, form.copy(name = "   "), null).name)
    }
}
