package de.ctreitges.locuscraft.ui

import android.location.Location
import android.location.altitude.AltitudeConverter
import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.guide.NavFormat
import de.ctreitges.locuscraft.guide.NavState
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.location.LocationAccess
import de.ctreitges.locuscraft.location.MapLocation.Companion.toCourseFix
import de.ctreitges.locuscraft.recording.GpsSample
import de.ctreitges.locuscraft.recording.LiveValues
import de.ctreitges.locuscraft.recording.ProblemAction
import de.ctreitges.locuscraft.recording.RecordingTexts
import de.ctreitges.locuscraft.ui.components.TsPrimaryButton
import de.ctreitges.locuscraft.ui.components.TsTopBar
import de.ctreitges.locuscraft.ui.theme.TsDimens
import de.ctreitges.locuscraft.ui.theme.ts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val POLL_MS = 1_000L

/** Bergauf geht über alle Punkte der Tour: selten rechnen. */
private const val ASCENT_MS = 10_000L

/** Was ein Knopf auf der großen Anzeige auslöst. */
data class RideActions(
    val onBack: () -> Unit,
    val onAllowLocation: () -> Unit = {},
    val onOpenAppSettings: () -> Unit = {},
    val onAllowPrecise: () -> Unit = {},
    val onLocationSettings: () -> Unit = {},
    val onRecordingProblem: (ProblemAction) -> Unit = {},
)

