package de.ctreitges.locuscraft.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.guide.NavState
import de.ctreitges.locuscraft.recording.LiveFormat
import de.ctreitges.locuscraft.ui.components.TsPrimaryButton
import de.ctreitges.locuscraft.ui.components.TsSecondaryButton
import de.ctreitges.locuscraft.ui.components.leastHeight
import de.ctreitges.locuscraft.ui.theme.TsDimens
import de.ctreitges.locuscraft.ui.theme.ts

/** Ein Platz der unteren Leiste. [spoken] = voller Wortlaut für den Vorleser, wenn [label] gekürzt ist. */
data class BarPlace(
    @param:DrawableRes val icon: Int,
    val label: String,
    val spoken: String = label,
    val enabled: Boolean = true,
    /** Material-Symbol in Textfarbe; eigene Zeichen (`ic_ts_*`) behalten ihre Farben. */
    val tinted: Boolean = false,
    /** Klappt den Bereich der Arbeit auf und zu, statt [onClick] auszulösen („Mehr“). */
    val togglesDetails: Boolean = false,
    /** Was Antippen bewirkt, für den Vorleser („Aufklappen“); null = Standard. */
    val clickLabel: String? = null,
    val onClick: () -> Unit = {},
)

/**
 * Woran in der Leiste gerade gearbeitet wird (Planen, Ziel, Messen, Rundtour): die Zeile über den drei Plätzen, die Plätze selbst und der
 * aufgeklappte Bereich (map-screen.md §2.3). [id] unterscheidet die Arbeiten, damit ein offener Bereich nicht von der
 * einen auf die andere überspringt. `close` in [details] klappt ihn zu.
 */
class BarWork(
    val id: String,
    /** null = der Platz bleibt leer. */
    val left: BarPlace?,
    val middle: BarPlace,
    /** null = der Platz bleibt leer. */
    val right: BarPlace?,
    /** Was das nächste Tippen auf die Karte bewirkt; steht neben der Kompassnadel. */
    val tapHint: String? = null,
    /** Die Zeile selbst klappt auf; sonst nur der Platz mit [BarPlace.togglesDetails]. */
    val lineToggles: Boolean = true,
    /** Fadenkreuz genau in der Kartenmitte ([MapCrosshair]). */
    val crosshair: Boolean = false,
    val line: @Composable () -> Unit,
    val details: @Composable (close: () -> Unit) -> Unit,
)

/** Stand der Navigation und was ihre Leisten auslösen. */
class NavigationUi(val state: NavState, val onStop: () -> Unit, val onClose: () -> Unit, val onVoice: (Boolean) -> Unit)

/** Eine Zeile über der Leiste: mindestens 56 hoch, mit Pfeil, wenn Antippen etwas auf- oder zuklappt. */
@Composable
internal fun PanelLine(open: Boolean, onToggle: (() -> Unit)?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val label = stringResource(if (open) R.string.panel_close else R.string.panel_open)
    Column(modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)) {
        HorizontalDivider()
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
                .then(if (onToggle == null) Modifier else Modifier.clickable(onClickLabel = label, role = Role.Button, onClick = onToggle))
                .heightIn(min = 55.dp).padding(horizontal = TsDimens.screenPadding, vertical = 3.dp),
        ) {
            Box(Modifier.weight(1f)) { content() }
            if (onToggle != null) {
                Icon(painterResource(if (open) R.drawable.ic_keyboard_arrow_down else R.drawable.ic_keyboard_arrow_up), contentDescription = null)
            }
        }
    }
}

/**
 * Laufzeile beim Planen und am Ziel: was läuft, in einer Zeile; bei großer Schrift stehen Aufnahme und Navigation
 * untereinander. Läuft die Navigation und ist die Aufnahme pausiert, entfallen Strecke und Restzeit (map-screen.md §2.2).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RunningLine(recording: RecordingUi.Active?, navigation: NavState?, open: Boolean, onToggle: () -> Unit) {
    val style = MaterialTheme.typography.titleMedium
    val short = recording?.paused == true && navigation != null
    PanelLine(open, onToggle, Modifier.testTag(RUNNING_LINE_TAG)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            if (recording != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val warning = MaterialTheme.ts.warning
                    val duration = LiveFormat.duration(recording.values.durationMillis)
                    val distance = LiveFormat.distance(recording.values.distanceM)
                    if (recording.paused) {
                        Icon(painterResource(R.drawable.ic_pause), contentDescription = null, tint = warning, modifier = Modifier.size(20.dp))
                        Text(stringResource(R.string.recording_paused), style = style, color = warning)
                    } else {
                        Box(Modifier.size(12.dp).background(MaterialTheme.ts.recording, CircleShape))
                    }
                    Text(if (short || recording.waitingForGps && !recording.paused) duration else "$duration · $distance", style = style)
                    if (recording.waitingForGps && !recording.paused) Text(stringResource(R.string.shell_waiting_gps), style = style, color = warning)
                }
            }
            if (navigation != null) RestText(navigation, withTime = !short)
        }
    }
}

/** Fußreihe jedes aufgeklappten Arbeitsbereichs: Aufzeichnen (nur wenn nichts aufzeichnet) · Menü · Punkt hier. */
@Composable
internal fun FootRow(recordingIdle: Boolean, actions: MapBarActions) {
    Column(Modifier.background(MaterialTheme.colorScheme.surfaceContainer)) {
        HorizontalDivider()
        BarRow(
            left = BarPlace(R.drawable.ic_ts_record, stringResource(R.string.recording_start), onClick = actions.onRecord).takeIf { recordingIdle },
            middle = BarPlace(R.drawable.ic_ts_menu, stringResource(R.string.shell_menu), onClick = actions.onMenu),
            right = BarPlace(R.drawable.ic_ts_point, stringResource(R.string.quick_point), onClick = actions.onPointHere),
        )
    }
}

