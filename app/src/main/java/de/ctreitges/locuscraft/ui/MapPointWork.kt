package de.ctreitges.locuscraft.ui

import android.os.Bundle
import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.TrackStats
import de.ctreitges.locuscraft.ui.components.TsHelpButton
import kotlin.math.cos

/** Was „Punkt auf der Karte“ von der Karte braucht. */
interface PlacingMap {
    /** Kartenmitte, null = Karte noch nicht bereit. */
    fun center(): GeoPoint?
    fun zoom(): Double?
    fun metersPerPixel(): Double
    fun widthPx(): Int

    /** Gleitet hin und beendet Folgen; mit [closer] mindestens bis zur Wegebene heran. */
    fun glideTo(point: GeoPoint, closer: Boolean)
    fun stopFollowing()
    fun buzz()
}

/**
 * „Punkt auf der Karte“ (map-screen.md §2.8): Die Karte wird unter das Fadenkreuz geschoben. Langes Tippen, das Menü und
 * „Verschieben“ ([openAt]) führen in diesen einen Zustand; gespeichert ist darin noch nichts. „Liegt richtig“ gibt die
 * Stelle an [onPlace]. Liegt vor Ziel und Planer; beide sind nach „Abbrechen“ unverändert da.
 */
class MapPointController(
    private val map: PlacingMap,
    /** Das Kreuz ist weg; `cancelled` = der Nutzer hat abgebrochen, sonst hat etwas anderes die Karte übernommen. */
    private val onClosed: (cancelled: Boolean) -> Unit = {},
    private val clock: () -> Long = SystemClock::uptimeMillis,
    private val onPlace: (GeoPoint) -> Unit,
) {
    var active by mutableStateOf(false)
        private set

    /** Stelle, an die das Kreuz gehört; null = dort, wo die Karte gerade steht. */
    private var spot: GeoPoint? = null
    private var glidingUntil = 0L

    /** Aus dem Menü: Das Kreuz steht sofort in der Kartenmitte. */
    fun open() {
        close()
        active = true
        map.stopFollowing()
    }

    /** Kreuz an eine vorhandene Stelle („Verschieben“). */
    fun openAt(point: GeoPoint) {
        close()
        active = true
        glideTo(point, closer = true)
    }

    /** Langes Tippen: der schnelle Weg ohne Menü. Beim Planen gehört das Tippen dem Planer. */
    fun longPress(point: GeoPoint, planning: Boolean) {
        if (planning) return
        map.buzz()
        active = true
        glideTo(point)
    }

    /** „Abbrechen“ und Zurück-Taste: einen Schritt zurück. */
    fun cancel() = end(cancelled = true)

    /** Eine andere Arbeit übernimmt die Karte, oder der Punkt ist gespeichert. */
    fun close() = end(cancelled = false)

    private fun end(cancelled: Boolean) {
        if (!active) return
        active = false
        spot = null
        onClosed(cancelled)
    }

    /**
     * „Liegt richtig“. Das Kreuz bleibt, bis gespeichert ist: Wer das Formular abbricht, ist wieder an derselben Stelle.
     * Darum endet hier auch ein inzwischen eingeschaltetes Folgen.
     */
    fun place() {
        if (!active) return // zweiter Tipp, bevor die Leiste neu gezeichnet ist
        val here = spotNow() ?: return
        glideTo(here)
        onPlace(here)
    }

    /**
     * Die Stelle unter dem Kreuz. Solange die Karte noch gleitet oder nur um Bildpunkte daneben hält, zählt die gemeinte
     * Stelle, sonst die Kartenmitte.
     */
    fun spotNow(): GeoPoint? {
        val center = map.center()
        val meant = spot ?: return center
        if (center == null || clock() < glidingUntil) return meant
        return if (TrackStats.distanceMeters(meant, center) <= NEAR_PX * map.metersPerPixel()) meant else center
    }

    private fun glideTo(point: GeoPoint, closer: Boolean = false) {
        spot = point
        glidingUntil = clock() + GLIDE_MS
        map.glideTo(point, closer)
    }

    /** Rückt die Karte um ein Zehntel der Bildbreite; der Weg für Vorleser statt Schieben. */
    fun nudge(to: Compass4) {
        val from = spotNow() ?: return
        val radians = map.widthPx() * map.metersPerPixel() / 10 / EARTH_RADIUS_M
        val lat = from.lat + Math.toDegrees(radians * to.north)
        glideTo(GeoPoint(lat, from.lon + Math.toDegrees(radians * to.east / cos(Math.toRadians(from.lat)))))
    }

    /** Karte zu weit weg zum genauen Treffen. Liest den Maßstab, damit die Anzeige beim Zoomen nachkommt. */
    fun tooFarAway(): Boolean = map.metersPerPixel() > 0 && (map.zoom() ?: CLOSE_ZOOM) < CLOSE_ZOOM

    /**
     * Führt [block] aus, das von sich aus Folgen einschalten kann (Aufzeichnung startet). Steht das Kreuz, bleibt die
     * Karte danach an seiner Stelle.
     */
    fun holdStill(block: () -> Unit) {
        val here = if (active) spotNow() else null
        block()
        here?.let(::glideTo)
    }

    /**
     * Kurzes Tippen, solange das Fadenkreuz steht: Es setzt keinen Planerpunkt und öffnet keinen gespeicherten Punkt,
     * sondern klappt höchstens den offenen Bereich zu. false = gehört nicht hierher.
     */
    fun tapMap(closePanel: (() -> Unit)?): Boolean {
        if (active) closePanel?.invoke()
        return active
    }

    fun saveState(out: Bundle) {
        out.putBoolean(KEY_ACTIVE, active)
        if (active) spotNow()?.let { out.putDoubleArray(KEY_SPOT, doubleArrayOf(it.lat, it.lon)) }
    }

    fun restoreState(saved: Bundle?) {
        active = saved?.getBoolean(KEY_ACTIVE) ?: false
        spot = saved?.getDoubleArray(KEY_SPOT)?.let { (lat, lon) -> GeoPoint(lat, lon) }
    }

    private companion object {
        const val KEY_ACTIVE = "mapPoint.active"
        const val KEY_SPOT = "mapPoint.spot"
    }
}

