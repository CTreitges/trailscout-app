package de.ctreitges.locuscraft.guide

import de.ctreitges.locuscraft.navigation.Announcement
import de.ctreitges.locuscraft.navigation.GuidanceSession
import de.ctreitges.locuscraft.navigation.GuidanceView
import de.ctreitges.locuscraft.planner.PlanFormat
import de.ctreitges.locuscraft.track.Measure
import java.util.Locale
import kotlin.math.roundToInt

/** Zahlen der Navigationsanzeige, deutsch und unabhängig von der Gerätesprache (wie [PlanFormat]). */
object NavFormat {
    /** Entfernung zur Abbiegung: unter 1 km auf 10 m („120 m“, mindestens „10 m“), sonst „1,2 km“. */
    fun turnDistance(meters: Double): String {
        val m = meters.coerceAtLeast(0.0)
        return if (m < 995) Measure.of(((m / 10).roundToInt() * 10).coerceAtLeast(10), "m") else Measure.of(String.format(Locale.GERMANY, "%.1f", m / 1000), "km")
    }

    /** Rest: „2,3 km“ bzw. „850 m“; mit Zeit „2,3 km · 35 min“. */
    fun remaining(meters: Double, seconds: Double?): String {
        val distance = PlanFormat.distance(meters.roundToInt().coerceAtLeast(0))
        return if (seconds == null) distance else "$distance · ${PlanFormat.duration(seconds.roundToInt().coerceAtLeast(0))}"
    }

    /** Luftlinie: „80 m Richtung Nord“. */
    fun beeline(meters: Double, bearingDeg: Double): String =
        "${turnDistance(meters)} Richtung ${GuidanceSession.compassWord(bearingDeg)}"

    /** Die Warnung vor dem Verlassen eines Tracks bekommt zusätzlich einen Ton. */
    fun needsBeep(view: GuidanceView, announcements: List<Announcement>): Boolean =
        view.isTrack && announcements.any { it.kind == Announcement.Kind.OFF_ROUTE }
}
