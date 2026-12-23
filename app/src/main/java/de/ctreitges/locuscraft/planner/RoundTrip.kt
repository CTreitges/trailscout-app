package de.ctreitges.locuscraft.planner

import de.ctreitges.locuscraft.routing.BRouterEngine
import de.ctreitges.locuscraft.routing.RoutePoint
import de.ctreitges.locuscraft.routing.RouteResult
import de.ctreitges.locuscraft.routing.RouteShape
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.routing.TileName
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.TrackStats
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Himmelsrichtung, in die eine Rundtour zuerst führt. */
enum class RoundDirection(val degrees: Int) {
    NORTH(0), NORTH_EAST(45), EAST(90), SOUTH_EAST(135), SOUTH(180), SOUTH_WEST(225), WEST(270), NORTH_WEST(315),
}

/**
 * Wunsch des Nutzers. [direction] null = „egal“; [shown] = Richtungen der Runden, die er schon gesehen hat, die zuletzt
 * gezeigte am Ende.
 */
data class RoundWish(
    val start: GeoPoint,
    val profile: RoutingProfile,
    val lengthM: Int,
    val direction: RoundDirection? = null,
    val shown: Set<Int> = emptySet(),
) {
    /** „Andere Runde“: derselbe Wunsch, aber ohne die Runde [found] noch einmal vorzuschlagen. */
    fun another(found: RoundResult.Found): RoundWish =
        copy(shown = if (found.startedOver) setOf(found.directionDeg) else shown - found.directionDeg + found.directionDeg)
}

sealed interface RoundResult {
    /**
     * Rundtour als normaler Plan (Start = Ziel, dazwischen höchstens [RoundTrip.MAX_VIAS] Punkte) mit fertiger Route.
     * [repeatedShare] = Anteil der Strecke, der mehr als einmal gegangen wird (0..1), die Luftlinie vom Start zum Weg
     * und zurück eingeschlossen; [directionDeg] = Richtung, mit der sie gefunden wurde, [startedOver] = alle anderen
     * Runden waren schon gezeigt, es geht von vorn los (beides für [RoundWish.another]).
     */
    data class Found(
        val plan: RoutePlan,
        val ready: PlanState.Ready,
        val repeatedShare: Double,
        val directionDeg: Int,
        val startedOver: Boolean = false,
    ) : RoundResult

    /** Es gibt Wege, aber keine (weitere) Runde in der gewünschten Länge. */
    data object NoFit : RoundResult

    /** Der Start liegt [gapM] Meter vom nächsten Weg entfernt (z. B. im See): eine Runde wäre zum Teil Luftlinie. */
    data class StartTooFar(val gapM: Int) : RoundResult

    /** Keine Runde wegen eines Fehlers (Daten fehlen, Zeitlimit, abgebrochen …); [result] ist nie ein Erfolg. */
    data class Failed(val result: RouteResult) : RoundResult
}

/**
 * „Zwei Stunden laufen und wieder am Auto ankommen“: sucht eine Runde in der gewünschten Länge. Die Engine schlägt zu
 * einem Radius einen Rundkurs vor; daraus wird ein normaler Plan, und dessen gerechnete Länge stellt den Radius nach.
 * Gemessen wird also genau die Route, die der Planer danach zeigt. Blockiert wie die Engine.
 */
