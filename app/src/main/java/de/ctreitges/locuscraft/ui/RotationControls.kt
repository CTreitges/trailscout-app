package de.ctreitges.locuscraft.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.location.LocationAccess
import de.ctreitges.locuscraft.location.LocationController
import de.ctreitges.locuscraft.map.MapRotation
import de.ctreitges.locuscraft.map.NeedleState
import de.ctreitges.locuscraft.map.RotationMode
import de.ctreitges.locuscraft.ui.theme.TsDimens
import de.ctreitges.locuscraft.ui.theme.ts
import kotlin.math.roundToInt

/**
 * Runde Kompassnadel, 56 dp (F12): Das „N“ zeigt immer nach Norden, das Zeichen darin den geltenden Drehmodus
 * ([drawNeedleSign]); Antippen öffnet [RotationSheet]. [bearing] wird erst beim Zeichnen gelesen: Dreht die Karte,
 * zeichnet nur die Nadel neu. Für Vorleser nennt der Zustand Modus und Drehung.
 * Kein MapLibre-Kompass: der ist klein und verschwindet bei Norden oben (Entscheidungs-Log 02.12.).
 */
@Composable
internal fun CompassNeedle(needle: NeedleState, bearing: () -> Float, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val currentBearing by rememberUpdatedState(bearing)
    val degrees by remember { derivedStateOf { MapRotation.normalize(currentBearing().toDouble()).roundToInt() % 360 } }
    val description = stringResource(R.string.rotation_needle)
    val state = needleDescription(needle, degrees)
    val north = MaterialTheme.ts.recording
    val sign = MaterialTheme.colorScheme.onSurface
    val south = MaterialTheme.colorScheme.onSurfaceVariant
    val northUp = needle.shown == RotationMode.NORTH_UP
    // In dp: Teil des Zeichens, sonst läge das „N“ bei großer Systemschrift über der Nadel (M8).
    val letter = if (northUp) 24.dp else 13.dp
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = 4.dp,
        modifier = modifier
            .size(TsDimens.buttonHeight)
            .testTag(NEEDLE_TAG)
            .semantics {
                contentDescription = description
                stateDescription = state
            },
    ) {
        Box(Modifier.fillMaxSize()) {
            // Gehrichtung und Blickrichtung zeigen nach oben, egal wie die Karte liegt; der Rest dreht mit Norden mit:
            // Karte um b° gedreht → Norden liegt b° gegen den Uhrzeigersinn.
            val turns = Modifier.fillMaxSize().graphicsLayer { rotationZ = -bearing() }
            Canvas((if (MapRotation.isAuto(needle.shown)) Modifier.fillMaxSize() else turns).testTag(needleSignTag(needle))) {
                drawNeedleSign(needle, north, sign, south)
            }
            Box(turns) {
                Text(
                    text = "N",
                    fontSize = with(LocalDensity.current) { letter.toSp() },
                    lineHeight = with(LocalDensity.current) { (letter + 1.dp).toSp() },
                    fontWeight = FontWeight.Bold,
                    color = north,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = if (northUp) 19.dp else 3.dp),
                )
            }
        }
    }
}

/** Zum Vorlesen, z. B. „Gehrichtung oben. Karte um 90 Grad gedreht“. */
@Composable
private fun needleDescription(needle: NeedleState, degrees: Int): String {
    val chosen = stringResource(rotationLabel(needle.chosen))
    val mode = when {
        needle.resting -> stringResource(R.string.rotation_needle_rests, chosen)
        needle.compassInstead -> stringResource(R.string.rotation_needle_no_gps, chosen)
        else -> chosen
    }
    if (degrees == 0 && needle.chosen == RotationMode.NORTH_UP) return mode
    val turned = if (degrees == 0) stringResource(R.string.rotation_needle_north) else stringResource(R.string.rotation_needle_turned, degrees)
    return stringResource(R.string.rotation_needle_state, mode, turned)
}

private fun rotationLabel(mode: RotationMode): Int = when (mode) {
    RotationMode.NORTH_UP -> R.string.shell_rotation_north
    RotationMode.COURSE_UP -> R.string.shell_rotation_course
    RotationMode.COMPASS -> R.string.shell_rotation_view
    RotationMode.FREE -> R.string.rotation_needle_free
}

