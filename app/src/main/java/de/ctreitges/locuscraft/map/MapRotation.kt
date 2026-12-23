package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.navigation.GuidanceSession
import de.ctreitges.locuscraft.track.GeoPoint

/**
 * Wie die Karte gedreht ist (F12). Gewählt wird im Blatt „Kartendrehung“ (Nadel oder Menü); [FREE] entsteht nur
 * durch die Zwei-Finger-Drehung und hält die Karte, wie der Nutzer sie gedreht hat.
 */
enum class RotationMode {
    /** Norden oben. */
    NORTH_UP,

    /** Fahrtrichtung oben: die Karte dreht mit dem GPS-Kurs, erst ab [CourseTracker.MIN_SPEED_MPS]. */
    COURSE_UP,

    /** Blickrichtung oben: die Karte dreht mit dem Kompass-Sensor. */
    COMPASS,

    /** Von Hand gedreht: bleibt so, bis der Nutzer im Blatt einen Modus wählt. */
    FREE,
}

/** Welchen Kamera-Modus die Standort-Komponente bekommt (unabhängig von MapLibre, darum testbar). */
enum class FollowCamera {
    /** Karte folgt nicht; Drehung und Position bleiben, wie sie sind. */
    NONE,

    /** Karte folgt der Position, die Drehung bleibt. */
    POSITION,

    /** Karte folgt der Position und dreht mit der Richtung aus der [HeadingSource]. */
    POSITION_AND_HEADING,
}

/** Woher die Richtung kommt, die Pfeil und (beim Drehen) Karte zeigen. */
enum class HeadingSource { SENSOR, COURSE }

/**
 * Was die Kompassnadel zeigt: [chosen] ist im Blatt markiert, [shown] ist gezeichnet. Beide unterscheiden sich nur, wenn
 * „Gehrichtung oben“ ohne GPS-Kurs mit dem Kompass dreht. [resting]: Der Modus ist gewählt, aber die Karte folgt gerade
 * nicht und dreht darum auch nicht von selbst.
 */
data class NeedleState(val chosen: RotationMode, val shown: RotationMode = chosen, val resting: Boolean = false) {
    /** „Gehrichtung oben“ gewählt, aber mangels GPS-Kurs dreht der Kompass die Karte. */
    val compassInstead: Boolean get() = shown != chosen
}

/**
 * Regeln für die Kartendrehung, ohne Android. Entscheidung (Entscheidungs-Log 02.12.): Die Karte dreht nur von selbst,
 * solange sie dem Standort folgt — verschiebt der Nutzer die Karte, bleibt die Drehung stehen, bis er wieder „Folgen“
 * tippt. Sonst drehte sich die Karte unter dem Finger weg, und MapLibre beendet bei jeder Kamerafahrt der App
 * (Track zeigen, Karte wechseln) ohnehin die Kamera-Verfolgung.
 */
object MapRotation {
    /** Reihum; aus „frei gedreht“ zurück zu „Norden oben“. */
    fun next(mode: RotationMode): RotationMode = when (mode) {
        RotationMode.NORTH_UP -> RotationMode.COURSE_UP
        RotationMode.COURSE_UP -> RotationMode.COMPASS
        RotationMode.COMPASS -> RotationMode.NORTH_UP
        RotationMode.FREE -> RotationMode.NORTH_UP
    }

    /** Zwei-Finger-Drehung: Nutzer hat Vorrang, die Karte bleibt danach so gedreht. */
    fun onRotateGesture(): RotationMode = RotationMode.FREE

    /** Dreht der Modus die Karte von selbst? */
    fun isAuto(mode: RotationMode): Boolean = mode == RotationMode.COURSE_UP || mode == RotationMode.COMPASS

    fun camera(mode: RotationMode, following: Boolean): FollowCamera = when {
        !following -> FollowCamera.NONE
        isAuto(mode) -> FollowCamera.POSITION_AND_HEADING
        else -> FollowCamera.POSITION
    }

    /**
     * Pfeil und Karte: im Modus „Fahrtrichtung“ der GPS-Kurs, sonst der Kompass (Pfeil zeigt die Blickrichtung).
     * Kommen keine GPS-Positionen an ([courseFeed] false: nur „ungefähr“ erlaubt, kein GPS, App im Hintergrund), dreht
     * auch „Fahrtrichtung“ mit dem Kompass — sonst bliebe die Karte stumm stehen (Review PR #28).
     */
    fun headingSource(mode: RotationMode, courseFeed: Boolean): HeadingSource =
        if (mode == RotationMode.COURSE_UP && courseFeed) HeadingSource.COURSE else HeadingSource.SENSOR

    /** Was die Nadel zeigt; [courseFeed] wie bei [headingSource]. */
    fun needle(mode: RotationMode, following: Boolean, courseFeed: Boolean): NeedleState = when {
        !isAuto(mode) -> NeedleState(mode)
        !following -> NeedleState(mode, resting = true)
        headingSource(mode, courseFeed) == HeadingSource.SENSOR -> NeedleState(mode, shown = RotationMode.COMPASS)
        else -> NeedleState(mode)
    }

