package de.ctreitges.locuscraft.ui

import android.location.Location
import android.location.altitude.AltitudeConverter
import android.os.SystemClock
import android.view.Surface as DisplaySurface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.compass.Compass
import de.ctreitges.locuscraft.compass.CompassTarget
import de.ctreitges.locuscraft.compass.Heading
import de.ctreitges.locuscraft.compass.HeadingOrigin
import de.ctreitges.locuscraft.compass.TargetDirection
import de.ctreitges.locuscraft.compass.TargetKind
import de.ctreitges.locuscraft.coordinates.CoordinateFormat
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.location.CompassSensor
import de.ctreitges.locuscraft.location.FixState
import de.ctreitges.locuscraft.location.LocationState
import de.ctreitges.locuscraft.location.MapLocation.Companion.toCourseFix
import de.ctreitges.locuscraft.recording.GpsSample
import de.ctreitges.locuscraft.ui.components.TsHelpIcon
import de.ctreitges.locuscraft.ui.theme.TsDimens
import de.ctreitges.locuscraft.ui.theme.TsOutlinedButton
import de.ctreitges.locuscraft.ui.theme.ts
import kotlinx.coroutines.delay

/** Was der Kompass-Bildschirm zeigt; [stale] = letzte Position älter als die Frist der Karte. */
data class CompassUi(
    val hasPermission: Boolean,
    val fix: CompassFix?,
    val stale: Boolean,
    val heading: Heading,
    val hasSensor: Boolean,
    val unreliable: Boolean,
    val target: CompassTarget?,
    /** Standort am Handy eingeschaltet; sonst hilft Warten auf GPS nicht. */
    val locationOn: Boolean = true,
    /** Erlaubnis schon abgelehnt, siehe [LocationPermissionBox]. */
    val denied: Boolean = false,
    /** Nur der ungefähre Standort ist erlaubt; dann kommt nie ein Tempo. */
    val approximate: Boolean = false,
)

private const val POLL_MS = 500L

/**
 * GPS-/Kompass-Bildschirm (F13, F42) mit echten Quellen: Kompass-Sensor und Position der Karte (halbsekündlich
 * gelesen) nur, solange die App [visible] ist; GPS-Kurs und Tempo aus [LiveSpeed]. Die Anzeige ist [CompassScreen].
 */
