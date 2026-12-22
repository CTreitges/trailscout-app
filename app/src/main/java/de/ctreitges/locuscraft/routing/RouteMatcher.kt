package de.ctreitges.locuscraft.routing

import de.ctreitges.locuscraft.navigation.GuidanceRules
import de.ctreitges.locuscraft.navigation.GuidanceSession
import de.ctreitges.locuscraft.navigation.RouteLine
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.TrackStats
import java.util.BitSet
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Ergebnis von [RouteMatcher.match]. */
sealed interface RouteMatch {
    /** Die Linie ist nachgerechnet: [route] führt denselben Weg in derselben Richtung, mit Abbiege-Hinweisen. */
    data class Guided(val route: Route) : RouteMatch

    /** Nur „Track folgen“, ohne Abbiege-Ansagen; [reason] für den Satz dazu. */
    data class TrackOnly(val reason: Reason) : RouteMatch

    /** Abgebrochen ([BRouterEngine.cancel]): nichts starten. */
    data object Cancelled : RouteMatch

    enum class Reason {
        /** Routing-Daten für das Gebiet fehlen oder sind kaputt. */
        NO_DATA,

        /** Die Linie verläuft nicht (überall) auf Wegen, die das Routing kennt. */
        DIFFERENT_WAY,

        /** Zeitlimit oder Fehler der Engine. */
        NOT_COMPUTED,
    }
}

/**
 * Macht aus einer gespeicherten Linie (geplante Route, importierter oder aufgezeichneter Track) wieder eine [Route] mit
 * Abbiege-Hinweisen: Linie auf wenige Stützpunkte ausdünnen, darüber neu rechnen ([compute], z. B.
 * [BRouterEngine.route]) und nur annehmen, wenn die neue Linie der alten folgt. Ohne Android; blockiert wie die
 * Engine und rechnet bis zu [MAX_CALCULATIONS]-mal: Wer abbricht, lässt [compute] ab dann [RouteResult.Cancelled] liefern.
 */
class RouteMatcher(private val compute: (List<GeoPoint>, RoutingProfile) -> RouteResult) {

    fun match(points: List<GeoPoint>, profile: RoutingProfile): RouteMatch {
        val line = points.filterIndexed { i, p -> i == 0 || p != points[i - 1] }
        if (line.size < 2) return RouteMatch.TrackOnly(RouteMatch.Reason.DIFFERENT_WAY)
        val maxDeviationM = maxDeviationM(profile)
        val missed = mutableSetOf<Int>() // Stellen, an denen die neue Linie am weitesten weg war → als Stützpunkt dazu
        val misleading = mutableSetOf<Int>() // Stützpunkte, die einen Abstecher ausgelöst haben → weglassen
        var stage = 0
        repeat(MAX_CALCULATIONS) {
            // Erst wenige Stützpunkte: jeder liegt bei Aufzeichnungen etwas neben dem Weg und kann auf einen Seitenweg führen.
            val supports = supportPoints(line, SUPPORT_COUNTS[stage], missed) - misleading
            when (val result = compute(supports.map { line[it] }, profile)) {
                is RouteResult.Success -> {
                    val route = withOffRoadEnds(result.route)
                    if (runsAlong(line, route, maxDeviationM)) {
                        val detours = falseTurnBacks(line, route, maxDeviationM)
                        if (detours.isEmpty()) return RouteMatch.Guided(route)
                        // Fehlt ein Stück der Linie (abgeschnittene Wende), kommt es als Stützpunkt dazu, sonst war einer zu viel.
                        val added = detours.mapNotNull { it.missed }.filter { it !in supports && it !in misleading }
                        val dropped = detours.filter { it.missed == null }
                            .map { turn -> supports.minBy { TrackStats.distanceMeters(turn.tip, line[it]) } }
                            .filter { it != 0 && it != line.lastIndex }
                        missed += added
                        misleading += dropped
                        if (added.isEmpty() && dropped.isEmpty()) stage++
                    } else {
                        missed += mostMissed(line, route)
                        stage++
                    }
                }
                is RouteResult.MissingTiles, is RouteResult.BrokenTiles -> return RouteMatch.TrackOnly(RouteMatch.Reason.NO_DATA)
                RouteResult.Cancelled -> return RouteMatch.Cancelled
                RouteResult.Timeout, is RouteResult.Failed -> return RouteMatch.TrackOnly(RouteMatch.Reason.NOT_COMPUTED)
                is RouteResult.NoRoute -> stage++ // mit anderen Stützpunkten kann es gehen
            }
            if (stage > SUPPORT_COUNTS.lastIndex) return RouteMatch.TrackOnly(RouteMatch.Reason.DIFFERENT_WAY)
        }
        return RouteMatch.TrackOnly(RouteMatch.Reason.DIFFERENT_WAY)
    }

