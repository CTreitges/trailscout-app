package de.ctreitges.locuscraft.planner

import de.ctreitges.locuscraft.library.TrackKind
import de.ctreitges.locuscraft.routing.RouteMatcher
import de.ctreitges.locuscraft.track.GeoPoint

/**
 * Planerpunkte für „Im Planer öffnen“: Start, Ziel und wenige Zwischenpunkte, die den Verlauf der gespeicherten Linie
 * festhalten. Aufzeichnungen bekommen weniger, weil jeder Punkt durch den GPS-Fehler neben dem Weg liegen kann.
 * null = zu wenige Punkte.
 */
fun plannerPointsOf(points: List<GeoPoint>, kind: TrackKind): List<GeoPoint>? {
    val line = points.filterIndexed { i, p -> i == 0 || p != points[i - 1] }
    if (line.size < 2) return null
    val max = if (kind == TrackKind.ROUTE) RouteMatcher.MAX_SUPPORT_POINTS else MAX_RECORDED_POINTS
    return RouteMatcher.supportPoints(line, max).map { line[it] }
}

private const val MAX_RECORDED_POINTS = 10
