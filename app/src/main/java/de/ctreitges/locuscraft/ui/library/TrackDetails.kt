package de.ctreitges.locuscraft.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.library.TrackActivity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackKind
import de.ctreitges.locuscraft.library.TrackSummary
import de.ctreitges.locuscraft.planner.PlanFormat
import de.ctreitges.locuscraft.recording.LiveFormat
import kotlin.math.roundToInt

/**
 * „566 m · 0:07:12 · 01.12.2026 22:50“; Länge/Dauer erst, wenn berechnet. Geplante Routen beginnen mit „Geplante
 * Route“ und nennen geschätzte Dauer und Anstieg: „Geplante Route · 12,3 km · ca. 3 h 10 min · 420 m bergauf · …“.
 * Das Datum fehlt, wenn der Name es schon trägt („Aufzeichnung 01.12.2026 14:02“, App-Prüfung F3).
 */
@Composable
internal fun trackDetails(track: TrackEntity, summary: TrackSummary?): String {
    val values = when {
        summary == null -> null
        // Gleiche Wörter und Rundung wie im Planer (planner_summary, PlanState.Ready.totalM), Review PR #15.
        track.kind == TrackKind.ROUTE -> stringResource(
            R.string.planner_summary,
            PlanFormat.distance(summary.lengthM.roundToInt()),
            PlanFormat.duration((summary.durationMillis / 1000).toInt()),
            track.plannedAscentM ?: 0,
        )
        else -> "${LiveFormat.distance(summary.lengthM)} · ${LiveFormat.duration(summary.durationMillis)}"
    }
    val label = if (track.kind == TrackKind.ROUTE) stringResource(R.string.library_route) else null
    val start = track.startedAtMillis
    return detailLine(label, values, track.name, LiveFormat.dateTime(start), LiveFormat.isoDateTime(start))
}

/**
 * Teile mit „ · “ verbinden; [date] nur, wenn [name] dieses Datum nicht schon trägt — in [date] selbst oder einer
 * anderen Schreibweise aus [sameDate] („2026-11-30 23:19“ bei eingelesenen Tracks).
 */
internal fun detailLine(label: String?, values: String?, name: String, date: String, vararg sameDate: String): String {
    val named = (listOf(date) + sameDate).any { name.contains(it) }
    return listOfNotNull(label, values, date.takeUnless { named }).joinToString(" · ")
}

internal fun activityIcon(activity: TrackActivity) = when (activity) {
    TrackActivity.WALK -> R.drawable.ic_hiking
    TrackActivity.BIKE -> R.drawable.ic_directions_bike
}

internal fun activityLabel(activity: TrackActivity) = when (activity) {
    TrackActivity.WALK -> R.string.activity_walk
    TrackActivity.BIKE -> R.string.activity_bike
}
