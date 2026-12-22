package de.ctreitges.locuscraft.routing

import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.TrackStats
import kotlin.math.cos
import kotlin.math.hypot

/** Ergebnis von „Andere Strecke“. */
sealed interface OtherRoute {
    /** [alternative] beim nächsten Tippen wieder mitgeben, damit es weitergeht statt hin und her. */
    data class Found(val route: Route, val alternative: Int) : OtherRoute

    /** Alle Varianten verlaufen wie die gezeigte Strecke. */
    data object None : OtherRoute

    /** Fehler der Engine; [result] ist nie ein Erfolg. */
    data class Failed(val result: RouteResult) : OtherRoute
}

/** Vergleiche am Verlauf berechneter Linien (ohne Android). */
object RouteShape {
    /** Bis zu diesem Abstand gilt ein Stück als derselbe Weg. */
    private const val SAME_WAY_M = 25.0

    /** So viel der Strecke muss mindestens woanders verlaufen, damit sie als „andere“ gilt. */
    private const val MIN_OTHER_M = 100.0
    private const val MIN_OTHER_SHARE = 0.05
    private const val METERS_PER_DEGREE = 111_195.0

    /** Verläuft [line] sichtbar anders als [shown]? Ein paar Meter Versatz oder eine andere Straßenseite zählen nicht. */
    fun differs(line: List<RoutePoint>, shown: List<RoutePoint>): Boolean {
        val total = line.zipWithNext { a, b -> length(a, b) }.sum()
        val other = line.zipWithNext { a, b ->
            if (distanceToLine((a.lat + b.lat) / 2, (a.lon + b.lon) / 2, shown) > SAME_WAY_M) length(a, b) else 0.0
        }.sum()
        return other >= maxOf(MIN_OTHER_M, total * MIN_OTHER_SHARE)
    }

    /**
     * Je Teilstück (Punkt i bis i+1): wird es in der Linie mehr als einmal gegangen, egal in welcher Richtung?
     * Die Engine liefert für denselben Weg dieselben Punkte; Parallelwege zählen deshalb nicht als doppelt.
     */
    fun repeated(line: List<RoutePoint>): List<Boolean> {
        val ways = line.zipWithNext { a, b -> setOf(a.lat to a.lon, b.lat to b.lon) }
        val count = ways.groupingBy { it }.eachCount()
        return ways.map { count.getValue(it) > 1 }
    }

    /** Anteil der Strecke auf mehrfach gegangenen Stücken: 0 = echte Runde, 1 = auf demselben Weg hin und zurück. */
    fun repeatedShare(line: List<RoutePoint>): Double {
        val lengths = line.zipWithNext { a, b -> length(a, b) }
        val total = lengths.sum()
        if (total == 0.0) return 0.0
        return lengths.zip(repeated(line)) { length, twice -> if (twice) length else 0.0 }.sum() / total
    }

    internal fun length(a: RoutePoint, b: RoutePoint): Double =
        TrackStats.distanceMeters(GeoPoint(a.lat, a.lon), GeoPoint(b.lat, b.lon))

    /** Abstand zum nächsten Stück der Linie; auf wenige Kilometer genügt eine ebene Rechnung. */
    private fun distanceToLine(lat: Double, lon: Double, line: List<RoutePoint>): Double {
        val lonScale = METERS_PER_DEGREE * cos(Math.toRadians(lat))
        return line.zipWithNext { a, b ->
            val ax = (a.lon - lon) * lonScale
            val ay = (a.lat - lat) * METERS_PER_DEGREE
            val dx = (b.lon - a.lon) * lonScale
            val dy = (b.lat - a.lat) * METERS_PER_DEGREE
            val square = dx * dx + dy * dy
            val t = if (square == 0.0) 0.0 else (-(ax * dx + ay * dy) / square).coerceIn(0.0, 1.0)
            hypot(ax + t * dx, ay + t * dy)
        }.minOrNull() ?: Double.MAX_VALUE
    }
}