class RoundTrip(
    private val loop: (wish: RoundWish, radiusM: Int, directionDeg: Int, limitMs: Long) -> RouteResult,
    private val route: (plan: RoutePlan, limitMs: Long) -> RouteResult,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    constructor(engine: BRouterEngine) : this(
        loop = { wish, radiusM, directionDeg, limitMs ->
            engine.roundTrip(wish.start, wish.profile, radiusM, directionDeg, limitMs)
        },
        route = { plan, limitMs -> engine.route(plan.points, plan.profile, limitMs = limitMs) },
    )

    /**
     * Beste gefundene Runde innerhalb von [limitMs]. Ist ein Vorschlag zu lang, zu kurz oder läuft er zu viel doppelt,
     * wird die nächste Richtung probiert. Sind alle Runden gezeigt, geht es von vorn los, aber nie mit der zuletzt
     * gezeigten. [loaded] = geladene Routing-Kacheln: Fehlt eine am Start oder in der gesuchten Richtung und passt sonst
     * nichts, nennt das Ergebnis sie. [isCancelled] beendet die Suche auch zwischen zwei Berechnungen.
     */
    fun find(
        wish: RoundWish,
        limitMs: Long = LIMIT_MS,
        loaded: Set<String>? = null,
        isCancelled: () -> Boolean = { false },
    ): RoundResult {
        require(wish.lengthM > 0) { "Länge ${wish.lengthM}" }
        val startTile = TileName.forPoint(wish.start.lat, wish.start.lon)
        if (loaded != null && startTile !in loaded) return RoundResult.Failed(RouteResult.MissingTiles(listOf(startTile)))
        val deadline = nowMs() + limitMs
        var result = search(wish, deadline, isCancelled)
        if (nothingFits(result) && wish.shown.size > 1) {
            result = search(wish.copy(shown = setOf(wish.shown.last())), deadline, isCancelled)
            if (result is RoundResult.Found) result = result.copy(startedOver = true)
        }
        if (loaded == null || !nothingFits(result)) return result
        val missing = tilesAround(wish).filterNot { it in loaded }
        return if (missing.isEmpty()) result else RoundResult.Failed(RouteResult.MissingTiles(missing))
    }

    /** Es liegt am Gelände, nicht an Abbruch, Zeitlimit oder einem Fehler. */
    private fun nothingFits(result: RoundResult) =
        result == RoundResult.NoFit || (result is RoundResult.Failed && result.result is RouteResult.NoRoute)

    private fun search(wish: RoundWish, deadline: Long, isCancelled: () -> Boolean): RoundResult {
        var best: RoundResult.Found? = null
        var failure: RouteResult? = null
        var anyRound = false
        var radius = wish.lengthM / FIRST_RADIUS_DIVISOR
        search@ for (direction in directions(wish)) {
            var measured = false
            for (attempt in 0..MAX_CORRECTIONS) {
                val found = when (val result = attempt(wish, radius.roundToInt(), direction, deadline, isCancelled)) {
                    is RoundResult.Found -> result
                    is RoundResult.Failed -> {
                        if (result.result == RouteResult.Cancelled) return result
                        val loadable = result.result is RouteResult.MissingTiles // kann der Nutzer selbst beheben
                        if (failure == null || failure is RouteResult.NoRoute || loadable) failure = result.result
                        if (result.result == RouteResult.Timeout) break@search
                        break // z. B. See oder fehlende Kachel in dieser Richtung
                    }
                    is RoundResult.StartTooFar -> return result // gilt für jede Richtung
                    RoundResult.NoFit -> break
                }
                measured = true
                anyRound = true
                val length = found.ready.totalM
                if (abs(length - wish.lengthM) <= wish.lengthM * TOLERANCE) {
                    if (found.repeatedShare <= MAX_REPEATED_SHARE && (best == null || found.repeatedShare < best.repeatedShare)) best = found
                    break
                }
                radius = (radius * (wish.lengthM.toDouble() / length).coerceIn(MIN_STEP, MAX_STEP)).coerceAtLeast(MIN_RADIUS_M)
            }
            if (best != null && best.repeatedShare <= GOOD_REPEATED_SHARE) break
            if (!measured) radius = wish.lengthM / FIRST_RADIUS_DIVISOR
        }
        if (best != null) return best
        // Ein See in einer Richtung ist kein Fehler, wenn es in den anderen Wege gibt; fehlende Daten nennt er immer.
        return failure?.takeUnless { it is RouteResult.NoRoute && anyRound }?.let { RoundResult.Failed(it) } ?: RoundResult.NoFit
    }

    private fun attempt(
        wish: RoundWish,
        radiusM: Int,
        direction: Int,
        deadline: Long,
        isCancelled: () -> Boolean,
    ): RoundResult {
        val suggestion = step(deadline, isCancelled) { loop(wish, radiusM, direction, it) }
        if (suggestion !is RouteResult.Success) return RoundResult.Failed(suggestion)
        val gap = suggestion.route.points.first().let { TrackStats.distanceMeters(wish.start, GeoPoint(it.lat, it.lon)) }
        if (gap > MAX_START_GAP_M) return RoundResult.StartTooFar(gap.roundToInt())
        val vias = vias(suggestion.route.points)
        if (vias.isEmpty()) return RoundResult.NoFit
        val plan = RoutePlan(listOf(wish.start) + vias + wish.start, wish.profile)
        val result = step(deadline, isCancelled) { route(plan, it) }
        if (result !is RouteResult.Success) return RoundResult.Failed(result)
        val ready = Planner.stateOf(result, plan) as PlanState.Ready
        val repeatedM = RouteShape.repeatedShare(result.route.points) * result.route.lengthM + ready.offRoadM
        return RoundResult.Found(plan, ready, (repeatedM / ready.totalM.coerceAtLeast(1)).coerceAtMost(1.0), direction)
    }

    private fun step(deadline: Long, isCancelled: () -> Boolean, run: (limitMs: Long) -> RouteResult): RouteResult {
        if (isCancelled()) return RouteResult.Cancelled
        val left = deadline - nowMs()
        return if (left <= 0) RouteResult.Timeout else run(left)
    }

    companion object {
        /** Mehr Zwischenpunkte wären auf der Karte nicht mehr einzeln zu greifen. */
        const val MAX_VIAS = 8

        /** Erlaubte Abweichung von der Wunschlänge. */
        const val TOLERANCE = 0.2

        /** Zeitlimit der ganzen Suche, wie bei einer einzelnen Route (ADR 0003). */
        const val LIMIT_MS = BRouterEngine.DEFAULT_TIMEOUT_MS

        /** Bis zu diesem Anteil doppelter Strecke wird nicht weitergesucht. */
        internal const val GOOD_REPEATED_SHARE = 0.15

        /** Mehr doppelte Strecke ist keine Runde mehr, sondern ein Weg hin und zurück; so etwas wird nicht angeboten. */
        internal const val MAX_REPEATED_SHARE = 0.25

        /** So weit darf der Start höchstens vom nächsten Weg entfernt sein (Wiese, großer Parkplatz). */
        const val MAX_START_GAP_M = 500.0

        /** Weitester Punkt einer Runde, grob: ein Kreis mit der Wunschlänge hat ein Drittel davon als Durchmesser. */
        private const val REACH_DIVISOR = 3.0
        private const val METERS_PER_DEGREE = 111_195.0
        private const val FIRST_RADIUS_DIVISOR = 5.0
        private const val MAX_CORRECTIONS = 3
        private const val MIN_RADIUS_M = 50.0
        private const val MIN_STEP = 0.4
        private const val MAX_STEP = 2.5
        private const val VIAS = 5

        /** Ausweich-Richtungen, wenn eine feste Richtung nichts taugt: höchstens zur Nachbar-Himmelsrichtung hin. */
        private val NEARBY = listOf(0, 20, -20, 35, -35)

        /**
         * Reihenfolge der Richtungen: bei „egal“ alle acht, sonst nahe der gewünschten; schon gezeigte fallen weg.
         */
        internal fun directions(wish: RoundWish): List<Int> {
            val all = wish.direction?.let { d -> NEARBY.map { Math.floorMod(d.degrees + it, 360) } }
                ?: RoundDirection.entries.map { it.degrees }
            return all.filterNot { it in wish.shown }
        }

        /** Kacheln, in die eine Runde nach [wish] führen kann; [tiles] = welche zu einer Luftlinie gehören. */
        internal fun tilesAround(wish: RoundWish, tiles: (List<GeoPoint>) -> List<String> = TileName::tilesFor): List<String> {
            val reach = wish.lengthM / REACH_DIVISOR / METERS_PER_DEGREE
            return directions(wish.copy(shown = emptySet())).flatMap { direction ->
                val angle = Math.toRadians(direction.toDouble())
                val lat = (wish.start.lat + reach * cos(angle)).coerceIn(-90.0, 90.0)
                val lon = wish.start.lon + reach * sin(angle) / cos(Math.toRadians(wish.start.lat)).coerceAtLeast(0.01)
                tiles(listOf(wish.start, GeoPoint(lat, lon.coerceIn(-180.0, 180.0))))
            }.distinct()
        }

        /**
         * Zwischenpunkte auf der vorgeschlagenen Linie, gleichmäßig über die nur einmal gegangenen Stücke verteilt. So
         * liegt keiner in einem Stichweg, und der neu gerechnete Plan lässt den Stichweg weg.
         */
        internal fun vias(line: List<RoutePoint>): List<GeoPoint> {
            val repeated = RouteShape.repeated(line)
            val single = line.zipWithNext { a, b -> RouteShape.length(a, b) }
                .mapIndexed { i, length -> if (repeated[i]) 0.0 else length }
            val total = single.sum()
            if (total == 0.0) return emptyList()
            var walked = 0.0
            val result = mutableListOf<GeoPoint>()
            single.forEachIndexed { i, length ->
                walked += length
                val due = total * (result.size + 1) / (VIAS + 1)
                if (length > 0 && result.size < VIAS && walked >= due) result += GeoPoint(line[i + 1].lat, line[i + 1].lon)
            }
            return result.distinct()
        }
    }
}
