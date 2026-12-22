package de.ctreitges.locuscraft.recording

import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.library.TrackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Die Aufzeichnung endet nie still (TF-REC, Befunde V1, M1, V3, V13, V14, S5). Bisher machte ein verweigerter Neustart
 * aus der Aufzeichnung eine gewöhnliche Pause: Beim Öffnen blieb sie stehen, obwohl die Benachrichtigung das
 * Fortsetzen versprach. Speicherfehler, ausgeschalteter Standort und fehlende Erlaubnis hatten keinen Zustand.
 */
class RecordingResumeTest {
    private val minute = 60_000L
    private val t0 = 1_700_000_000_000L
    private val lastPoint = t0 + 12 * minute
    private val opened = t0 + 40 * minute
    private val recording = RecordingRules.start(t0, RecordingProfile.WALK, "Runde").copy(id = 7)

    private fun refused(track: TrackEntity = recording, last: Long? = lastPoint) =
        RecordingRules.withoutForeground(RecordingService.ACTION_RESTORE, track, last, t0 + 20 * minute)

    private fun point(time: Long, segment: Int = 0) = TrackPointEntity(trackId = 7, lat = 50.0, lon = 7.0, timeMillis = time, altitudeM = null, segment = segment)

    // Zwangspause und Fortsetzen

    @Test
    fun interruptedRecordingResumesOnOpeningWithNewSegmentAndGap() {
        val interrupted = refused()
        assertEquals(TrackState.PAUSED, interrupted.state)
        assertEquals(lastPoint, RecordingRules.interruptedSince(interrupted))

        val reopened = RecordingRules.reopen(interrupted, lastPoint, opened)
        assertEquals(TrackState.RECORDING, reopened.track.state)
        assertEquals(RecordingGap(lastPoint, opened), reopened.gap)
        assertEquals(1, RecordingRules.restore(reopened.track, point(lastPoint)).segment)
        // Die 28 min Lücke zählen nicht als Bewegungszeit.
        assertEquals(13 * minute, RecordingRules.activeMillis(reopened.track, opened + minute))
        assertNull(RecordingRules.interruptedSince(reopened.track))
    }

    @Test
    fun pauseByTheUserStaysPaused() {
        val paused = RecordingRules.pause(recording, lastPoint)
        assertEquals(Reopened(paused, null), RecordingRules.reopen(paused, lastPoint, opened))
        // Auch ein verweigerter Neustart macht aus der eigenen Pause keine Unterbrechung.
        assertEquals(paused, refused(paused))
        assertNull(RecordingRules.interruptedSince(refused(paused)))
    }

    @Test
    fun pauseTappedWithoutForegroundIsAPauseByTheUser() {
        val paused = RecordingRules.withoutForeground(RecordingService.ACTION_PAUSE, recording, lastPoint, opened)
        assertEquals(TrackState.PAUSED, paused.state)
        assertNull(RecordingRules.interruptedSince(paused))
    }

    @Test
    fun processDeathWithoutRestartAlsoLeavesAGap() {
        // Android hat den Dienst gar nicht neu gestartet: In der Datenbank steht noch RECORDING.
        val reopened = RecordingRules.reopen(recording, lastPoint, opened)
        assertEquals(TrackState.RECORDING, reopened.track.state)
        assertEquals(RecordingGap(lastPoint, opened), reopened.gap)
        assertEquals(12 * minute, RecordingRules.activeMillis(reopened.track, opened))
        assertEquals(1, RecordingRules.restore(reopened.track, point(lastPoint)).segment)
    }

    @Test
    fun shortRestartContinuesTheSameSegmentWithoutMessage() {
        val now = lastPoint + 59_000
        val reopened = RecordingRules.reopen(recording, lastPoint, now)
        assertEquals(Reopened(recording, null), reopened)
        assertEquals(0, RecordingRules.restore(reopened.track, point(lastPoint)).segment)
    }

    @Test
    fun shortInterruptionResumesWithoutMessage() {
        val reopened = RecordingRules.reopen(refused(), lastPoint, lastPoint + 59_000)
        assertEquals(TrackState.RECORDING, reopened.track.state)
        assertNull(reopened.gap)
    }

