package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.recording.LiveFormat
import de.ctreitges.locuscraft.ui.theme.TsDimens
import de.ctreitges.locuscraft.ui.theme.ts

/** Was die drei Plätze der unteren Leiste auslösen. */
data class MapBarActions(
    val onRecord: () -> Unit,
    /** Aufzeichnungsfeld auf- und zuklappen. */
    val onToggleRecording: () -> Unit,
    val onMenu: () -> Unit,
    val onPointHere: () -> Unit,
)

/**
 * Untere Leiste (map-screen.md §1): Aufzeichnen · Menü · Punkt hier. Die Seiten sind gleich breit, damit das Menü genau
 * in der Mitte liegt. Während einer Aufzeichnung zeigt der linke Platz Dauer und Strecke und klappt das Feld dazu auf.
 */
@Composable
internal fun MapBar(
    recording: RecordingUi,
    recordingOpen: Boolean,
    actions: MapBarActions,
    modifier: Modifier = Modifier,
    /** Planen oder Ziel: deren drei Plätze stehen statt der eigenen da. */
    work: BarWork? = null,
    workOpen: Boolean = false,
    onWork: (BarPlace) -> Unit = {},
) {
    if (work != null) {
        val toggleLabel = stringResource(if (workOpen) R.string.panel_close else R.string.panel_open)
        fun wired(place: BarPlace) = place.copy(clickLabel = toggleLabel.takeIf { place.togglesDetails }, onClick = { onWork(place) })
        BarRow(work.left?.let(::wired), wired(work.middle), work.right?.let(::wired), modifier.testTag(MAP_BAR_TAG))
        return
    }
    BarRow(
        left = BarPlace(R.drawable.ic_ts_record, stringResource(R.string.recording_start), onClick = actions.onRecord),
        middle = BarPlace(R.drawable.ic_ts_menu, stringResource(R.string.shell_menu), onClick = actions.onMenu),
        right = BarPlace(R.drawable.ic_ts_point, stringResource(R.string.quick_point), onClick = actions.onPointHere),
        modifier = modifier.testTag(MAP_BAR_TAG),
        recording = (recording as? RecordingUi.Active)?.let { active ->
            { slot -> RecordingSlot(active, recordingOpen, actions.onToggleRecording, slot) }
        },
    )
}

/** Drei Plätze: Seiten gleich breit, Mitte gefüllt. [recording] ersetzt den linken Platz; ohne [left] oder [right] bleibt er leer. */
@Composable
internal fun BarRow(
    left: BarPlace?,
    middle: BarPlace,
    right: BarPlace?,
    modifier: Modifier = Modifier,
    recording: (@Composable (Modifier) -> Unit)? = null,
) {
    val large = LocalDensity.current.fontScale >= LARGE_FONT_SCALE
    val colors = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().heightIn(min = if (large) 92.dp else 80.dp).padding(vertical = 8.dp),
    ) {
        val side = Modifier.weight(1f)
        when {
            recording != null -> recording(side)
            left != null -> PlaceSlot(left, side)
            else -> Spacer(side)
        }
        PlaceSlot(
            middle,
            Modifier.leavingRoomFor(listOfNotNull(left?.label, right?.label), middle.label).clip(RoundedCornerShape(22.dp)).background(colors.primary),
            inside = Modifier.padding(horizontal = MIDDLE_EDGE),
            color = colors.onPrimary,
            fill = false,
        )
        if (right != null) PlaceSlot(right, side) else Spacer(side)
    }
}

/**
 * Die Mitte nimmt so viel Breite, wie ihr Text einzeilig braucht. Fehlt dadurch einem Wort in [sides] eine dritte Zeile, die es nicht
 * gibt (320 dp und Schrift 200 %: „Abbrechen“), bricht die Mitte zwischen ihren Wörtern um und gibt den Platz ab, solange ihr eigener
 * Text dabei ganz zu lesen bleibt.
 */
@Composable
private fun Modifier.leavingRoomFor(sides: List<String>, middle: String): Modifier {
    val measurer = rememberTextMeasurer()
    val (sideStyle, middleStyle) = slotStyle(fill = true) to slotStyle(fill = false)
    fun cutOff(text: String, style: TextStyle, width: Int) =
        measurer.measure(text, style, maxLines = SLOT_LINES, constraints = Constraints(maxWidth = width.coerceAtLeast(0))).didOverflowHeight
    return layout { measurable, constraints ->
        val narrow = measurable.minIntrinsicWidth(constraints.maxHeight) + MIDDLE_SPARE.roundToPx()
        val beside = (constraints.maxWidth - measurable.maxIntrinsicWidth(constraints.maxHeight)) / 2
        val wrap = narrow < constraints.maxWidth && sides.any { cutOff(it, sideStyle, beside) } &&
            !cutOff(middle, middleStyle, narrow - MIDDLE_EDGE.roundToPx() * 2)
        val place = measurable.measure(if (wrap) constraints.copy(maxWidth = narrow) else constraints)
        layout(place.width, place.height) { place.place(0, 0) }
    }
}