/**
 * Das Zeichen in der Nadel, ohne das „N“. Maße in 56steln der Breite, also dp:
 * - Norden oben: Dreieck über dem großen „N“.
 * - Gehrichtung oben: Pfeilspitze, dahinter zwei Punkte als gegangener Weg.
 * - Blickrichtung oben: Punkt mit offenem Fächer nach oben, das Blickfeld.
 * - Von Hand gedreht: schlichte Nadel mit zwei Hälften.
 *
 * [NeedleState.resting] zeichnet nur den Umriss: gewählt, aber die Karte dreht gerade nicht mit.
 */
internal fun DrawScope.drawNeedleSign(needle: NeedleState, north: Color, sign: Color, south: Color) {
    val u = size.width / 56f
    fun shape(vararg points: Pair<Float, Float>) = Path().apply {
        points.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x * u, y * u) else lineTo(x * u, y * u) }
        close()
    }
    val style = if (needle.resting) Stroke(width = 1.8f * u, join = StrokeJoin.Round) else Fill
    when (needle.shown) {
        RotationMode.NORTH_UP -> drawPath(shape(28f to 6f, 37f to 18f, 19f to 18f), north)
        RotationMode.COURSE_UP -> {
            drawPath(shape(28f to 16f, 37f to 31f, 28f to 27.5f, 19f to 31f), sign, style = style)
            listOf(33.5f, 39f).forEach { drawCircle(sign, radius = 1.8f * u, center = Offset(28f * u, it * u)) }
        }
        RotationMode.COMPASS -> {
            fun around(radius: Float) = Rect(Offset(28f * u, 37f * u), radius * u)
            val view = Path().apply {
                arcTo(around(17f), VIEW_START, VIEW_SWEEP, forceMoveTo = true)
                arcTo(around(6f), VIEW_START + VIEW_SWEEP, -VIEW_SWEEP, forceMoveTo = false)
                close()
            }
            drawPath(view, sign, style = style)
            drawCircle(sign, radius = 3f * u, center = Offset(28f * u, 37f * u))
        }
        RotationMode.FREE -> {
            drawPath(shape(28f to 18f, 20.7f to 33f, 35.3f to 33f), north)
            drawPath(shape(28f to 48f, 20.7f to 33f, 35.3f to 33f), south)
            drawCircle(south, radius = 3.6f * u, center = Offset(28f * u, 33f * u))
        }
    }
}

/**
 * Blatt „Kartendrehung“, von der Nadel und aus dem Menü. Frei gedreht (mit zwei Fingern) ist keine Wahl: Dann ist
 * nichts markiert. Eine erneute Wahl von „Norden oben“ richtet die Karte wieder aus. Dreht der Kompass ersatzweise,
 * steht das unter der gewählten Option; Quelle ist wie bei der Nadel [LocationController.needle].
 */
@Composable
internal fun RotationSheet(location: LocationController, requestLocation: () -> Unit, onDismiss: () -> Unit) = ChoiceSheet(
    stringResource(R.string.shell_rotation),
    listOf(RotationMode.NORTH_UP, RotationMode.COURSE_UP, RotationMode.COMPASS).map { mode ->
        val selected = location.rotation == mode
        val hint = if (selected && location.needle.compassInstead) stringResource(R.string.rotation_no_course_hint) else null
        ChoiceOption(stringResource(rotationLabel(mode)), selected, hint) {
            location.chooseRotation(mode)
            // Ohne Standort dreht nichts mit: wie beim Folgen nach der Erlaubnis fragen (Review PR #28).
            if (location.access == LocationAccess.NONE && MapRotation.isAuto(mode)) requestLocation()
        }
    },
    onDismiss,
    HelpPlace.MAP_ROTATION,
)

/** Blickfeld: 70° breit, Mitte oben (0° = rechts, im Uhrzeigersinn). */
private const val VIEW_START = -125f
private const val VIEW_SWEEP = 70f

internal const val NEEDLE_TAG = "rotation_needle"

/** Name der gezeichneten Form, für Tests. */
internal fun needleSignTag(needle: NeedleState) = "needle_${needle.shown}" + if (needle.resting) "_resting" else ""