    @Test
    fun withoutAnyPointTheGapStartsAtTheStart() {
        val interrupted = refused(last = null)
        assertEquals(t0, RecordingRules.interruptedSince(interrupted))
        assertEquals(0L, interrupted.activeMillis)
        assertEquals(RecordingGap(t0, opened), RecordingRules.reopen(interrupted, null, opened).gap)
    }

    @Test
    fun gapStartsAtTheLastResumeWhenNoPointFollowed() {
        val resumedAt = t0 + 15 * minute
        val resumed = RecordingRules.resume(RecordingRules.pause(recording, lastPoint), resumedAt)
        val interrupted = refused(resumed)
        assertEquals(resumedAt, RecordingRules.interruptedSince(interrupted))
        assertEquals(12 * minute, interrupted.activeMillis)
    }

    @Test
    fun pointFromAFastGpsClockDoesNotMoveTheGapIntoTheFuture() {
        val now = lastPoint - 3_000
        assertEquals(Reopened(recording, null), RecordingRules.reopen(recording, lastPoint, now))
    }

    @Test
    fun stoppedRecordingIsNotReopened() {
        val stopped = RecordingRules.stop(recording, lastPoint)
        assertEquals(Reopened(stopped, null), RecordingRules.reopen(stopped, lastPoint, opened))
        assertNull(RecordingRules.interruptedSince(stopped))
    }

    @Test
    fun stoppingAnInterruptedRecordingEndsIt() {
        val stopped = RecordingRules.stop(refused(), opened)
        assertEquals(TrackState.STOPPED, stopped.state)
        assertEquals(opened, stopped.endedAtMillis)
        assertEquals(12 * minute, stopped.activeMillis)
    }

    // Erlaubnis weg

    private fun problem(track: TrackEntity?, service: RecordingProblem? = null, precise: Boolean = true, locationOn: Boolean = true) =
        RecordingRules.problem(track, service, precise, locationOn)

    @Test
    fun missingPermissionIsTheReasonAndOffersToAllow() {
        for (track in listOf(recording, refused())) {
            val problem = problem(track, precise = false, locationOn = false)
            assertEquals(RecordingProblem.PERMISSION_MISSING, problem)
            assertEquals(ProblemAction.ALLOW_LOCATION, problem?.action)
        }
    }

    @Test
    fun interruptedRecordingIsNamedAsSuch() {
        assertEquals(RecordingProblem.INTERRUPTED, problem(refused()))
        assertNull(problem(RecordingRules.pause(recording, lastPoint)))
    }

    // Standort aus

    @Test
    fun locationSwitchedOffIsAProblemOnlyWhileRecording() {
        val problem = problem(recording, locationOn = false)
        assertEquals(RecordingProblem.LOCATION_OFF, problem)
        assertEquals(ProblemAction.LOCATION_SETTINGS, problem?.action)
        assertEquals(RecordingProblem.LOCATION_OFF, RecordingHealth(locationOff = true).problem)
        assertNull(problem(RecordingRules.pause(recording, lastPoint), locationOn = false))
        assertNull(problem(recording))
    }

    // Schreibfehler, voller Speicher

    @Test
    fun fullStorageIsToldApartFromOtherWriteErrors() {
        val plenty = 5_000_000_000L
        val full = IllegalStateException("insert", RuntimeException("Error code: 13, message: database or disk is full"))
        assertEquals(RecordingProblem.STORAGE_FULL, RecordingRules.writeProblem(full, plenty))
        assertEquals(RecordingProblem.STORAGE_FULL, RecordingRules.writeProblem(RuntimeException("disk I/O error"), 1_000_000))
        assertEquals(RecordingProblem.WRITE_FAILED, RecordingRules.writeProblem(RuntimeException("disk I/O error"), plenty))
    }

    @Test
    fun writeErrorReachesTheMapAndWinsOverGpsProblems() {
        val health = RecordingHealth(write = RecordingProblem.STORAGE_FULL, locationOff = true, storageLow = true)
        assertEquals(RecordingProblem.STORAGE_FULL, health.problem)
        assertEquals(RecordingProblem.STORAGE_FULL, problem(recording, service = health.problem, locationOn = false))
        assertEquals(RecordingProblem.STORAGE_LOW, RecordingHealth(storageLow = true).problem)
        assertEquals(RecordingProblem.NO_GPS, RecordingHealth(noGps = true, storageLow = true).problem)
        assertNull(RecordingHealth().problem)
    }