@Composable
private fun PlaceSlot(
    place: BarPlace,
    modifier: Modifier,
    inside: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurface,
    fill: Boolean = true,
) {
    val spoken = if (place.spoken == place.label) Modifier else Modifier.semantics { contentDescription = place.spoken }
    // Die Ebene bleibt immer in der Kette. `Modifier.alpha(1f)` ließe sie weg; Compose zeichnet dann beim Freigeben die Fläche davor
    // nicht neu, und „Starten“ stand ohne seine helle Fläche da (Abnahme F9).
    // Context7: Compose UI — Modifier.graphicsLayer { alpha = … }; Alpha.kt und NodeCoordinator.updateLayerBlock (1.13.0).
    Slot(
        modifier.clickable(enabled = place.enabled, onClickLabel = place.clickLabel, role = Role.Button, onClick = place.onClick).then(spoken)
            .graphicsLayer { alpha = if (place.enabled) 1f else DISABLED_ALPHA }.then(inside),
    ) {
        // Eigene Zeichen haben feste Farben, darum kein Einfärben.
        Icon(
            painterResource(place.icon),
            contentDescription = null,
            tint = if (place.tinted) color else Color.Unspecified,
            modifier = Modifier.size(28.dp),
        )
        SlotText(place.label, color, fill = fill)
    }
}

@Composable
private fun Slot(modifier: Modifier, content: @Composable () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier.heightIn(min = TsDimens.heroButtonHeight),
    ) { content() }
}

@Composable
private fun RecordingSlot(recording: RecordingUi.Active, open: Boolean, onToggle: () -> Unit, modifier: Modifier) {
    val warning = MaterialTheme.ts.warning
    val label = stringResource(if (open) R.string.shell_recording_close else R.string.shell_recording_open)
    val duration = LiveFormat.duration(recording.values.durationMillis)
    val distance = LiveFormat.distance(recording.values.distanceM)
    Slot(modifier.clickable(onClickLabel = label, role = Role.Button, onClick = onToggle)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (recording.paused) {
                Icon(painterResource(R.drawable.ic_pause), contentDescription = null, tint = warning, modifier = Modifier.size(20.dp))
                SlotText(stringResource(R.string.recording_paused), warning)
            } else {
                Box(Modifier.size(12.dp).background(MaterialTheme.ts.recording, CircleShape))
                SlotText(duration, style = MaterialTheme.typography.titleMedium)
            }
        }
        when {
            recording.paused -> SlotText("$duration · $distance")
            recording.waitingForGps -> SlotText(stringResource(R.string.shell_waiting_gps), warning)
            else -> SlotText(distance)
        }
    }
}

/** Schrift eines Platzes: wächst mit der Systemschrift, aber höchstens auf 24 dp, sonst passt „Aufzeichnen“ nicht mehr. */
@Composable
private fun slotStyle(style: TextStyle = MaterialTheme.typography.labelMedium, fill: Boolean): TextStyle {
    val capped = with(LocalDensity.current) {
        val size = minOf(style.fontSize.toDp(), 24.dp)
        style.copy(fontSize = size.toSp(), lineHeight = (size * 1.2f).toSp())
    }
    return if (fill) capped.hyphenated() else capped
}

@Composable
private fun SlotText(
    text: String,
    color: Color = MaterialTheme.colorScheme.onSurface,
    style: TextStyle = MaterialTheme.typography.labelMedium,
    /** Ganze Breite des Platzes: Auf schmalen Handys bricht das Wort dann mit Trennstrich um. */
    fill: Boolean = false,
) {
    Text(
        text,
        style = slotStyle(style, fill),
        color = color,
        textAlign = TextAlign.Center,
        maxLines = SLOT_LINES,
        modifier = if (fill) Modifier.fillMaxWidth() else Modifier,
    )
}

internal const val MAP_BAR_TAG = "map_bar"
private const val DISABLED_ALPHA = 0.38f
private const val SLOT_LINES = 2
private val MIDDLE_EDGE = 22.dp

/** Compose nennt die kleinste Breite eines Textes bei manchen Dichten einen Bildpunkt zu klein (538 dpi: 246 statt 247), dann bräche „richtig“ im Wort. */
private val MIDDLE_SPARE = 4.dp
