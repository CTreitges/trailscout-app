package de.ctreitges.locuscraft.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.recording.LiveFormat
import de.ctreitges.locuscraft.recording.LiveValues
import de.ctreitges.locuscraft.recording.ProblemAction
import de.ctreitges.locuscraft.recording.RecordingGap
import de.ctreitges.locuscraft.recording.RecordingProblem
import de.ctreitges.locuscraft.recording.RecordingProfile
import de.ctreitges.locuscraft.recording.RecordingTexts
import de.ctreitges.locuscraft.ui.components.TsHelpButton
import de.ctreitges.locuscraft.ui.theme.TsDimens
import de.ctreitges.locuscraft.ui.theme.ts

/** Was der Kartenbildschirm von der Aufzeichnung zeigt. */
sealed interface RecordingUi {
    data object Idle : RecordingUi

    /** [problem] = warum sie steht oder lückenhaft wird (mit Abhilfe), [gap] = zuletzt überbrückte Unterbrechung. */
    data class Active(
        val values: LiveValues,
        val paused: Boolean,
        val waitingForGps: Boolean,
        val problem: RecordingProblem? = null,
        val gap: RecordingGap? = null,
    ) : RecordingUi
}

private val BigButtonHeight = TsDimens.heroButtonHeight
private val BigButtonText = 22.sp
private val VALUE_GAP = 4.dp

internal const val RECORDING_VALUES_TAG = "recording_values"

/**
 * Aufgeklappte Aufzeichnung: drei große Live-Werte, darunter Pause/Weiter und Stopp. Bei großer Schrift rollen Werte und
 * Hinweise, die Knöpfe bleiben stehen. Stopp fragt nach, damit ein Fehltipp unterwegs nichts beendet.
 */
@Composable
fun RecordingPanel(
    state: RecordingUi.Active,
    onPauseResume: () -> Unit,
    onStop: () -> Unit,
    onProblemAction: (ProblemAction) -> Unit = {},
    /** false = der Bereich drumherum rollt schon. */
    scrolls: Boolean = true,
) {
    var asking by rememberSaveable { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = TsDimens.screenPadding, vertical = 12.dp)) {
            Column(if (scrolls) Modifier.weight(1f, fill = false).panelScroll() else Modifier) {
                RecordingValues(state, onProblemAction)
                TsHelpButton(HelpPlace.RECORDING_PANEL, Modifier.fillMaxWidth().padding(top = 12.dp))
            }
            Spacer(Modifier.height(12.dp))
            ButtonPair(gap = 24, first = { PauseButton(state, onPauseResume, it) }, second = { StopButton({ asking = true }, it) })
        }
    }
    if (asking) {
        EndDialog(
            title = stringResource(R.string.panel_stop_title),
            text = stringResource(
                if (state.paused) R.string.panel_stop_text_paused else R.string.panel_stop_text,
                LiveFormat.duration(state.values.durationMillis),
                LiveFormat.distance(state.values.distanceM),
            ),
            keepLabel = stringResource(if (state.paused) R.string.panel_stop_keep_paused else R.string.save_continue),
            endLabel = stringResource(R.string.panel_stop_confirm),
            onKeep = { asking = false },
            onEnd = {
                asking = false
                onStop()
            },
        )
    }
}