/** Himmelsrichtungen zum Rücken des Kreuzes. */
enum class Compass4(@StringRes val label: Int, val north: Int, val east: Int) {
    NORTH(R.string.pointplace_north, 1, 0),
    SOUTH(R.string.pointplace_south, -1, 0),
    EAST(R.string.pointplace_east, 0, 1),
    WEST(R.string.pointplace_west, 0, -1),
}

/** Neuer Punkt gespeichert: Erst jetzt enden das Fadenkreuz und das Ziel, aus dem er entstand. */
fun newPointSaved(at: GeoPoint, mapPoint: MapPointController, coords: CoordinatesController) {
    mapPoint.close()
    if (coords.target == at) coords.clearTarget()
}

/** Leiste dazu; [moving] = ein gespeicherter Punkt bekommt eine neue Stelle, sonst entsteht ein neuer. */
@Composable
fun mapPointWork(controller: MapPointController, planning: Boolean, moving: Boolean = false): BarWork {
    val farAway by remember(controller) { derivedStateOf(controller::tooFarAway) }
    val nudges = Compass4.entries.map { to -> CustomAccessibilityAction(stringResource(to.label)) { controller.nudge(to); true } }
    return BarWork(
        id = MAP_POINT_WORK,
        left = null,
        middle = BarPlace(R.drawable.ic_check, stringResource(R.string.mappoint_place), tinted = true, onClick = controller::place),
        right = BarPlace(R.drawable.ic_close, stringResource(R.string.point_cancel), tinted = true, onClick = controller::cancel),
        tapHint = if (farAway) stringResource(R.string.pointplace_closer) else null,
        crosshair = true,
        line = {
            Text(
                stringResource(R.string.mappoint_hint), style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { customActions = nudges },
            )
        },
        details = {
            Text(stringResource(if (moving) R.string.pointplace_about_move else R.string.mappoint_about), style = MaterialTheme.typography.bodyLarge)
            // Beim Planen setzt langes Tippen keinen Punkt.
            if (!planning && !moving) Text(stringResource(R.string.map_point_hint), style = MaterialTheme.typography.bodyLarge)
            TsHelpButton(HelpPlace.POINT_ON_MAP, Modifier.fillMaxWidth())
        },
    )
}

/**
 * Fadenkreuz mit freier Mitte; der breite Rand darunter hält es auf heller wie dunkler Karte sichtbar. Vorleser sagen beim
 * Erscheinen, was zu tun ist (`paneTitle`; an der antippbaren Zeile in der Leiste stürzte Compose damit ab).
 */
@Composable
internal fun MapCrosshair(modifier: Modifier = Modifier) {
    val edge = MaterialTheme.colorScheme.surface
    val line = MaterialTheme.colorScheme.onSurface
    val sentence = stringResource(R.string.mappoint_hint)
    Canvas(modifier.size(CROSSHAIR_SIZE).testTag(CROSSHAIR_TAG).semantics { paneTitle = sentence }) {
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

/**
 * Für den Rat neben der Kompassnadel: Er fällt weg, sobald seine gemessene Fläche das [MapCrosshair] in der Mitte von [area] berühren würde.
 * Neben dem Kreuz (Handy quer) darf er stehen. [top] und [edge] sind sein Abstand nach oben und der seiner Zeile zum rechten Rand.
 */
internal fun Modifier.clearOfCrosshair(area: DpSize, top: Dp, edge: Dp) = layout { measurable, constraints ->
    val advice = measurable.measure(constraints)
    val reach = CROSSHAIR_SIZE / 2
    val right = area.width - edge - (constraints.maxWidth - advice.width).toDp()
    val covers = top + advice.height.toDp() > area.height / 2 - reach && right > area.width / 2 - reach
    if (covers) layout(0, 0) {} else layout(advice.width, advice.height) { advice.place(0, 0) }
}

internal const val CROSSHAIR_TAG = "map_crosshair"
private const val MAP_POINT_WORK = "work-map-point"
private val CROSSHAIR_SIZE = 72.dp

/** Ab hier trifft man genau genug; der kleine Abzug, weil die Karte beim Gleiten knapp unter der vollen Stufe stehen bleiben kann. */
private const val CLOSE_ZOOM = 14.0 - 0.05

/** Die Karte gleitet 600 ms (`MapCamera.CAMERA_ANIMATION_MS`), Mapsforge nach eigener Uhr; etwas Zugabe. */
private const val GLIDE_MS = 800L

/** Rund 2 dp: So weit darf die Mitte nach dem Gleiten neben der gemeinten Stelle liegen. */
private const val NEAR_PX = 5.0
private const val EARTH_RADIUS_M = 6_371_000.0