@Composable
fun LiveCompassScreen(
    location: () -> Location?,
    visible: Boolean,
    hasPermission: Boolean,
    staleAfterMs: Long,
    target: CompassTarget?,
    onAllowLocation: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    locationOn: Boolean = true,
    onLocationSettings: () -> Unit = {},
    denied: Boolean = false,
    onOpenAppSettings: () -> Unit = {},
    approximate: Boolean = false,
    onAllowPrecise: () -> Unit = {},
) {
    val context = LocalContext.current
    val altitudes = remember { AltitudeConverter() }
    val view = LocalView.current
    val sensor = remember {
        CompassSensor(context) { view.display?.rotation ?: DisplaySurface.ROTATION_0 }
    }
    var sensorHeading by remember { mutableStateOf<Double?>(null) }
    var unreliable by remember { mutableStateOf(false) }
    // Sensor nur, solange die App sichtbar ist (Akku); danach beginnt die Richtung frisch.
    DisposableEffect(sensor, visible) {
        sensorHeading = null
        if (visible) {
            sensor.start { heading, low ->
                sensorHeading = heading
                unreliable = low
            }
        }
        onDispose { sensor.stop() }
    }
    val readLocation by rememberUpdatedState(location)
    var fix by remember { mutableStateOf<CompassFix?>(null) }
    var courseHeading by remember { mutableStateOf<Double?>(null) }
    var stale by remember { mutableStateOf(false) }
    LaunchedEffect(staleAfterMs, visible) {
        // Kurs neu nach der Rückkehr: ein alter Kurs zeigte sonst im Stand eine falsche Richtung (wie Review PR #28).
        val speed = LiveSpeed()
        courseHeading = null
        var lastNanos = Long.MIN_VALUE
        while (visible) {
            val loc = readLocation()
            val isNew = loc != null && loc.elapsedRealtimeNanos != lastNanos
            if (loc != null && isNew) courseHeading = speed.update(loc.toCourseFix())
            // Auch ohne neue Position: Das Tempo läuft nach 30 s ab, die Position bei „ungefähr“ erst nach 15 min.
            fix = fix?.copy(speedMps = speed.at(SystemClock.elapsedRealtime()))
            if (loc != null && isNew) {
                lastNanos = loc.elapsedRealtimeNanos
                sensor.setPosition(loc.latitude, loc.longitude, if (loc.hasAltitude()) loc.altitude else 0.0, loc.time)
                val seaLevel = GpsSample.withSeaLevel(loc) { altitudes.addMslAltitudeToLocation(context, it) }
                fix = CompassFix.of(seaLevel, speed.at(SystemClock.elapsedRealtime()))
            }
            if (loc == null) fix = null
            stale = LocationState.fix(loc?.elapsedRealtimeNanos, SystemClock.elapsedRealtimeNanos(), staleAfterMs) == FixState.STALE
            // Ohne frische Position gilt auch der alte GPS-Kurs nicht mehr (Review PR #29).
            if (stale || loc == null) courseHeading = null
            delay(POLL_MS)
        }
    }
    CompassScreen(
        ui = CompassUi(
            hasPermission = hasPermission,
            fix = fix,
            stale = stale,
            heading = Compass.heading(sensorHeading, courseHeading),
            hasSensor = sensor.available,
            unreliable = unreliable && sensorHeading != null,
            target = target,
            locationOn = locationOn,
            denied = denied,
            approximate = approximate,
        ),
        onAllowLocation = onAllowLocation,
        onLocationSettings = onLocationSettings,
        onOpenAppSettings = onOpenAppSettings,
        onAllowPrecise = onAllowPrecise,
        onClose = onClose,
        modifier = modifier,
    )
}

/**
 * Anzeige: oben die Kompassrose (dreht mit der Blickrichtung, Norden rot) mit türkisem Pfeil zum Ziel, darunter
 * Blickrichtung und Quelle, das Ziel mit Luftlinie, dann Koordinaten, Genauigkeit, Tempo und Höhe — groß zum Ablesen.
 */
@Composable
fun CompassScreen(
    ui: CompassUi,
    onAllowLocation: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onLocationSettings: () -> Unit = {},
    onOpenAppSettings: () -> Unit = {},
    onAllowPrecise: () -> Unit = {},
) {
    val direction = if (ui.fix != null && ui.target != null) Compass.direction(ui.fix.point, ui.target.point, ui.heading) else null
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = TsDimens.screenPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.compass_title), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            TsHelpIcon(HelpPlace.COMPASS)
        }
        val headingText = ui.heading.degrees?.let { Compass.degrees(it) }
        // Vorleser: auf 10° gerundet, sonst sagte TalkBack bei jedem Zittern des Sensors die Richtung neu an (Review PR #29).
        val roseState = ui.heading.degrees?.let { stringResource(R.string.compass_rose_state, Compass.spokenDegrees(it)) }
            ?: stringResource(R.string.compass_rose_state_unknown)
        val roseDescription = stringResource(R.string.compass_rose)
        val arrowText = direction?.let { stringResource(R.string.compass_target_arrow, Compass.degrees(it.bearingDeg), Compass.distance(it.distanceM)) }
        CompassRose(
            headingDeg = ui.heading.degrees,
            arrowDeg = direction?.arrowDeg,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .size(ROSE_SIZE)
                .testTag(ROSE_TAG)
                .semantics {
                    contentDescription = roseDescription
                    stateDescription = listOfNotNull(roseState, arrowText).joinToString(". ")
                },
        )
        Text(
            headingText?.let { stringResource(R.string.compass_heading, it) } ?: stringResource(R.string.compass_heading_unknown),
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        Text(
            stringResource(
                // Mit Sensor, der noch nichts geliefert hat (Start, Rückkehr), nicht „kein Sensor“ sagen (Review PR #29).
                when {
                    ui.heading.origin == HeadingOrigin.SENSOR -> R.string.compass_source_sensor
                    ui.hasSensor -> R.string.compass_source_starting
                    ui.heading.origin == HeadingOrigin.COURSE -> R.string.compass_source_course
                    else -> R.string.compass_source_none
                },
            ),
            fontSize = 17.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (ui.unreliable) {
            Text(stringResource(R.string.compass_unreliable), fontSize = 18.sp, color = MaterialTheme.ts.warning)
        }
        TargetBox(ui.target, direction, hasFix = ui.fix != null, stale = ui.stale)
        FixValues(ui, onAllowLocation, onLocationSettings, onOpenAppSettings, onAllowPrecise)
        TsOutlinedButton(onClick = onClose, modifier = Modifier.fillMaxWidth().heightIn(min = TsDimens.buttonHeight)) {
            Text(stringResource(R.string.coordinates_close), fontSize = 18.sp)
        }
    }
}

