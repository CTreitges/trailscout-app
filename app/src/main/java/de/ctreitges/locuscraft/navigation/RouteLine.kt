package de.ctreitges.locuscraft.navigation

import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.TrackStats
import kotlin.math.cos
import kotlin.math.hypot

/**
 * Lage eines Standorts zur Linie: Segment [segment], Laufmeter [alongM], Abstand [offsetM], Fußpunkt [point].
 * [jumped] = außerhalb des Suchfensters um die letzte Lage gefunden (Sprung, z. B. Abkürzung oder Ausreißer).
 */
data class Projection(
    val segment: Int,
    val alongM: Double,
    val offsetM: Double,
    val point: GeoPoint,
    val jumped: Boolean = false,
)

/**
 * Linie (Route oder Track) mit Laufmetern je Punkt; bildet Standorte auf die Linie ab. [timesS] optional: Sekunden
 * ab Start je Punkt (aus der Engine), dann liefert [timeAt] die Planzeit an jeder Stelle.
 */
class RouteLine(val points: List<GeoPoint>, private val timesS: List<Double>? = null) {
    init {
        require(points.size >= 2) { "Linie braucht mindestens zwei Punkte" }
        require(timesS == null || timesS.size == points.size) { "eine Zeit je Punkt" }
    }

    private val cumulative = DoubleArray(points.size).also { c ->
        for (i in 1 until points.size) c[i] = c[i - 1] + TrackStats.distanceMeters(points[i - 1], points[i])
    }

    val lengthM: Double get() = cumulative.last()

    /** Planzeit der ganzen Linie in Sekunden, null ohne Zeiten. */
    val totalTimeS: Double? get() = timesS?.last()

    fun alongAt(index: Int): Double = cumulative[index]

    /** Lage am Anfang; erste Suche ab hier, damit bei Rundwegen (Start = Ziel) der erste Fix nicht ans Ende springt. */
    val start: Projection get() = Projection(0, 0.0, 0.0, points.first())

    /**
     * Nächster Punkt der Linie zu [p]. Mit [near] (letzte Lage) wird zuerst nur im Fenster um sie gesucht; dort zählt
     * neben dem Abstand auch der Sprung in Laufmetern, damit Hin- und Rückweg auf demselben Weg (oder Anfang und Ende
     * eines Rundwegs) nicht vertauscht werden. Liegt der Treffer dort weiter als [globalAboveM] weg, gilt der nächste
     * Punkt der ganzen Linie (z. B. nach einer Abkürzung, GPS-Lücke oder einem Ausreißer), markiert als [Projection.jumped].
     */
    fun project(p: GeoPoint, near: Projection? = null, globalAboveM: Double = 0.0): Projection {
        var bestAll: Projection? = null
        var bestWindow: Projection? = null
        var bestScore = Double.MAX_VALUE
        for (i in 0 until points.size - 1) {
            val candidate = projectOnSegment(p, i)
            if (bestAll == null || candidate.offsetM < bestAll.offsetM) bestAll = candidate
            if (near != null && inWindow(i, near.alongM)) {
                val jump = candidate.alongM - near.alongM
                val score = candidate.offsetM + if (jump >= 0) FORWARD_WEIGHT * jump else BACKWARD_WEIGHT * -jump
                if (score < bestScore) {
                    bestScore = score
                    bestWindow = candidate
                }
            }
        }
        if (bestWindow != null && bestWindow.offsetM <= globalAboveM) return bestWindow
        return bestAll!!.copy(jumped = near != null)
    }

    /** Punkt bei [alongM] Laufmetern (auf 0 … Länge begrenzt). */
    fun pointAt(alongM: Double): GeoPoint {
        val (i, t) = locate(alongM)
        val a = points[i]
        val b = points[i + 1]
        return GeoPoint(a.lat + t * (b.lat - a.lat), a.lon + t * (b.lon - a.lon))
    }

    /** Planzeit in Sekunden bei [alongM] Laufmetern, null ohne Zeiten. */
    fun timeAt(alongM: Double): Double? {
        val times = timesS ?: return null
        val (i, t) = locate(alongM)
        return times[i] + t * (times[i + 1] - times[i])
    }

    /** Segment und Anteil darin für [alongM]. */
    private fun locate(alongM: Double): Pair<Int, Double> {
        val along = alongM.coerceIn(0.0, lengthM)
        var i = cumulative.binarySearch(along).let { if (it >= 0) it else -it - 2 }
        i = i.coerceIn(0, points.size - 2)
        val segment = cumulative[i + 1] - cumulative[i]
        val t = if (segment > 0) ((along - cumulative[i]) / segment).coerceIn(0.0, 1.0) else 0.0
        return i to t
    }

    private fun inWindow(segment: Int, alongM: Double) =
        cumulative[segment + 1] >= alongM - WINDOW_BACK_M && cumulative[segment] <= alongM + WINDOW_AHEAD_M

    /** Lotfußpunkt auf Segment [i] in einer örtlichen Ebene um [p] (genau genug für Abstände bis einige km). */
    private fun projectOnSegment(p: GeoPoint, i: Int): Projection {
        val a = points[i]
        val b = points[i + 1]
        val kx = METERS_PER_DEGREE * cos(Math.toRadians(p.lat))
        val ax = (a.lon - p.lon) * kx
        val ay = (a.lat - p.lat) * METERS_PER_DEGREE
        val dx = (b.lon - a.lon) * kx
        val dy = (b.lat - a.lat) * METERS_PER_DEGREE
        val length2 = dx * dx + dy * dy
        val t = if (length2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / length2).coerceIn(0.0, 1.0)
        val along = cumulative[i] + t * (cumulative[i + 1] - cumulative[i])
        return Projection(
            segment = i,
            alongM = along,
            offsetM = hypot(ax + t * dx, ay + t * dy),
            point = GeoPoint(a.lat + t * (b.lat - a.lat), a.lon + t * (b.lon - a.lon)),
        )
    }

    companion object {
        /** Meter je Grad Breite bei mittlerem Erdradius 6 371 008,8 m (wie [TrackStats]). */
        private const val METERS_PER_DEGREE = 111_195.08

        /** Suchfenster um die letzte Lage: etwas zurück (GPS-Rauschen), weiter voraus (Fix-Lücke, Rad). */
        private const val WINDOW_BACK_M = 100.0
        private const val WINDOW_AHEAD_M = 500.0

        /**
         * Meter Abstand, die ein Meter Sprung entlang der Linie im Fenster kostet. Vorwärts: 50 m weiter wiegt wie 10 m
         * daneben — normale Fortschritte fallen nicht ins Gewicht, der gleich nahe Rückweg 500 m weiter schon.
         * Rückwärts voll: an einer Wende gewinnt der Rückweg (vorwärts) gegen den gleich nahen Hinweg (rückwärts).
         */
        private const val FORWARD_WEIGHT = 0.2
        private const val BACKWARD_WEIGHT = 1.0
    }
}