/** Womit ein aufgeklappter Bereich rollt; [state] = null: Die ganze Leiste rollt. Ein zweiter Rollbereich darin hielte den Vorleser auf. */
internal data class PanelScroll(val state: ScrollState?)

/** Der Kartenbildschirm stellt die Rollstelle bereit; ohne ihn hat der Bereich seine eigene. */
internal val LocalPanelScroll = compositionLocalOf<PanelScroll?> { null }

/** Rollt bei wenig Platz und zeigt das mit einer Rolleiste. Seine kleinste Höhe (`minIntrinsicHeight`) ist ein ganzer Knopf mit zwei Zeilen. */
@Composable
internal fun Modifier.panelScroll(): Modifier {
    val own = rememberScrollState()
    val given = LocalPanelScroll.current
    val scroll = if (given == null) own else given.state
    // Gemessen mit der höchsten Knopfschrift: Bei 130 % ist ein Knopf mit zwei Zeilen höher als `buttonHeight` mal 1,3.
    val twoLines = rememberTextMeasurer(cacheSize = 1).measure("A\nA", MaterialTheme.typography.titleMedium).size.height
    val edge = with(LocalDensity.current) { ButtonDefaults.ContentPadding.calculateTopPadding().roundToPx() }
    return then(leastHeight(twoLines + 2 * edge)).then(if (scroll == null) Modifier else Modifier.scrollbar(scroll).verticalScroll(scroll))
}

/** Aufgeklappter Bereich mit einheitlichem Rand; der Inhalt darin steht untereinander. */
@Composable
internal fun DetailsColumn(content: @Composable () -> Unit) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = TsDimens.screenPadding, vertical = 12.dp),
    ) { content() }
}

/**
 * Zwei Knöpfe nebeneinander, gleich breit. Passt eine Beschriftung nicht in eine Zeile ihrer Hälfte, bekommt ihr Knopf mehr
 * Breite; reicht auch das nicht, und immer ab Schrift 150 %, stehen beide untereinander. So zerbricht kein Wort.
 */
// Context7: Jetpack Compose — eigenes Layout, maxIntrinsicWidth = Breite ohne Zeilenumbruch.
@Composable
internal fun ButtonPair(gap: Int = 12, first: @Composable (Modifier) -> Unit, second: @Composable (Modifier) -> Unit) {
    val largeFont = LocalDensity.current.fontScale >= LARGE_FONT_SCALE
    Layout(contents = listOf({ first(Modifier.fillMaxWidth()) }, { second(Modifier.fillMaxWidth()) }), modifier = Modifier.fillMaxWidth()) { parts, constraints ->
        val (one, two) = parts.map { it.single() }
        val space = gap.dp.roundToPx()
        val (wantsOne, wantsTwo) = listOf(one, two).map { it.maxIntrinsicWidth(Constraints.Infinity) }
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else wantsOne + space + wantsTwo
        val half = (width - space) / 2
        val firstWidth = when {
            largeFont || wantsOne + space + wantsTwo > width -> null
            wantsOne > half -> wantsOne
            wantsTwo > half -> width - space - wantsTwo
            else -> half
        }
        val a = one.measure(Constraints(maxWidth = firstWidth ?: width))
        val b = two.measure(Constraints(maxWidth = if (firstWidth == null) width else width - space - firstWidth))
        if (firstWidth == null) {
            layout(width, a.height + space + b.height) {
                a.placeRelative(0, 0)
                b.placeRelative(0, a.height + space)
            }
        } else {
            layout(width, maxOf(a.height, b.height)) {
                a.placeRelative(0, 0)
                b.placeRelative(a.width + space, 0)
            }
        }
    }
}

/**
 * Rückfrage, bevor etwas Laufendes endet: [keepLabel] gefüllt und oben, [endLabel] darunter; beide nennen, was
 * geschieht. Zurück und Tippen daneben ändern nichts.
 */
@Composable
internal fun EndDialog(title: String, text: String, keepLabel: String, endLabel: String, onKeep: () -> Unit, onEnd: () -> Unit) {
    AlertDialog(
        onDismissRequest = onKeep,
        title = { Text(title, modifier = Modifier.semantics { heading() }) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(text, style = MaterialTheme.typography.bodyLarge)
                TsPrimaryButton(keepLabel, onKeep, Modifier.fillMaxWidth())
                TsSecondaryButton(endLabel, onEnd, Modifier.fillMaxWidth())
            }
        },
        confirmButton = {},
    )
}

internal const val RUNNING_LINE_TAG = "running_line"