@Composable
private fun TargetBox(target: CompassTarget?, direction: TargetDirection?, hasFix: Boolean, stale: Boolean) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (target == null) {
                Text(stringResource(R.string.compass_no_target), fontSize = 17.sp)
                return@Column
            }
            val name = target.name ?: stringResource(
                when (target.kind) {
                    TargetKind.POINT -> R.string.compass_target_point
                    TargetKind.MARKED -> R.string.compass_target_marked
                    TargetKind.NAVIGATION -> R.string.compass_target_navigation
                    TargetKind.PLAN -> R.string.compass_target_plan
                },
            )
            Text(stringResource(R.string.compass_target, name), fontSize = 19.sp, color = MaterialTheme.colorScheme.primary, maxLines = 2)
            if (direction != null) {
                Text(
                    stringResource(R.string.compass_target_line, Compass.distance(direction.distanceM), Compass.degrees(direction.bearingDeg)),
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag(TARGET_LINE_TAG),
                )
                // Nach GPS-Verlust gilt die Luftlinie ab der letzten Position — direkt am Ziel sagen (Review PR #29).
                if (stale) Text(stringResource(R.string.compass_target_stale), fontSize = 17.sp, color = MaterialTheme.colorScheme.error)
            } else if (!hasFix) {
                Text(stringResource(R.string.compass_target_waiting), fontSize = 17.sp)
            }
        }
    }
}

