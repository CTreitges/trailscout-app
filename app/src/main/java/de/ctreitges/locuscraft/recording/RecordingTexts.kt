package de.ctreitges.locuscraft.recording

import androidx.annotation.StringRes
import de.ctreitges.locuscraft.R
import java.time.Instant
import java.time.ZoneId

/** Texte zu [RecordingProblem], [ProblemAction] und [RecordingGap]: dieselben auf der Karte und in der Benachrichtigung. */
object RecordingTexts {
    @StringRes
    fun problem(problem: RecordingProblem): Int = when (problem) {
        RecordingProblem.PERMISSION_MISSING -> R.string.rec_problem_permission
        RecordingProblem.INTERRUPTED -> R.string.rec_problem_interrupted
        RecordingProblem.STANDS -> R.string.ride_problem_stands
        RecordingProblem.START_FAILED -> R.string.rec_problem_start
        RecordingProblem.COMMAND_FAILED -> R.string.rec_problem_command
        RecordingProblem.STORAGE_FULL -> R.string.rec_problem_storage_full
        RecordingProblem.WRITE_FAILED -> R.string.rec_problem_write
        RecordingProblem.LOCATION_OFF -> R.string.rec_problem_location_off
        RecordingProblem.NO_GPS -> R.string.rec_problem_no_gps
        RecordingProblem.STORAGE_LOW -> R.string.rec_problem_storage_low
    }

    @StringRes
    fun action(action: ProblemAction): Int = when (action) {
        ProblemAction.ALLOW_LOCATION -> R.string.rec_action_allow
        ProblemAction.LOCATION_SETTINGS -> R.string.rec_action_location_on
        ProblemAction.STORAGE_SETTINGS -> R.string.rec_action_storage
        ProblemAction.RESUME -> R.string.rec_action_resume
    }

    /** Anfang und Ende der Lücke: „10:12“ und „10:40“, über Mitternacht hinweg mit Datum. */
    fun gapTimes(gap: RecordingGap, zone: ZoneId = ZoneId.systemDefault()): Pair<String, String> {
        fun day(millis: Long) = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
        val sameDay = day(gap.fromMillis) == day(gap.toMillis)
        fun text(millis: Long) = if (sameDay) LiveFormat.time(millis, zone) else LiveFormat.dateTime(millis, zone)
        return text(gap.fromMillis) to text(gap.toMillis)
    }
}
