package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.recording.LiveFormat
import de.ctreitges.locuscraft.track.Elevation
import de.ctreitges.locuscraft.track.ElevationProfile
import de.ctreitges.locuscraft.track.ProfilePoint
import de.ctreitges.locuscraft.ui.theme.TsPalette
import kotlin.math.roundToInt

/** Zustand des Höhenprofils im Track-Dialog. */
sealed interface ElevationUi {
    data object Loading : ElevationUi
    data object NoHeights : ElevationUi
    data class Ready(val profile: ElevationProfile) : ElevationUi
}

/** Lädt das Profil eines Tracks (Datenbank, dann Rechnung) und zeigt [ElevationContent]. */
@Composable
fun ElevationSection(
    trackId: Long,
    load: suspend () -> ElevationProfile?,
    showClimb: Boolean,
    onPick: (ProfilePoint) -> Unit,
) {
    val state by produceState<ElevationUi>(ElevationUi.Loading, trackId) {
        value = load()?.let { ElevationUi.Ready(it) } ?: ElevationUi.NoHeights
    }
    ElevationContent(state, showClimb, onPick)
}

/**
 * Höhenprofil: Werte als Text (Auf-/Abstieg, höchster/tiefster Punkt), darunter die Kurve über dem Weg. Antippen der
 * Kurve meldet die nächstgelegene Stelle; Vorleser bekommen eine Beschreibung und als Aktion den höchsten Punkt.
 * [showClimb] = false bei geplanten Routen: deren „bergauf“ steht schon in der Zeile darüber (Planer-Wert).
 */
@Composable
fun ElevationContent(state: ElevationUi, showClimb: Boolean, onPick: (ProfilePoint) -> Unit) {
    val style = MaterialTheme.typography.bodyLarge
    when (state) {
        // Review PR #27: Platz der Kurve schon beim Laden freihalten, damit die Knöpfe darunter nicht unter dem Finger
        // wegspringen, wenn das Profil fertig ist.
        ElevationUi.Loading -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.elevation_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.elevation_loading), style = style)
            Spacer(Modifier.height(CHART_HEIGHT))
        }
        ElevationUi.NoHeights -> Text(stringResource(R.string.elevation_none), style = style)
        is ElevationUi.Ready -> {
            val p = state.profile
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.elevation_title), style = MaterialTheme.typography.titleMedium)
                if (showClimb) {
                    Text(stringResource(R.string.elevation_climb, meters(p.ascentM), meters(p.descentM)), style = style)
                } else {
                    Text(stringResource(R.string.elevation_descent, meters(p.descentM)), style = style)
                }
                Text(stringResource(R.string.elevation_extremes, meters(p.highest.altitudeM), meters(p.lowest.altitudeM)), style = style)
                ProfileChart(p, onPick)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(LiveFormat.distance(0.0), style = MaterialTheme.typography.bodyMedium)
                    Text(LiveFormat.distance(p.lengthM), style = MaterialTheme.typography.bodyMedium)
                }
                Text(stringResource(R.string.elevation_tap_hint), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

// Context7: Jetpack Compose — Canvas/DrawScope (drawPath, Stroke) und pointerInput + detectTapGestures(onTap) für
// die Tipp-Position im Element.
@Composable
private fun ProfileChart(profile: ElevationProfile, onPick: (ProfilePoint) -> Unit) {
    val line = MaterialTheme.colorScheme.primary
    val fill = line.copy(alpha = TsPalette.PROFILE_FILL_ALPHA)
    // Review PR #27: Tipp-Erkennung startet nur bei neuem Profil neu; so ruft sie trotzdem die aktuelle Aktion.
    val pick by rememberUpdatedState(onPick)
    val base = MaterialTheme.colorScheme.outline
    val drawn = remember(profile) { profile.forDrawing() }
    val (low, high) = remember(profile) { Elevation.axis(profile) }
    val description = stringResource(
        R.string.elevation_description,
        LiveFormat.distance(profile.lengthM), meters(profile.lowest.altitudeM), meters(profile.highest.altitudeM),
    )
    val highestLabel = stringResource(R.string.elevation_show_highest)
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(CHART_HEIGHT)
            .testTag(CHART_TAG)
            .semantics {
                contentDescription = description
                onClick(highestLabel) { pick(profile.highest); true }
            }
            .pointerInput(profile) {
                detectTapGestures { offset ->
                    val share = (offset.x / size.width).coerceIn(0f, 1f)
                    pick(profile.nearest(share * profile.lengthM))
                }
            },
    ) {
        if (drawn.size < 2 || profile.lengthM <= 0.0) return@Canvas
        val span = (high - low).takeIf { it > 0 } ?: 1.0
        fun at(p: ProfilePoint) = Offset(
            (p.distanceM / profile.lengthM * size.width).toFloat(),
            (size.height - (p.altitudeM - low) / span * size.height).toFloat(),
        )
        val curve = Path().apply {
            drawn.forEachIndexed { i, p -> at(p).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }
        }
        val area = Path().apply {
            addPath(curve)
            lineTo(at(drawn.last()).x, size.height)
            lineTo(at(drawn.first()).x, size.height)
            close()
        }
        drawPath(area, fill)
        drawLine(base, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 2.dp.toPx())
        drawPath(curve, line, style = Stroke(width = 3.dp.toPx()))
    }
}

private fun meters(m: Double): Int = m.roundToInt()

const val CHART_TAG = "elevation-chart"
private val CHART_HEIGHT = 140.dp
