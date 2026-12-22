package de.ctreitges.locuscraft.compass

import de.ctreitges.locuscraft.map.MapRotation
import de.ctreitges.locuscraft.navigation.GuidanceSession
import de.ctreitges.locuscraft.track.GeoPoint
import java.util.Locale
import kotlin.math.roundToInt

/** Woher das Ziel des Kompass-Bildschirms kommt (Vorrang in [CompassTargets.pick]). */
enum class TargetKind { POINT, MARKED, NAVIGATION, PLAN }

/** Ziel für Pfeil und Luftlinie; [name] = Name des Punkts bzw. Suchtreffers, null = ohne Namen. */
data class CompassTarget(val point: GeoPoint, val name: String?, val kind: TargetKind)

/** Woher die Richtung des Handys kommt. */
enum class HeadingOrigin {
    /** Kompass-Sensor (Rotationsvektor). */
    SENSOR,

    /** Kein Sensor: Richtung aus dem GPS-Kurs, nur in Bewegung. */
    COURSE,

    /** Noch keine Richtung (ohne Sensor im Stand). */
    NONE,
}

/** Richtung, in die das Handy zeigt (0 = Nord, im Uhrzeigersinn), oder null mit [origin] NONE. */
data class Heading(val degrees: Double?, val origin: HeadingOrigin)

/**
 * Richtung zum Ziel: [distanceM] Luftlinie, [bearingDeg] Kompassrichtung (0 = Nord), [arrowDeg] Winkel des Pfeils auf
 * dem Bildschirm gegen die Handy-Oberkante (im Uhrzeigersinn). Ohne Richtung des Handys zeigt der Pfeil mit Norden oben.
 */
data class TargetDirection(val distanceM: Double, val bearingDeg: Double, val arrowDeg: Double)

/**
 * Regeln des GPS-/Kompass-Bildschirms (F13, F42), ohne Android — damit sie per Unit-Test prüfbar sind und später auch
 * auf einer Uhr laufen (Garmin-Leitplanke).
 */
object Compass {
    private val GERMAN = Locale.GERMANY

    /**
     * Richtung des Handys: mit Sensor dessen Wert, ohne Sensor der GPS-Kurs (der im Stand stehen bleibt, siehe
     * `CourseTracker`). Hat der Sensor noch nichts geliefert, hilft der Kurs aus.
     */
    fun heading(sensorDeg: Double?, courseDeg: Double?): Heading = when {
        sensorDeg != null -> Heading(MapRotation.normalize(sensorDeg), HeadingOrigin.SENSOR)
        courseDeg != null -> Heading(MapRotation.normalize(courseDeg), HeadingOrigin.COURSE)
        else -> Heading(null, HeadingOrigin.NONE)
    }

    /** Luftlinie und Pfeil von [here] zu [target]; Pfeilwinkel = Kompassrichtung minus Richtung des Handys. */
    fun direction(here: GeoPoint, target: GeoPoint, heading: Heading): TargetDirection {
        val line = GuidanceSession.beeline(here, target)
        val arrow = MapRotation.normalize(line.bearingDeg - (heading.degrees ?: 0.0))
        return TargetDirection(line.distanceM, line.bearingDeg, arrow)
    }

    /**
     * Gleitender Mittelwert über den Kreis für den Sensor (359° → 1° geht über Norden): ruhige Rose ohne Zittern.
     * [alpha] = Anteil des neuen Werts.
     */
    fun smooth(previous: Double?, raw: Double, alpha: Double = SENSOR_ALPHA): Double =
        if (previous == null) MapRotation.normalize(raw) else MapRotation.normalize(previous + alpha * MapRotation.angleDiff(previous, raw))

    /** „19° Nord“ — Grad ganzzahlig (360 wird 0) und eine der acht Himmelsrichtungen (je 45°) als Wort. */
    fun degrees(deg: Double): String {
        val whole = deg.roundToInt().mod(360)
        return "$whole° ${GuidanceSession.compassWord(whole.toDouble())}"
    }

    /** Wie [degrees], aber auf 10° gerundet: für Vorleser, die bei jeder Änderung neu ansagen. */
    fun spokenDegrees(deg: Double): String = degrees((deg / 10).roundToInt() * 10.0)

    /**
     * „21,8 km“ ab 1 km mit einer Nachkommastelle, darunter auf 10 m, unter 100 m auf ganze Meter. Erst runden, dann die
     * Einheit wählen: 996 m wird „1,0 km“, nicht „1000 m“ (Review PR #29).
     */
    fun distance(meters: Double): String {
        val tens = (meters / 10).roundToInt() * 10
        return when {
            tens >= 1000 -> String.format(GERMAN, "%.1f km", meters / 1000)
            meters >= 100 -> "$tens m"
            else -> "${meters.roundToInt()} m"
        }
    }

    /** Höhe über dem Meer in ganzen Metern; null = unbekannt. */
    fun altitude(altitudeM: Double?): String? = altitudeM?.takeIf { it.isFinite() }?.let { "${it.roundToInt()} m" }

    /** Genauigkeit „± 8 m“; null = unbekannt. */
    fun accuracy(accuracyM: Float?): String? = accuracyM?.takeIf { it.isFinite() && it >= 0f }?.let { "± ${it.roundToInt()} m" }

    /** Sensor-Glättung: Anteil des neuen Werts je Messung (≈ 20 Hz → ruhig, folgt einer Drehung in ≈ ¼ s). */
    const val SENSOR_ALPHA = 0.25
}

/**
 * Welches Ziel der Kompass zeigt (Entscheidungs-Log 02.12.): ein ausdrücklich gewählter Punkt („Kompass“ im
 * Punkt-Bildschirm) geht vor; sonst die markierte Stelle (Suchtreffer, eingegebene Koordinaten — das Letzte, was der
 * Nutzer gerade gewählt hat), dann das Ende der laufenden Navigation, zuletzt das Ende der Routenplanung.
 */
object CompassTargets {
    fun pick(
        point: CompassTarget?,
        marked: GeoPoint?,
        markedName: String?,
        navigationLine: List<GeoPoint>?,
        navigationName: String?,
        plan: List<GeoPoint>,
    ): CompassTarget? = when {
        point != null -> point
        marked != null -> CompassTarget(marked, markedName, TargetKind.MARKED)
        !navigationLine.isNullOrEmpty() -> CompassTarget(navigationLine.last(), navigationName, TargetKind.NAVIGATION)
        // Ein einzelner Planerpunkt ist nur der Start, noch kein Ziel.
        plan.size >= 2 -> CompassTarget(plan.last(), null, TargetKind.PLAN)
        else -> null
    }
}