    /**
     * Modus beim Start: nach Neuaufbau der Activity der gesicherte Zustand ([instance], auch „frei gedreht“ — die Karte
     * kommt gedreht zurück), sonst der gespeicherte Modus ([stored]); unbekannt → Norden oben.
     */
    fun restore(instance: String?, stored: String?): RotationMode =
        RotationMode.entries.firstOrNull { it.name == instance } ?: restore(stored)

    /** Drehung, auf die „Folgen“ und ein Moduswechsel die Karte bringen: Norden oben → 0°, sonst bleibt sie (null). */
    fun bearingOnSwitch(mode: RotationMode): Double? = if (mode == RotationMode.NORTH_UP) 0.0 else null

    /** Gespeicherter Modus beim Start; unbekannt oder „frei“ → Norden oben. */
    fun restore(saved: String?): RotationMode =
        RotationMode.entries.firstOrNull { it.name == saved && it != RotationMode.FREE } ?: RotationMode.NORTH_UP

    /** Kleinster Winkel von [from] nach [to] in Grad, im Bereich (-180, 180]; positiv = im Uhrzeigersinn. */
    fun angleDiff(from: Double, to: Double): Double {
        val d = ((to - from) % 360.0 + 540.0) % 360.0 - 180.0
        return if (d == -180.0) 180.0 else d
    }

    /** Winkel in [0, 360). */
    fun normalize(deg: Double): Double = (deg % 360.0 + 360.0) % 360.0
}

/** Eine Position für den Kurs; [speedMps] und [bearingDeg] nur, wenn der Empfänger sie liefert. */
data class CourseFix(
    val point: GeoPoint,
    val timeMs: Long,
    val accuracyM: Float? = null,
    val speedMps: Float? = null,
    val bearingDeg: Float? = null,
)

/**
 * GPS-Kurs für „Fahrtrichtung oben“: unter ≈ 2 km/h bleibt der letzte Kurs stehen (kein Zittern im Stand), darüber
 * glättet ein Tiefpass über den Kreis (350° → 10° geht über Norden, nicht über Süden).
 *
 * Liefert der Empfänger Tempo und Kurs (Doppler, auf dem Pixel üblich), zählen diese. Sonst rechnet der Tracker beides
 * aus dem Weg seit dem letzten Bezugspunkt — aber erst, wenn der Weg beide Genauigkeiten zusammen und [MIN_STEP_M]
 * übersteigt; Springen der Position im Stand ändert den Kurs so nicht. Das Tempo zum Anzeigen misst `LiveSpeed` strenger.
 */
class CourseTracker(
    private val minSpeedMps: Double = MIN_SPEED_MPS,
    private val alpha: Double = ALPHA,
) {
    /** Geglätteter Kurs in Grad oder null, solange sich noch nichts bewegt hat. */
    var heading: Double? = null
        private set

    private var anchor: CourseFix? = null

    /** Neue Position; Rückgabe ist der Kurs danach (unverändert im Stand). */
    fun update(fix: CourseFix): Double? {
        val raw = rawCourse(fix) ?: return heading
        val current = heading
        heading = if (current == null) MapRotation.normalize(raw) else MapRotation.normalize(current + alpha * MapRotation.angleDiff(current, raw))
        return heading
    }

    /** Kurs dieser Position oder null, wenn zu langsam bzw. noch nicht genug Weg. */
    private fun rawCourse(fix: CourseFix): Double? {
        val speed = fix.speedMps
        val bearing = fix.bearingDeg
        if (speed != null) {
            if (speed < minSpeedMps) {
                anchor = fix
                return null
            }
            if (bearing != null) {
                anchor = fix
                return bearing.toDouble()
            }
        }
        val from = anchor
        if (from == null || fix.timeMs <= from.timeMs) {
            if (from == null) anchor = fix
            return null
        }
        val line = GuidanceSession.beeline(from.point, fix.point)
        val elapsedMs = fix.timeMs - from.timeMs
        val computedSpeed = line.distanceM / (elapsedMs / 1000.0)
        // Beide Positionen können je um ihre Genauigkeit daneben liegen: erst mehr Weg als beide zusammen ist Bewegung.
        val minStep = maxOf(MIN_STEP_M, (from.accuracyM ?: 0f).toDouble() + (fix.accuracyM ?: 0f).toDouble())
        if (line.distanceM < minStep) {
            // Noch zu wenig Weg: Bezugspunkt bleibt, damit langsames Gehen sich aufsummiert. Steht das Gerät lange
            // (Weg in dieser Zeit unter Mindesttempo), rückt er nach — sonst zählte später alter Weg mit.
            if (elapsedMs > MAX_ANCHOR_AGE_MS && computedSpeed < minSpeedMps) anchor = fix
            return null
        }
        anchor = fix
        if ((speed?.toDouble() ?: computedSpeed) < minSpeedMps) return null
        return line.bearingDeg
    }

    companion object {
        /** 2 km/h: langsamer zählt als Stillstand. */
        const val MIN_SPEED_MPS = 2.0 / 3.6

        /** Anteil des neuen Kurses je Position (1 Hz): eine 90°-Kurve ist nach ≈ 4 s zu 90 % nachgezogen. */
        const val ALPHA = 0.45

        /** Mindestweg für einen selbst gerechneten Kurs. */
        const val MIN_STEP_M = 5.0

        /** So lange darf der Bezugspunkt im Stand höchstens alt sein. */
        const val MAX_ANCHOR_AGE_MS = 10_000L
    }
}