    @Test
    fun failedTapIsReportedEvenWhilePausedOrNotStarted() {
        val paused = RecordingRules.pause(recording, lastPoint)
        val failed = RecordingHealth(command = RecordingProblem.COMMAND_FAILED, storageLow = true).problem
        assertEquals(RecordingProblem.COMMAND_FAILED, problem(paused, service = failed))
        assertEquals(RecordingProblem.START_FAILED, problem(null, service = RecordingProblem.START_FAILED))
        assertEquals(RecordingProblem.PERMISSION_MISSING, problem(null, service = RecordingProblem.PERMISSION_MISSING))
        assertNull(problem(null))
        // Der Speichern-Bildschirm hat seine eigene Meldung.
        assertNull(problem(RecordingRules.stop(recording, lastPoint), service = RecordingProblem.COMMAND_FAILED))
    }

    @Test
    fun failedTapDoesNotHideWhyNothingIsRecorded() {
        // Review TF-REC: Nach einer gescheiterten Pause verdeckte „ließ sich nicht speichern“ den ausgeschalteten Standort.
        val command = RecordingProblem.COMMAND_FAILED
        assertEquals(RecordingProblem.STORAGE_FULL, RecordingHealth(command = command, write = RecordingProblem.STORAGE_FULL).problem)
        assertEquals(RecordingProblem.LOCATION_OFF, RecordingHealth(command = command, locationOff = true).problem)
        assertEquals(RecordingProblem.NO_GPS, RecordingHealth(command = command, noGps = true).problem)
        assertEquals(RecordingProblem.LOCATION_OFF, problem(recording, service = command, locationOn = false))
        assertEquals(RecordingProblem.LOCATION_OFF, problem(recording, service = RecordingProblem.STORAGE_LOW, locationOn = false))
    }

    @Test
    fun failedTapIsForgottenOnceTheTrackIsSaved() {
        // Review TF-REC: Die Meldung stand nach dem Speichern weiter in der Statuszeile.
        assertNull(problem(null, service = RecordingProblem.COMMAND_FAILED))
        assertNull(problem(null, service = RecordingProblem.STANDS))
    }

    // Fortsetzen beim Öffnen scheitert an der Datenbank: In der DB steht noch RECORDING, es zeichnet aber niemand auf.

    @Test
    fun standingRecordingStopsTheClockAndOffersToResume() {
        for (service in listOf(RecordingProblem.STANDS, RecordingProblem.INTERRUPTED)) {
            val since = RecordingRules.standsSince(recording, service, lastPoint, opened)
            assertEquals(service.name, lastPoint, since)
            // Die Dauer bleibt bei 12 min stehen, statt mit der Uhr auf 40 min zu laufen.
            assertEquals(12 * minute, LiveValues.of(recording, emptyList(), since!!).durationMillis)
            assertEquals(ProblemAction.RESUME, problem(recording, service = service)?.action)
        }
        assertEquals(RecordingProblem.STANDS, problem(recording, service = RecordingProblem.STANDS, locationOn = false))
    }

    @Test
    fun runningOrPausedRecordingDoesNotStand() {
        assertNull(RecordingRules.standsSince(recording, null, lastPoint, opened))
        assertNull(RecordingRules.standsSince(recording, RecordingProblem.COMMAND_FAILED, lastPoint, opened))
        assertNull(RecordingRules.standsSince(RecordingRules.pause(recording, lastPoint), RecordingProblem.STANDS, lastPoint, opened))
    }

    @Test
    fun pauseOrStopWhileNobodyRecordsDoesNotCountTheDeadTime() {
        for (action in listOf(RecordingService.ACTION_PAUSE, RecordingService.ACTION_STOP)) {
            val ended = RecordingRules.end(action, recording, recordingHere = false, lastPoint, opened)
            assertEquals(action, 12 * minute, ended.activeMillis)
            val running = RecordingRules.end(action, recording, recordingHere = true, lastPoint, opened)
            assertEquals(action, 40 * minute, running.activeMillis)
        }
    }
}