/** [RideScreen] mit echten Quellen; Position und Höhenmeter werden nur gelesen, solange die App [visible] ist. */
@Composable
fun LiveRideScreen(
    location: () -> Location?,
    visible: Boolean,
    access: LocationAccess,
    locationOn: Boolean,
    recording: RecordingUi,
    points: List<TrackPointEntity>,
    navigation: NavState?,
    actions: RideActions,
    modifier: Modifier = Modifier,
    denied: Boolean = false,
) {
    val context = LocalContext.current
    val altitudes = remember { AltitudeConverter() }
    val readLocation by rememberUpdatedState(location)
    val currentPoints by rememberUpdatedState(points)
    var fix by remember { mutableStateOf<CompassFix?>(null) }
    var fixAgeMs by remember { mutableStateOf<Long?>(null) }
    var shownNanos by remember { mutableStateOf<Long?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var ascent by remember { mutableStateOf<Double?>(null) }
    LaunchedEffect(visible) {
        val speed = LiveSpeed()
        var lastNanos = Long.MIN_VALUE
        while (visible) {
            now = System.currentTimeMillis()
            val loc = readLocation()
            val isNew = loc != null && loc.elapsedRealtimeNanos != lastNanos
            if (loc != null && isNew) speed.update(loc.toCourseFix())
            // Vor der Höhenumrechnung, sie dauert: bis dahin steht die vorige Position da, mit ihrem eigenen Alter.
            fixAgeMs = shownNanos?.let { (SystemClock.elapsedRealtimeNanos() - it) / 1_000_000 }
            fix = if (loc == null) null else fix?.copy(speedMps = speed.at(SystemClock.elapsedRealtime()))
            if (loc != null && isNew) {
                lastNanos = loc.elapsedRealtimeNanos
                val seaLevel = GpsSample.withSeaLevel(loc) { altitudes.addMslAltitudeToLocation(context, it) }
                fix = CompassFix.of(seaLevel, speed.at(SystemClock.elapsedRealtime()))
                shownNanos = loc.elapsedRealtimeNanos
                fixAgeMs = (SystemClock.elapsedRealtimeNanos() - loc.elapsedRealtimeNanos) / 1_000_000
            }
            delay(POLL_MS)
        }
    }
    val trackId = points.firstOrNull()?.trackId
    LaunchedEffect(visible, trackId) {
        if (trackId == null) ascent = null
        while (visible && trackId != null) {
            val snapshot = currentPoints
            ascent = withContext(Dispatchers.Default) { LiveValues.ascentMeters(snapshot) }
            delay(ASCENT_MS)
        }
    }
    RideScreen(RideInput(now, recording, ascent, fix, fixAgeMs, navigation, access, locationOn, denied), actions, modifier)
}

/**
 * Große Anzeige für unterwegs: höchstens sechs Zahlen, am Lenker ohne Lesebrille lesbar. Hochkant zwei Spalten, quer drei;
 * bei großer Schrift eine, damit die Zahlen mitwachsen. Darüber höchstens ein Hinweis mit Abhilfe.
 */
@Composable
fun RideScreen(input: RideInput, actions: RideActions, modifier: Modifier = Modifier) {
    val values = RideRules.values(input)
    Column(modifier = modifier.fillMaxSize()) {
        TsTopBar(stringResource(R.string.ride_title), onBack = actions.onBack, help = HelpPlace.RIDE)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val columns = when {
                maxWidth >= 600.dp -> 3
                LocalDensity.current.fontScale >= 1.5f -> 1
                else -> 2
            }
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(start = TsDimens.screenPadding, end = TsDimens.screenPadding, bottom = TsDimens.screenPadding),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RideRules.notice(input)?.let { NoticeBox(it, input.denied, actions) }
                values.chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { ValueBox(it, if (columns == 1) 104.dp else 72.dp, Modifier.weight(1f).fillMaxHeight()) }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                if (input.recording == RecordingUi.Idle) {
                    Text(stringResource(R.string.ride_not_recording), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

/** Überschrift mit Einheit, darunter die Zahl in einer Zeile, so groß wie Platz ist. Vorleser hören alles als einen Satz. */
@Composable
private fun ValueBox(value: RideValue, maxNumber: Dp, modifier: Modifier) {
    val name = stringResource(label(value.field))
    val spoken = value.number?.let { listOfNotNull(name, it, value.unit).joinToString(" ") }
        ?: "$name ${stringResource(R.string.compass_unknown_description)}"
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = modifier.semantics(mergeDescendants = true) { contentDescription = spoken },
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                value.unit?.let { stringResource(R.string.ride_label_unit, name, it) } ?: name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )
            // Feste Höhe: Die Zeile misst sonst die kleinste Schriftgröße und die Zahl bliebe klein.
            Box(Modifier.height(maxNumber * 1.2f), contentAlignment = Alignment.CenterStart) {
                NumberText(value.number ?: stringResource(R.string.compass_unknown), maxNumber)
            }
        }
    }
}

// Context7: Compose Text — TextAutoSize.StepBased (foundation 1.8+) passt die Schriftgröße an die Breite an.
@Composable
private fun NumberText(text: String, max: Dp) {
    val color = MaterialTheme.colorScheme.onSurface
    val autoSize = with(LocalDensity.current) {
        TextAutoSize.StepBased(minFontSize = 32.dp.toSp(), maxFontSize = max.toSp(), stepSize = 2.dp.toSp())
    }
    // Gleich breite Ziffern: Die Zahl springt nicht, wenn aus einer 1 eine 2 wird.
    BasicText(
        text,
        style = TextStyle(color = color, fontWeight = FontWeight.Bold, lineHeight = 1.15.em, fontFeatureSettings = "tnum"),
        maxLines = 1,
        softWrap = false,
        autoSize = autoSize,
        modifier = Modifier.fillMaxWidth(),
    )
}

private fun label(field: RideField): Int = when (field) {
    RideField.SPEED -> R.string.ride_speed
    RideField.DISTANCE -> R.string.ride_distance
    RideField.REMAINING -> R.string.ride_remaining
    RideField.TIME -> R.string.ride_time
    RideField.ARRIVAL -> R.string.ride_arrival
    RideField.ALTITUDE -> R.string.ride_altitude
    RideField.ASCENT -> R.string.ride_ascent
    RideField.CLOCK -> R.string.ride_clock
}

@Composable
private fun NoticeBox(notice: RideNotice, denied: Boolean, actions: RideActions) {
    val permission = permissionHelp(denied, actions.onAllowLocation, actions.onOpenAppSettings).takeIf { notice == RideNotice.NoPermission }
    val button: Pair<Int, () -> Unit>? = when (notice) {
        is RideNotice.Problem -> notice.problem.action?.let { action -> RecordingTexts.action(action) to { actions.onRecordingProblem(action) } }
        RideNotice.ApproximateOnly -> R.string.ride_allow_precise to actions.onAllowPrecise
        RideNotice.LocationOff -> R.string.rec_action_location_on to actions.onLocationSettings
        else -> permission?.let { it.button to it.onClick }
    }
    val calm = notice == RideNotice.Searching || notice == RideNotice.NoSpeed || notice == RideNotice.Paused || notice is RideNotice.Arrived
    Surface(
        color = if (calm) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.ts.warningContainer,
        contentColor = if (calm) MaterialTheme.colorScheme.onSurface else MaterialTheme.ts.onWarningContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Der Abstand zur Route ändert sich laufend: nicht vorlesen lassen (wie in der Navigationsleiste).
            val spoken = if (notice is RideNotice.OffRoute) Modifier else Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            Row(spoken, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!calm) Icon(painterResource(R.drawable.ic_warning), contentDescription = null)
                Text(permission?.let { stringResource(it.text) } ?: noticeText(notice), style = MaterialTheme.typography.titleLarge)
            }
            button?.let { (text, onClick) -> TsPrimaryButton(stringResource(text), onClick, Modifier.fillMaxWidth()) }
        }
    }
}

@Composable
private fun noticeText(notice: RideNotice): String = when (notice) {
    is RideNotice.Problem -> stringResource(RecordingTexts.problem(notice.problem))
    RideNotice.NoPermission -> stringResource(R.string.share_location_no_permission)
    RideNotice.ApproximateOnly -> stringResource(R.string.ride_approximate_only)
    RideNotice.LocationOff -> stringResource(R.string.rec_location_off)
    RideNotice.Searching -> stringResource(R.string.location_searching)
    RideNotice.NoSpeed -> stringResource(R.string.ridefix_no_speed)
    RideNotice.Paused -> stringResource(R.string.ride_paused)
    is RideNotice.Arrived -> stringResource(if (notice.isTrack) R.string.nav_track_end else R.string.nav_arrived)
    is RideNotice.OffRoute -> if (notice.view.rerouting) {
        stringResource(R.string.nav_rerouting)
    } else {
        stringResource(if (notice.view.isTrack) R.string.nav_track_left else R.string.nav_off_route, NavFormat.turnDistance(notice.view.offsetM))
    }
}