@Composable
private fun RecordingValues(state: RecordingUi.Active, onProblemAction: (ProblemAction) -> Unit) {
    ValueColumns {
        LiveValue(stringResource(R.string.recording_duration), LiveFormat.duration(state.values.durationMillis))
        LiveValue(stringResource(R.string.recording_distance), LiveFormat.distance(state.values.distanceM))
        LiveValue(stringResource(R.string.recording_speed), LiveFormat.speed(state.values.speedKmh))
    }
    state.problem?.let { RecordingProblemRow(it, state.paused, onProblemAction, Modifier.padding(top = 8.dp)) }
    if (state.gap != null && !state.paused) {
        val (from, to) = RecordingTexts.gapTimes(state.gap)
        Text(
            stringResource(R.string.rec_gap, from, to),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
    // Wenig Speicher ist nur eine Warnung und verdeckt weder Pause noch fehlendes GPS; sonst nennt das Problem den Grund.
    val note = when {
        state.problem != null && state.problem != RecordingProblem.STORAGE_LOW -> null
        state.paused -> R.string.recording_paused
        state.waitingForGps -> R.string.recording_waiting_gps
        else -> null
    }
    note?.let {
        Text(
            stringResource(it),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
    }
}

@Composable
private fun PauseButton(state: RecordingUi.Active, onClick: () -> Unit, modifier: Modifier) {
    val label = stringResource(
        when {
            state.paused && state.problem?.action == ProblemAction.RESUME -> R.string.rec_action_resume
            state.paused -> R.string.recording_resume
            else -> R.string.recording_pause
        },
    )
    FilledTonalButton(onClick = onClick, modifier = modifier.heightIn(min = BigButtonHeight)) {
        IconLabel(if (state.paused) R.drawable.ic_play_arrow else R.drawable.ic_pause, label, LocalTextStyle.current.copy(fontSize = BigButtonText))
    }
}

@Composable
private fun StopButton(onClick: () -> Unit, modifier: Modifier) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = BigButtonHeight),
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.ts.recording, contentColor = MaterialTheme.ts.onRecording),
    ) {
        IconLabel(R.drawable.ic_stop, stringResource(R.string.recording_stop), LocalTextStyle.current.copy(fontSize = BigButtonText))
    }
}

/** Grund und Abhilfe untereinander, damit beides auch bei 200 % Schrift ganz lesbar bleibt; wird vorgelesen. */
@Composable
internal fun RecordingProblemRow(problem: RecordingProblem, paused: Boolean, onAction: (ProblemAction) -> Unit, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.ts.warningContainer,
        contentColor = MaterialTheme.ts.onWarningContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            ) {
                Icon(painterResource(R.drawable.ic_warning), contentDescription = null)
                Text(stringResource(RecordingTexts.problem(problem)), style = MaterialTheme.typography.bodyLarge)
            }
            // Steht die Aufzeichnung, heißt der große Knopf darunter schon „Fortsetzen“.
            val action = problem.action?.takeUnless { it == ProblemAction.RESUME && paused }
            if (action != null) {
                Button(
                    onClick = { onAction(action) },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = TsDimens.minTouch),
                ) {
                    Text(stringResource(RecordingTexts.action(action)), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

/**
 * Gleich breite Spalten nebeneinander. Passt auch nur ein Wert samt Einheit nicht in eine Zeile seiner Spalte, stehen
 * alle untereinander. Es zählt die gemessene Breite: 112,34 km sind schon bei Schrift 130 % zu breit.
 */
// Context7: Jetpack Compose — eigenes Layout, maxIntrinsicWidth = Breite ohne Zeilenumbruch.
@Composable
private fun ValueColumns(values: @Composable () -> Unit) {
    Layout(values, Modifier.fillMaxWidth().testTag(RECORDING_VALUES_TAG)) { cells, constraints ->
        val gap = VALUE_GAP.roundToPx()
        val column = (constraints.maxWidth - gap * (cells.size - 1)) / cells.size
        val beside = cells.all { it.maxIntrinsicWidth(Constraints.Infinity) <= column }
        val placed = cells.map { it.measure(Constraints.fixedWidth(if (beside) column else constraints.maxWidth)) }
        val height = if (beside) placed.maxOf { it.height } else placed.sumOf { it.height } + gap * (placed.size - 1)
        layout(constraints.maxWidth, height) {
            var next = 0
            for (cell in placed) {
                if (beside) cell.placeRelative(next, 0) else cell.placeRelative(0, next)
                next += gap + if (beside) column else cell.height
            }
        }
    }
}

@Composable
private fun LiveValue(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    }
}

/** Vor dem Start: Gehen oder Rad (bestimmt Mindestabstand und -zeit der Punkte). */
@Composable
fun ProfileDialog(onPick: (RecordingProfile) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.recording_profile_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                ProfileButton(R.drawable.ic_hiking, stringResource(R.string.activity_walk)) { onPick(RecordingProfile.WALK) }
                ProfileButton(R.drawable.ic_directions_bike, stringResource(R.string.activity_bike)) { onPick(RecordingProfile.BIKE) }
                TsHelpButton(HelpPlace.RECORDING_PROFILE, Modifier.fillMaxWidth())
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.recording_cancel)) } },
    )
}

@Composable
private fun ProfileButton(@DrawableRes icon: Int, label: String, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = BigButtonHeight)) {
        IconLabel(icon, label, LocalTextStyle.current.copy(fontSize = BigButtonText))
    }
}
