package de.ctreitges.locuscraft.ui

import android.os.Bundle
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.components.TsHelpButton

/**
 * „Punkt auf der Karte“ (map-screen.md §2.8): Die Karte wird unter das Fadenkreuz geschoben, „Hier setzen“ öffnet das
 * Punkt-Formular mit der Kartenmitte ([onPlace]). Liegt vor Ziel und Planer; beide sind nach „Beenden“ unverändert da.
 */
class MapPointController(private val onPlace: (GeoPoint) -> Unit) {
    var active by mutableStateOf(false)
        private set

    fun open() {
        active = true
    }

    fun close() {
        active = false
    }

    /** Bleibt offen, bis der Punkt gespeichert ist: Wer das Formular abbricht, kann die Stelle noch verschieben. */
    fun place(center: GeoPoint?) {
        center?.let(onPlace)
    }

    /** Langes Tippen: der schnelle Weg ohne Menü. Beim Planen gehört das Tippen dem Planer. */
    fun longPress(point: GeoPoint, planning: Boolean) {
        if (!planning) onPlace(point)
    }

    /**
     * Kurzes Tippen, solange das Fadenkreuz steht: Es setzt keinen Planerpunkt und öffnet keinen gespeicherten Punkt,
     * sondern klappt höchstens den offenen Bereich zu. false = gehört nicht hierher.
     */
    fun tapMap(closePanel: (() -> Unit)?): Boolean {
        if (active) closePanel?.invoke()
        return active
    }

    fun saveState(out: Bundle) = out.putBoolean(KEY_ACTIVE, active)

    fun restoreState(saved: Bundle?) {
        active = saved?.getBoolean(KEY_ACTIVE) ?: false
    }

    private companion object {
        const val KEY_ACTIVE = "mapPoint.active"
    }
}

/** Neuer Punkt gespeichert: Erst jetzt enden das Fadenkreuz und das Ziel, aus dem er entstand. */
fun newPointSaved(at: GeoPoint, mapPoint: MapPointController, coords: CoordinatesController) {
    mapPoint.close()
    if (coords.target == at) coords.clearTarget()
}

/** Leiste dazu; [center] = Kartenmitte in dem Moment, in dem „Hier setzen“ getippt wird. */
@Composable
fun mapPointWork(controller: MapPointController, planning: Boolean, center: () -> GeoPoint?): BarWork = BarWork(
    id = MAP_POINT_WORK,
    left = null,
    middle = BarPlace(R.drawable.ic_check, stringResource(R.string.mappoint_place), tinted = true, onClick = { controller.place(center()) }),
    right = BarPlace(
        R.drawable.ic_close, stringResource(R.string.mappoint_close), stringResource(R.string.mappoint_close_spoken),
        tinted = true, onClick = controller::close,
    ),
    tapHint = stringResource(R.string.mappoint_hint),
    crosshair = true,
    line = { Text(stringResource(R.string.mappoint_open), style = MaterialTheme.typography.titleMedium) },
    details = {
        Text(stringResource(R.string.mappoint_about), style = MaterialTheme.typography.bodyLarge)
        // Beim Planen setzt langes Tippen keinen Punkt.
        if (!planning) Text(stringResource(R.string.map_point_hint), style = MaterialTheme.typography.bodyLarge)
        TsHelpButton(HelpPlace.POINT_ON_MAP, Modifier.fillMaxWidth())
    },
)

/** Fadenkreuz mit freier Mitte; der breite Rand darunter hält es auf heller wie dunkler Karte sichtbar. */
@Composable
internal fun MapCrosshair(modifier: Modifier = Modifier) {
    val edge = MaterialTheme.colorScheme.surface
    val line = MaterialTheme.colorScheme.onSurface
    Canvas(modifier.size(CROSSHAIR_SIZE).testTag(CROSSHAIR_TAG)) {
        fun cross(color: Color, width: Dp) {
            val gap = 7.dp.toPx()
            val end = size.width / 2 - 4.dp.toPx()
            for (direction in listOf(Offset(1f, 0f), Offset(-1f, 0f), Offset(0f, 1f), Offset(0f, -1f))) {
                drawLine(color, center + direction * gap, center + direction * end, width.toPx(), StrokeCap.Round)
            }
            drawCircle(color, radius = width.toPx() * 0.6f)
        }
        cross(edge, 7.dp)
        cross(line, 3.dp)
    }
}

internal const val CROSSHAIR_TAG = "map_crosshair"
private const val MAP_POINT_WORK = "work-map-point"
private val CROSSHAIR_SIZE = 72.dp
