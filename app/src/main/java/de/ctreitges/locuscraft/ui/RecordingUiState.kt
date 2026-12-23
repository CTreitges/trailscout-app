package de.ctreitges.locuscraft.ui

import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.library.TrackState
import de.ctreitges.locuscraft.recording.LiveValues
import de.ctreitges.locuscraft.recording.RecordingRules
import de.ctreitges.locuscraft.recording.RecordingStatus

/**
 * Was Karte und große Anzeige von der Aufzeichnung zeigen. Steht der Dienst, obwohl die Datenbank „läuft“ sagt
 * ([RecordingRules.standsSince]), bleibt die Uhr beim Abbruch stehen und der Knopf bietet „Fortsetzen“ an.
 */
fun recordingUi(
    track: TrackEntity?,
    points: List<TrackPointEntity>,
    nowMillis: Long,
    status: RecordingStatus,
    precise: Boolean,
    locationOn: Boolean,
    freshFix: Boolean,
): RecordingUi {
    if (track == null || (track.state != TrackState.RECORDING && track.state != TrackState.PAUSED)) return RecordingUi.Idle
    val standsSince = RecordingRules.standsSince(track, status.problem, points.lastOrNull()?.timeMillis, nowMillis, status.mark)
    val paused = track.state == TrackState.PAUSED || standsSince != null
    return RecordingUi.Active(
        values = LiveValues.of(track, points, standsSince ?: nowMillis),
        paused = paused,
        waitingForGps = !paused && (points.isEmpty() || !freshFix),
        problem = RecordingRules.problem(track, status.problem, precise, locationOn),
        gap = status.gap,
    )
}

/** Bildschirm wach halten: nur mit dem Schalter in den Einstellungen und nur, solange wirklich aufgezeichnet wird. */
fun keepsScreenOn(recording: RecordingUi, switchedOn: Boolean): Boolean =
    switchedOn && recording is RecordingUi.Active && !recording.paused
