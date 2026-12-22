package de.ctreitges.locuscraft.ui

import de.ctreitges.locuscraft.location.LocationState
import de.ctreitges.locuscraft.map.CourseFix
import de.ctreitges.locuscraft.map.CourseTracker
import de.ctreitges.locuscraft.navigation.GuidanceSession
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Die eine Quelle für das Tempo von jetzt (große Anzeige, Kompass-Seite). Lieber keine Zahl als eine falsche: Es zählt
 * das Tempo vom Empfänger, sonst der Weg zwischen genauen Positionen. Beides, auch die 0 im Stand, gilt höchstens
 * [MAX_AGE_MS] ab der Messung. Eine Position ohne Tempo (WLAN, Funkzelle) verlängert die Frist nicht. Zeiten in
 * Millisekunden seit dem Start des Handys, wie [CourseFix.timeMs].
 */
class LiveSpeed {
    /** [mps] in m/s, gemessen um [atMs]. */
    private class Measurement(val mps: Double, val atMs: Long)

    private val course = CourseTracker()
    private var last: Measurement? = null
    private var fromReceiver = false

    /** Letzte genaue Position, ab der der Weg zählt. */
    private var anchor: CourseFix? = null

    /** Neue Position; Rückgabe ist der Kurs danach, wie bei [CourseTracker.update]. */
    fun update(fix: CourseFix): Double? {
        val speed = fix.speedMps
        if (speed != null) {
            last = Measurement(speed.toDouble(), fix.timeMs)
            anchor = fix.takeIf(::precise)
        } else {
            // Kommt kein Empfänger-Tempo mehr (z. B. Netzwerk-Position), gilt das letzte nicht weiter (Review PR #29).
            if (fromReceiver) last = null
            if (precise(fix)) measureWay(fix)
        }
        fromReceiver = speed != null
        return course.update(fix)
    }

    /** Tempo in m/s, das um [nowMs] noch gilt, sonst null. */
    fun at(nowMs: Long): Double? = last?.takeIf { nowMs - it.atMs <= MAX_AGE_MS }?.mps

    private fun precise(fix: CourseFix) = fix.accuracyM != null && fix.accuracyM <= MAX_ACCURACY_M

    /** Rechnet Tempo oder Stand aus dem Weg seit [anchor], aber nur, wenn die Fehler beider Positionen das Ergebnis nicht erklären. */
    private fun measureWay(fix: CourseFix) {
        val from = anchor
        val elapsedMs = if (from == null) 0 else fix.timeMs - from.timeMs
        // Ein Schnitt über einen Tunnel oder eine lange Pause sagt nichts über jetzt.
        if (from == null || elapsedMs > MAX_AGE_MS) {
            anchor = fix
            return
        }
        if (elapsedMs <= 0) return
        val seconds = elapsedMs / 1000.0
        val wayM = GuidanceSession.beeline(from.point, fix.point).distanceM
        val errorM = (from.accuracyM ?: 0f).toDouble() + (fix.accuracyM ?: 0f).toDouble()
        val mps = when {
            wayM >= maxOf(CourseTracker.MIN_STEP_M, CERTAIN_ERRORS * errorM) -> wayM / seconds
            // Stand: Selbst mit beiden Fehlern wäre der Weg kürzer als bei langsamem Gehen.
            wayM / seconds < CourseTracker.MIN_SPEED_MPS && (wayM + errorM) / seconds < SLOW_WALK_MPS -> 0.0
            else -> return
        }
        last = Measurement(mps, fix.timeMs)
        anchor = fix
    }

    companion object {
        /** So alt darf ein Tempo höchstens sein. */
        const val MAX_AGE_MS = LocationState.STALE_AFTER_MS

        /** Nur so genaue Positionen zählen für den Weg; darüber ist im Stand über 1 % der Zeit ein Tempo zu sehen. */
        private const val MAX_ACCURACY_M = 8f

        /**
         * So oft muss der Weg die Fehler beider Positionen übersteigen. Die gemeldete Genauigkeit umfasst nur 68 % der
         * Fehler: Beim Einfachen entstünde im Stand jedes zehnte Mal ein Tempo, so etwa jedes tausendste Mal.
         */
        private const val CERTAIN_ERRORS = 1.75

        /** Rund 3,2 km/h. Höher: beim Gehen öfter eine falsche 0. Tiefer: im Stand bei 8 m Genauigkeit seltener eine 0. */
        private const val SLOW_WALK_MPS = 0.9

        /** Darunter zeigt das GPS im Stand ein Zittern, kein Tempo. */
        private const val STANDING_KMH = 1.0

        /**
         * Zahl in km/h, auf jeder Seite dieselbe; null = unbekannt. Unter 10 km/h mit einer Nachkommastelle (Wandern),
         * darüber ganz: so flackert sie nicht.
         */
        fun number(speedMps: Double?): String? {
            val kmh = (speedMps ?: return null) * 3.6
            return when {
                !kmh.isFinite() || kmh < 0 -> null
                kmh < STANDING_KMH -> "0"
                kmh < 9.95 -> String.format(Locale.GERMANY, "%.1f", kmh)
                else -> kmh.roundToInt().toString()
            }
        }
    }
}
