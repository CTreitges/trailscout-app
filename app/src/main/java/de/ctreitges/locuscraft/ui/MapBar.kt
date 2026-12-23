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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.MultiContentMeasurePolicy
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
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

/**
 * Drei Plätze: Seiten gleich breit, Mitte gefüllt. [recording] ersetzt den linken Platz; ohne [left] oder [right] bleibt er leer.
 *
 * Die Mitte nimmt so viel Breite, wie ihr Text einzeilig braucht. Fehlt dadurch einem Wort der Seiten eine dritte Zeile, die es nicht gibt
 * (320 dp und Schrift 200 %), bricht die Mitte zwischen ihren Wörtern um und gibt den Platz ab, solange ihr eigener Text dabei ganz zu
 * lesen bleibt („Liegt richtig“ neben „Abbrechen“). Reicht das nicht („Abbrechen“ neben „Rückgängig“), steht sie in einer eigenen Reihe
 * über den Seiten. Die Seiten bleiben dabei unten, wo sie waren.
 */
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
    val measurer = rememberTextMeasurer()
    val (sideStyle, middleStyle) = slotStyle(fill = true) to slotStyle(fill = false)
    val sideLabels = listOfNotNull(left?.label.takeIf { recording == null }, right?.label)
    Layout(
        contents = listOf(
            {
                when {
                    recording != null -> recording(Modifier)
                    left != null -> PlaceSlot(left, Modifier)
                    else -> Spacer(Modifier)
                }
            },
            {
                PlaceSlot(
                    middle,
                    Modifier.clip(RoundedCornerShape(22.dp)).background(colors.primary),
                    inside = Modifier.padding(horizontal = MIDDLE_EDGE),
                    color = colors.onPrimary,
                    fill = false,
                )
            },
            { if (right != null) PlaceSlot(right, Modifier) else Spacer(Modifier) },
        ),
        modifier = modifier.fillMaxWidth().heightIn(min = if (large) 92.dp else 80.dp).padding(vertical = 8.dp),
        measurePolicy = remember(measurer, sideLabels, sideStyle, middle.label, middleStyle) {
            BarRowPolicy(measurer, sideLabels, sideStyle, middle.label, middleStyle)
        },
    )
}

/**
 * Teilt die Breite für [BarRow] auf. Fragt der Rahmen vorher nach der Höhe, gilt dieselbe Aufteilung wie beim Messen; die Vorgabe von
 * Compose gäbe der Mitte dabei die ganze Breite und nennte eine falsche Höhe. Ohne Grenze für die Breite stehen alle Texte in einer Zeile.
 */