    companion object {
        /** So weit darf die neue Linie höchstens von der gespeicherten weg sein (Obergrenze, siehe [maxDeviationM]). */
        const val MAX_DEVIATION_M = 50.0

        /** So viel näher als „Route verlassen“ muss die neue Linie bleiben, sonst meldet das die Führung auf der alten Linie. */
        private const val OFF_ROUTE_RESERVE_M = 5.0

        /** So stark darf die Länge höchstens abweichen (Anteil der gespeicherten Länge). */
        const val MAX_LENGTH_DIFFERENCE = 0.05

        const val MAX_SUPPORT_POINTS = 20

        /** Obergrenze für die Wartezeit, wenn eine Linie nicht passt. */
        private const val MAX_CALCULATIONS = 6

        /** Stützpunkte je Anlauf; am Ende ein zweiter mit voller Zahl, dann mit der zuletzt verfehlten Stelle. */
        private val SUPPORT_COUNTS = listOf(5, 10, MAX_SUPPORT_POINTS, MAX_SUPPORT_POINTS)

        /** Abstand der Vergleichspunkte auf beiden Linien. */
        private const val SAMPLE_M = 10.0

        /** So viele Stellen der Linie höchstens prüfen, um die am weitesten verfehlte zu finden. */
        private const val MISSED_CHECKS = 1_000

        /** So weit vor und hinter einer Wende werden beide Linien verglichen. */
        private const val TURN_WINDOW_M = 60.0
        private const val TURN_STEP_M = 5.0

        /** Hin- und Rückweg der Engine liegen genau aufeinander; mehr als Rundung (≈ 0,1 m) ist kein Zurücklaufen. */
        private const val SAME_WAY_M = 0.3

        /** Kürzer hin und zurück ist Rundung oder ein sehr spitzer Knick. */
        private const val MIN_TURN_BACK_M = 2.0

        /** Im Mittel so weit dürfen die Linien um eine Wende auseinander sein: höchstens dieser Anteil ihrer Tiefe … */
        private const val MAX_TURN_OFFSET = 0.4

        /** … und nicht mehr als Rundung plus ein Vielfaches des üblichen Abstands beider Linien (GPS-Fehler; geplant ≈ 0). */
        private const val TURN_OFFSET_BASE_M = 2.0
        private const val TURN_OFFSET_PER_NOISE = 4.0
        private const val MAX_TURN_OFFSET_M = 12.0

        /**
         * Kürzere Wenden als dieses Vielfache des GPS-Fehlers (höchstens [TURN_WINDOW_M]) kann eine Aufzeichnung nicht belegen,
         * z. B. neben einer engen Schleife: Sie gelten als falsch. Bei geplanten Linien (Fehler ≈ 0) zählt jede.
         */
        private const val MIN_DEPTH_PER_NOISE = 25.0
        private const val NOISE_CHECKS = 200

        /** Ab diesem Abstand fehlt der neuen Linie ein Stück der alten; darunter ist es GPS-Fehler. */
        private const val MISSED_BASE_M = 5.0
        private const val MISSED_PER_NOISE = 4.0

        /** Erlaubter Abstand je Profil: Wer die gespeicherte Linie genau abgeht, darf kein „Route verlassen“ hören. */
        internal fun maxDeviationM(profile: RoutingProfile): Double =
            min(MAX_DEVIATION_M, GuidanceRules.forProfile(profile).offRouteM - OFF_ROUTE_RESERVE_M)

        /**
         * Höchstens [max] Stellen (Index) von [line]: Anfang und Ende, dann immer der Punkt, der am weitesten von der Stelle
         * weg ist, an der man bei gleichmäßigem Gehen auf der bisherigen Verbindung wäre. Anders als beim Abstand zur
         * Verbindung selbst (Douglas-Peucker) fällt so auch ein Wendepunkt auf, dessen Hin- und Rückweg auf ihr liegen.
         * [required] sind Stellen (Index), die auf jeden Fall dabei sind.
         */
        internal fun supportPoints(line: List<GeoPoint>, max: Int, required: Set<Int> = emptySet()): List<Int> {
            val along = RouteLine(line)
            val chosen = (required + 0 + line.lastIndex).toSortedSet()
            val gaps = chosen.zipWithNext { from, to -> farthest(along, from, to) }.filterNotNull().toMutableList()
            while (chosen.size < max) {
                val gap = gaps.maxByOrNull { it.offsetM } ?: break
                gaps -= gap
                chosen += gap.index
                gaps += listOfNotNull(farthest(along, gap.from, gap.index), farthest(along, gap.index, gap.to))
            }
            return chosen.toList()
        }

        private class Gap(val from: Int, val to: Int, val index: Int, val offsetM: Double)

        /** Nächster Stützpunkt zwischen [from] und [to] (Regel: [supportPoints]); null ohne Punkt dazwischen. */
        private fun farthest(line: RouteLine, from: Int, to: Int): Gap? {
            if (to - from < 2) return null
            val a = line.points[from]
            val b = line.points[to]
            val lengthM = line.alongAt(to) - line.alongAt(from)
            var best = Gap(from, to, from + 1, -1.0)
            for (i in from + 1 until to) {
                val t = (line.alongAt(i) - line.alongAt(from)) / lengthM
                val even = GeoPoint(a.lat + t * (b.lat - a.lat), a.lon + t * (b.lon - a.lon))
                val offset = TrackStats.distanceMeters(even, line.points[i])
                if (offset > best.offsetM) best = Gap(from, to, i, offset)
            }
            return best
        }

        /** Stelle der Linie (Index), die am weitesten von der neuen Route weg ist, z. B. ein abgeschnittener Wendepunkt. */
        private fun mostMissed(line: List<GeoPoint>, route: Route): Int {
            val old = RouteLine(line)
            val new = lineOf(route)
            var last = 0.0
            val stepM = max(SAMPLE_M, old.lengthM / MISSED_CHECKS) // bleibt auch bei langen, dichten Linien schnell
            return line.indices
                .filter { i -> (i == 0 || old.alongAt(i) - last >= stepM).also { if (it) last = old.alongAt(i) } }
                .maxBy { new.project(line[it]).offsetM }
        }

        private fun lineOf(route: Route) = RouteLine(route.points.map { GeoPoint(it.lat, it.lon) })

        private fun samples(line: RouteLine): List<GeoPoint> {
            val steps = ceil(line.lengthM / SAMPLE_M).toInt().coerceAtLeast(1)
            return List(steps + 1) { line.pointAt(line.lengthM * it / steps) }
        }

        /**
         * Folgt [route] der gespeicherten Linie? Die Länge passt, und beide lassen sich gleichzeitig vom Anfang bis zum Ende
         * abgehen, ohne je mehr als [maxDeviationM] auseinander zu sein (diskreter Fréchet-Abstand). Anders als der
         * Abstand zum nächsten Punkt erkennt das auch die falsche Richtung und einen fehlenden Hin- oder Rückweg auf
         * demselben Weg.
         */
        private fun runsAlong(line: List<GeoPoint>, route: Route, maxDeviationM: Double): Boolean {
            val old = RouteLine(line)
            val new = lineOf(route)
            if (abs(new.lengthM - old.lengthM) > MAX_LENGTH_DIFFERENCE * old.lengthM) return false
            val a = samples(old)
            val b = samples(new)
            fun near(i: Int, j: Int) = TrackStats.distanceMeters(a[i], b[j]) <= maxDeviationM
            // reachable: Stellen auf b, an denen man sein kann, wenn man auf a bei Punkt i steht
            var reachable = BitSet(b.size).apply { set(0) }
            for (i in a.indices) {
                val next = BitSet(b.size)
                var from = reachable.nextSetBit(0)
                while (from >= 0) {
                    for (start in if (i == 0) from..from else from..from + 1) {
                        var j = start
                        while (j < b.size && !next[j] && near(i, j)) next.set(j++)
                    }
                    from = reachable.nextSetBit(from + 1)
                }
                if (next.isEmpty) return false
                reachable = next
            }
            return reachable[b.lastIndex]
        }

        /**
         * Stellen, an denen [route] hin und zurück läuft, die gespeicherte Linie aber nicht: kurzer Abstecher zu einem
         * Stützpunkt neben dem Weg. Für [runsAlong] ist er nah genug, die Ansagen dort („umkehren“) wären trotzdem falsch.
         *
         * Ein solcher Abstecher schiebt den Weg davor und danach um seine Tiefe gegen die gespeicherte Linie, egal wie spitz
         * sie dort abbiegt. Nur wenn beide Linien um die Wende herum deutlich näher beieinander liegen, ist sie echt.
         */
        private fun falseTurnBacks(line: List<GeoPoint>, route: Route, maxDeviationM: Double): List<FalseTurnBack> {
            val new = lineOf(route)
            val turns = turnBacks(new, route)
            if (turns.isEmpty()) return emptyList()
            val old = RouteLine(line)
            val noiseM = List(NOISE_CHECKS) { new.project(old.pointAt(old.lengthM * it / NOISE_CHECKS)).offsetM }.sorted()[NOISE_CHECKS / 2]
            val usualM = min(MAX_TURN_OFFSET_M, TURN_OFFSET_BASE_M + TURN_OFFSET_PER_NOISE * noiseM)
            val provenM = min(TURN_WINDOW_M, MIN_DEPTH_PER_NOISE * noiseM)
            val steps = ceil(old.lengthM / TURN_STEP_M).toInt()
            val places = line.indices.map { old.alongAt(it) } + List(steps + 1) { old.lengthM * it / steps }
            val points = places.map { old.pointAt(it) }
            return turns.filterNot { (alongM, depthM, misannounced) ->
                val tip = new.pointAt(alongM)
                val allowedM = min(usualM, MAX_TURN_OFFSET * depthM)
                !misannounced && depthM >= provenM && places.indices.any { i ->
                    TrackStats.distanceMeters(tip, points[i]) <= maxDeviationM && offsetAround(new, alongM, old, places[i]) <= allowedM
                }
            }.map { turn ->
                val tip = new.pointAt(turn.alongM)
                val near = line.indices.filter { TrackStats.distanceMeters(tip, line[it]) <= TURN_WINDOW_M }
                val stride = max(1, near.size / MISSED_CHECKS)
                FalseTurnBack(tip, near.filterIndexed { n, _ -> n % stride == 0 }.map { it to new.project(line[it]).offsetM }
                    .maxByOrNull { it.second }?.takeIf { it.second > MISSED_BASE_M + MISSED_PER_NOISE * noiseM }?.first)
            }
        }

        /** [tip] = Wende der neuen Linie, die es in der alten nicht gibt; [missed] = Stelle (Index) der alten Linie, die dort fehlt. */
        private class FalseTurnBack(val tip: GeoPoint, val missed: Int?)

        /** [misannounced]: Die Engine sagt dort etwas anderes als „umkehren“ an, z. B. „rechts abbiegen“. */
        private data class TurnBack(val alongM: Double, val depthM: Double, val misannounced: Boolean)

        /** Wo [new] auf demselben Weg zurückläuft, mit oder ohne Hinweis der Engine, und jedes „umkehren“ der Engine. */
        private fun turnBacks(new: RouteLine, route: Route): List<TurnBack> {
            val (uTurns, others) = route.hints.partition { it.command == TurnCommand.U_TURN }
            val announced = uTurns.map { it.pointIndex }.toSet()
            val otherwise = others.mapNotNull { hint -> hint.pointIndex.takeIf { it in new.points.indices }?.let(new::alongAt) }
            return (1 until new.points.lastIndex).mapNotNull { i ->
                val alongM = new.alongAt(i)
                val depthM = generateSequence(1.0) { it + 1 }
                    .takeWhile { it <= min(TURN_WINDOW_M, min(alongM, new.lengthM - alongM)) }
                    .takeWhile { TrackStats.distanceMeters(new.pointAt(alongM - it), new.pointAt(alongM + it)) <= SAME_WAY_M }
                    .lastOrNull() ?: 0.0
                val misannounced = i !in announced && otherwise.any { abs(it - alongM) < MIN_TURN_BACK_M }
                TurnBack(alongM, max(depthM, MIN_TURN_BACK_M), misannounced).takeIf { depthM >= MIN_TURN_BACK_M || i in announced }
            }
        }

        /** Mittlerer Abstand der Linien, wenn man von [atA] und [atB] aus auf beiden gleich weit zurück und voraus geht. */
        private fun offsetAround(a: RouteLine, atA: Double, b: RouteLine, atB: Double): Double {
            val steps = (TURN_WINDOW_M / TURN_STEP_M).toInt()
            return (-steps..steps).map { it * TURN_STEP_M }
                .map { TrackStats.distanceMeters(a.pointAt(atA + it), b.pointAt(atB + it)) }.average()
        }

        /**
         * BRouter beginnt und endet am nächsten Weg. Liegen Start oder Ziel weiter weg, gehört die Luftlinie dorthin zur
         * geführten Linie (Start wie bei jeder Navigation), damit man am gespeicherten Ziel ankommt.
         */
        internal fun withOffRoadEnds(route: Route): Route {
            val led = GuidanceSession.withOffRoadStart(route)
            val last = led.points.last()
            val end = route.waypoints.last()
            val tail = TrackStats.distanceMeters(GeoPoint(last.lat, last.lon), end) > GuidanceSession.OFF_ROAD_START_M
            val points = if (tail) led.points + last.copy(lat = end.lat, lon = end.lon) else led.points
            if (points.size == route.points.size) return route
            return led.copy(
                points = points,
                lengthM = TrackStats.lengthMeters(points.map { GeoPoint(it.lat, it.lon) }).roundToInt(),
            )
        }
    }
}