@Composable
private fun FixValues(
    ui: CompassUi,
    onAllowLocation: () -> Unit,
    onLocationSettings: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onAllowPrecise: () -> Unit,
) {
    val fix = ui.fix
    val switchedOff = ui.hasPermission && !ui.locationOn
    val approximate = ui.hasPermission && ui.locationOn && ui.approximate
    if (switchedOff) LocationOffBox(onLocationSettings)
    if (approximate) ApproximateOnlyBox(onAllowPrecise)
    when {
        !ui.hasPermission -> LocationPermissionBox(ui.denied, onAllowLocation, onOpenAppSettings)
        fix == null -> if (!switchedOff && !approximate) LocationSearching()
        else -> {
            Text(stringResource(R.string.compass_coordinates), fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(CoordinateFormat.line(fix.point, LocalAppSettings.current.coordinates), fontSize = 24.sp, fontWeight = FontWeight.Bold)
            if (ui.stale && !switchedOff && !approximate) {
                Text(
                    stringResource(R.string.location_searching),
                    fontSize = 19.sp,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            // Alte Position: das letzte Tempo gilt nicht mehr (Review PR #29).
            val speed = LiveSpeed.number(fix.speedMps.takeUnless { ui.stale })
            if (speed == null && !ui.stale && !switchedOff && !approximate) {
                Text(
                    stringResource(R.string.ridefix_no_speed),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                ValueTile(R.string.compass_accuracy, Compass.accuracy(fix.accuracyM), Modifier.weight(1f))
                ValueTile(R.string.compass_speed, speed?.let { "$it km/h" }, Modifier.weight(1f))
                ValueTile(R.string.compass_altitude, Compass.altitude(fix.altitudeM), Modifier.weight(1f))
            }
        }
    }
}

/** Kachel: kleine Überschrift, großer Wert; unbekannt = Strich (Vorleser hören „unbekannt“). */
@Composable
private fun ValueTile(label: Int, value: String?, modifier: Modifier) {
    val labelText = stringResource(label)
    val spoken = value ?: stringResource(R.string.compass_unknown_description)
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.semantics(mergeDescendants = true) { contentDescription = "$labelText $spoken" },
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
            // Zwei Zeilen erlaubt: bei großer Systemschrift bricht „15,0 km/h“ um statt abgeschnitten zu werden (Review PR #29).
            Text(labelText, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            Text(value ?: stringResource(R.string.compass_unknown), fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 2)
        }
    }
}

/**
 * Kompassrose: Ring mit Strichen alle 10°, N (rot), O, S, W; dreht um −[headingDeg], damit N nach Norden zeigt
 * (ohne Richtung Norden oben). Oben eine feste Marke = Richtung der Handy-Oberkante. [arrowDeg] = türkiser Pfeil zum Ziel.
 */
@Composable
private fun CompassRose(headingDeg: Double?, arrowDeg: Double?, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val ring = MaterialTheme.colorScheme.onSurfaceVariant
    val text = MaterialTheme.colorScheme.onSurface
    val north = MaterialTheme.ts.recording
    val arrow = MaterialTheme.colorScheme.primary
    val face = MaterialTheme.colorScheme.surfaceContainer
    Canvas(modifier = modifier) {
        val c = Offset(size.width / 2, size.height / 2)
        val r = size.minDimension / 2 * 0.92f
        drawCircle(face, radius = r, center = c)
        drawCircle(ring, radius = r, center = c, style = Stroke(width = 3.dp.toPx()))
        rotate(-(headingDeg ?: 0.0).toFloat(), c) {
            for (deg in 0 until 360 step 10) {
                val long = deg % 30 == 0
                val inner = r - (if (long) 18.dp else 10.dp).toPx()
                rotate(deg.toFloat(), c) {
                    drawLine(
                        if (deg == 0) north else ring,
                        Offset(c.x, c.y - r),
                        Offset(c.x, c.y - inner),
                        strokeWidth = (if (long) 3.dp else 1.5.dp).toPx(),
                    )
                }
            }
            listOf("N" to 0f, "O" to 90f, "S" to 180f, "W" to 270f).forEach { (letter, deg) ->
                rotate(deg, c) {
                    val layout = measurer.measure(
                        letter,
                        TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, color = if (letter == "N") north else text),
                    )
                    drawText(layout, topLeft = Offset(c.x - layout.size.width / 2f, c.y - r + 22.dp.toPx()))
                }
            }
        }
        arrowDeg?.let { drawTargetArrow(c, r * 0.62f, it.toFloat(), arrow) }
        // Feste Marke oben: dorthin zeigt das Handy.
        val mark = 12.dp.toPx()
        drawPath(
            Path().apply {
                moveTo(c.x, c.y - r + mark * 0.2f)
                lineTo(c.x - mark * 0.8f, c.y - r - mark)
                lineTo(c.x + mark * 0.8f, c.y - r - mark)
                close()
            },
            text,
        )
        drawCircle(ring, radius = 5.dp.toPx(), center = c)
    }
}

private fun DrawScope.drawTargetArrow(c: Offset, length: Float, deg: Float, color: Color) {
    rotate(deg, c) {
        val head = length * 0.38f
        val half = length * 0.22f
        val shaft = length * 0.08f
        drawPath(
            Path().apply {
                moveTo(c.x, c.y - length)
                lineTo(c.x - half, c.y - length + head)
                lineTo(c.x - shaft, c.y - length + head)
                lineTo(c.x - shaft, c.y + length * 0.35f)
                lineTo(c.x + shaft, c.y + length * 0.35f)
                lineTo(c.x + shaft, c.y - length + head)
                lineTo(c.x + half, c.y - length + head)
                close()
            },
            color,
        )
    }
}

private val ROSE_SIZE = 250.dp
internal const val ROSE_TAG = "compass_rose"
internal const val TARGET_LINE_TAG = "compass_target_line"