// Context7: Jetpack Compose — MultiContentMeasurePolicy, min-/maxIntrinsicWidth = Breite des längsten Worts bzw. ohne Zeilenumbruch.
private class BarRowPolicy(
    private val measurer: TextMeasurer,
    private val sideLabels: List<String>,
    private val sideStyle: TextStyle,
    private val middleLabel: String,
    private val middleStyle: TextStyle,
) : MultiContentMeasurePolicy {
    override fun MeasureScope.measure(measurables: List<List<Measurable>>, constraints: Constraints): MeasureResult {
        val parts = measurables.map { it.single() }
        val (first, main, last) = parts
        val width = boundedWidth(parts, constraints.maxWidth).coerceAtLeast(constraints.minWidth)
        val free = Constraints(maxHeight = constraints.maxHeight)
        val center = main.measure(free.copy(maxWidth = middleLimit(main, width)))
        val ownRow = sidesCutOff(beside(width, center.width))
        val rest = if (ownRow) width else width - center.width
        val least = if (ownRow) leastHeight(parts, beside(width, center.width)).coerceAtMost(constraints.maxHeight) else 0
        fun Measurable.measureSide(sideWidth: Int) = measure(free.copy(minWidth = sideWidth, maxWidth = sideWidth, minHeight = least))
        val start = first.measureSide(rest / 2)
        val end = last.measureSide(rest - rest / 2)

        val sidesTop = if (ownRow) center.height + ROW_GAP.roundToPx() else 0
        val sidesHeight = maxOf(start.height, end.height)
        val total = maxOf(constraints.minHeight, if (ownRow) sidesTop + sidesHeight else maxOf(center.height, sidesHeight))
        fun middleOf(top: Int, place: Placeable) = top + Alignment.CenterVertically.align(place.height, total - top)
        return layout(width, total) {
            start.placeRelative(0, middleOf(sidesTop, start))
            if (ownRow) center.placeRelative((width - center.width) / 2, 0) else center.placeRelative(start.width, middleOf(0, center))
            end.placeRelative(width - end.width, middleOf(sidesTop, end))
        }
    }

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<List<IntrinsicMeasurable>>, width: Int) = height(measurables, width)

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<List<IntrinsicMeasurable>>, width: Int) = height(measurables, width)

    /** So schmal bleibt noch jedes Wort ganz: Mitte und Seiten in zwei Reihen. */
    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<List<IntrinsicMeasurable>>, height: Int): Int {
        val (first, main, last) = measurables.map { it.single() }
        return maxOf(main.minIntrinsicWidth(height), 2 * maxOf(first.minIntrinsicWidth(height), last.minIntrinsicWidth(height)))
    }

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<List<IntrinsicMeasurable>>, height: Int) =
        boundedWidth(measurables.map { it.single() }, Constraints.Infinity)

    /** Dieselben Schritte wie in [measure], nur ohne zu messen. */
    private fun Density.height(measurables: List<List<IntrinsicMeasurable>>, maxWidth: Int): Int {
        val parts = measurables.map { it.single() }
        val (first, main, last) = parts
        val width = boundedWidth(parts, maxWidth)
        val limit = middleLimit(main, width)
        val center = minOf(main.maxIntrinsicWidth(Constraints.Infinity), limit)
        val centerHeight = main.minIntrinsicHeight(limit)
        val ownRow = sidesCutOff(beside(width, center))
        val rest = if (ownRow) width else width - center
        val sidesHeight = maxOf(first.minIntrinsicHeight(rest / 2), last.minIntrinsicHeight(rest - rest / 2))
        if (!ownRow) return maxOf(centerHeight, sidesHeight)
        return centerHeight + ROW_GAP.roundToPx() + maxOf(sidesHeight, leastHeight(parts, beside(width, center)))
    }

    /** [maxWidth], ohne Grenze so viel, wie die drei Plätze mit einzeiligen Texten nebeneinander brauchen. */
    private fun boundedWidth(parts: List<IntrinsicMeasurable>, maxWidth: Int): Int {
        if (maxWidth != Constraints.Infinity) return maxWidth
        val (first, main, last) = parts.map { it.maxIntrinsicWidth(Constraints.Infinity) }
        return main + 2 * maxOf(first, last)
    }

    /** So breit darf die Mitte werden: [width], oder so schmal wie ihr längstes Wort, wenn dadurch die Seiten ganz zu lesen sind. */
    private fun Density.middleLimit(main: IntrinsicMeasurable, width: Int): Int {
        val wide = main.maxIntrinsicWidth(Constraints.Infinity)
        val narrow = main.minIntrinsicWidth(Constraints.Infinity) + MIDDLE_SPARE.roundToPx()
        val wraps = narrow < wide && sidesCutOff(beside(width, wide)) && !sidesCutOff(beside(width, narrow)) &&
            !cutOff(middleLabel, middleStyle, narrow - MIDDLE_EDGE.roundToPx() * 2)
        return if (wraps) narrow else width
    }

    /** Auch in zwei Reihen wird kein Platz niedriger, als er neben der Mitte wäre. */
    private fun leastHeight(parts: List<IntrinsicMeasurable>, beside: Int) =
        maxOf(parts[0].minIntrinsicHeight(beside), parts[2].minIntrinsicHeight(beside))

    private fun beside(width: Int, middle: Int) = ((width - middle) / 2).coerceAtLeast(0)

    private fun sidesCutOff(sideWidth: Int) = sideLabels.any { cutOff(it, sideStyle, sideWidth) }

    private fun cutOff(text: String, style: TextStyle, width: Int) =
        measurer.measure(text, style, maxLines = SLOT_LINES, constraints = Constraints(maxWidth = width.coerceAtLeast(0))).didOverflowHeight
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

/** Zwischen der Mitte und den Seiten, wenn sie in zwei Reihen stehen. */
private val ROW_GAP = 8.dp

/** Compose nennt die kleinste Breite eines Textes bei manchen Dichten einen Bildpunkt zu klein (538 dpi: 246 statt 247), dann bräche „richtig“ im Wort. */
private val MIDDLE_SPARE = 4.dp
