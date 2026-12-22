package de.ctreitges.locuscraft.navigation

import de.ctreitges.locuscraft.routing.Route
import de.ctreitges.locuscraft.routing.RoutePoint
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.routing.TurnCommand
import de.ctreitges.locuscraft.routing.TurnHint
import de.ctreitges.locuscraft.track.GeoPoint
import kotlin.math.cos
import kotlin.math.roundToInt

/** Künstliche Linien in Metern um einen Ursprung in der Eifel, Hinweise und Gänge entlang der Linie. */
internal object NavFixtures {
    val origin = GeoPoint(50.0, 7.0)
    private const val METERS_PER_DEGREE = 111_195.08

    fun offset(from: GeoPoint, eastM: Double, northM: Double) = GeoPoint(
        from.lat + northM / METERS_PER_DEGREE,
        from.lon + eastM / (METERS_PER_DEGREE * cos(Math.toRadians(from.lat))),
    )

    /** Linie aus Abschnitten (Ost, Nord) in Metern, alle [stepM] ein Punkt. */
    fun line(vararg legs: Pair<Double, Double>, stepM: Double = 10.0): List<GeoPoint> {
        val points = mutableListOf(origin)
        for ((east, north) in legs) {
            val length = Math.hypot(east, north)
            val steps = (length / stepM).roundToInt().coerceAtLeast(1)
            val from = points.last()
            for (s in 1..steps) points += offset(from, east * s / steps, north * s / steps)
        }
        return points
    }

    fun hint(pointIndex: Int, command: TurnCommand, exit: Int? = null) =
        TurnHint(pointIndex, command, angleDeg = null, distanceToNextM = 0, roundaboutExit = exit)

    fun route(
        points: List<GeoPoint>,
        hints: List<TurnHint> = emptyList(),
        profile: RoutingProfile = RoutingProfile.HIKING,
        timesS: List<Double>? = null,
        durationS: Int = 0,
    ) = Route(
        profile = profile,
        waypoints = listOf(points.first(), points.last()),
        points = points.mapIndexed { i, p -> RoutePoint(p.lat, p.lon, null, timesS?.get(i)) },
        lengthM = RouteLine(points).lengthM.roundToInt(),
        durationS = durationS,
        ascentM = 0,
        hints = hints,
    )

    /** L-Route: 1000 m nach Osten, dann 500 m nach Norden; Abbiegung links am Knick (Punkt 100). */
    fun lRoute(profile: RoutingProfile = RoutingProfile.HIKING): Route {
        val points = line(1000.0 to 0.0, 0.0 to 500.0)
        return route(points, listOf(hint(100, TurnCommand.LEFT)), profile)
    }

    /** Ein Schritt eines Gangs: Laufmeter, an denen der Fix lag, und das Ergebnis. */
    data class Step(val alongM: Double, val update: NavUpdate)

    /**
     * Geht die Route in [stepM]-Schritten ab und sammelt die Ergebnisse; Fix genau auf der Linie oder mit
     * GPS-Rauschen [noiseM] (Standardabweichung je Richtung, fester Startwert → wiederholbar).
     */
    fun walk(
        navigator: Navigator,
        stepM: Double = 2.0,
        fromM: Double = 0.0,
        toM: Double? = null,
        noiseM: Double = 0.0,
    ): List<Step> {
        val line = RouteLine(navigator.route.points.map { GeoPoint(it.lat, it.lon) })
        val random = java.util.Random(42)
        val end = toM ?: line.lengthM
        val steps = mutableListOf<Step>()
        var along = fromM
        while (along <= end + 1e-9) {
            val p = offset(line.pointAt(along), random.nextGaussian() * noiseM, random.nextGaussian() * noiseM)
            steps += Step(along, navigator.update(NavFix(p.lat, p.lon, accuracyM = 5.0)))
            along += stepM
        }
        return steps
    }
}
