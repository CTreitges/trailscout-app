package de.ctreitges.locuscraft.navigation

import de.ctreitges.locuscraft.routing.Route
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.TrackStats
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Was die App führt: eine berechnete Route (mit Neuberechnung) oder ein gespeicherter Track (nur Warnung). */
sealed interface GuidanceTarget {
    data class FollowRoute(val route: Route) : GuidanceTarget

    data class FollowTrack(val name: String, val points: List<GeoPoint>, val rules: GuidanceRules) : GuidanceTarget
}

/** Bitte an die App: ab [GeoPoint] des Standorts über die noch offenen Wegpunkte neu rechnen ([id] gegen veraltete Antworten). */
data class RerouteRequest(val id: Int, val waypoints: List<GeoPoint>, val profile: RoutingProfile)

/** Warum die Neuberechnung nicht ging: Routing-Daten fehlen oder die Engine fand keinen Weg (Zeitlimit, Fehler). */
enum class RerouteFailure { NO_DATA, NO_ROUTE }

/** Luftlinie zum nächsten Punkt der Route, wenn nicht neu gerechnet werden kann; [bearingDeg] 0 = Nord, im Uhrzeigersinn. */
data class Beeline(val distanceM: Double, val bearingDeg: Double)

/**
 * Was die Navigationsanzeige zeigt. [line] = aktuell geführte Linie, [lineVersion] wächst mit jeder neuen Route;
 * [waitingForFix] bis zum ersten Standort; [newRoute] nach einer Neuberechnung bis zur ersten Abbiegung auf ihr
 * (die Anzeige sagt dann „Neue Route“, damit der Wechsel der Linie nicht überrascht).
 */
data class GuidanceView(
    val isTrack: Boolean,
    val title: String?,
    val line: List<GeoPoint>,
    val lineVersion: Int,
    val nextTurn: UpcomingTurn?,
    val remainingM: Double,
    val remainingS: Double?,
    val off: Boolean,
    val offsetM: Double,
    val rerouting: Boolean,
    val beeline: Beeline?,
    val finished: Boolean,
    val waitingForFix: Boolean,
    val newRoute: Boolean = false,
)

/** Ergebnis eines Fixes: Ansagen in Sprechreihenfolge, ggf. Neuberechnung starten bzw. die laufende abbrechen. */
data class GuidanceStep(
    val announcements: List<Announcement>,
    val reroute: RerouteRequest? = null,
    val cancelReroute: Boolean = false,
)

/**
 * Eine Navigation von Start bis Beenden, reine Logik ohne Android: führt [Navigator] bzw. [TrackGuide], verlangt nach
 * „Route verlassen“ eine Neuberechnung ab Standort über die noch offenen Wegpunkte und tauscht danach die Route.
 * Kommt man vor dem Ergebnis auf die Route zurück, wird die Neuberechnung verworfen. Geht sie nicht (keine Daten,
 * kein Weg), führt die Anzeige per Luftlinie zum nächsten Routenpunkt, bis man wieder auf der Route ist.
 */
class GuidanceSession(private val target: GuidanceTarget) {
    private var navigator: Navigator? = null
    private var trackGuide: TrackGuide? = null
    private var line: RouteLine
    private var lineVersion = 0

    /** Laufmeter der Wegpunkte (ohne Start) auf der aktuellen Route, für „noch offene Wegpunkte“. */
    private var waypointAlong: List<Pair<GeoPoint, Double>> = emptyList()
    private var pendingId: Int? = null
    private var nextId = 1
    private var beelineActive = false
    private var lastAlongM = 0.0

    var view: GuidanceView
        private set

    init {
        when (target) {
            is GuidanceTarget.FollowRoute -> {
                line = useRoute(target.route, rerouted = false)
            }
            is GuidanceTarget.FollowTrack -> {
                line = RouteLine(target.points)
                trackGuide = TrackGuide(target.points, target.rules)
            }
        }
        view = GuidanceView(
            isTrack = target is GuidanceTarget.FollowTrack,
            title = (target as? GuidanceTarget.FollowTrack)?.name,
            line = line.points,
            lineVersion = lineVersion,
            nextTurn = null,
            remainingM = line.lengthM,
            remainingS = (target as? GuidanceTarget.FollowRoute)?.route?.durationS?.toDouble(),
            off = false,
            offsetM = 0.0,
            rerouting = false,
            beeline = null,
            finished = false,
            waitingForFix = true,
        )
    }

    private fun useRoute(planned: Route, rerouted: Boolean): RouteLine {
        val route = withOffRoadStart(planned)
        val nav = Navigator(route, rerouted = rerouted)
        navigator = nav
        val newLine = RouteLine(route.points.map { GeoPoint(it.lat, it.lon) })
        waypointAlong = route.waypoints.drop(1).map { it to newLine.project(it).alongM }
        return newLine
    }

    fun update(fix: NavFix): GuidanceStep {
        trackGuide?.let { return updateTrack(it, fix) }
        val nav = navigator!!
        val result = nav.update(fix)
        lastAlongM = result.progress.alongM
        val out = result.announcements.toMutableList()
        var request: RerouteRequest? = null
        var cancel = false
        val kinds = result.announcements.map { it.kind }
        if (Announcement.Kind.OFF_ROUTE in kinds && pendingId == null && !result.arrived) {
            val id = nextId++
            pendingId = id
            out += Announcement(Announcement.Kind.REROUTING, AnnouncementTexts.REROUTING)
            request = RerouteRequest(id, listOf(fix.point) + openWaypoints(), nav.route.profile)
        }
        if (Announcement.Kind.BACK_ON_ROUTE in kinds) {
            cancel = pendingId != null
            pendingId = null
            beelineActive = false
        }
        view = view.copy(
            nextTurn = if (result.offRoute) null else result.nextTurn,
            remainingM = result.progress.remainingM,
            remainingS = result.progress.remainingS,
            off = result.offRoute,
            offsetM = result.progress.offsetM,
            rerouting = pendingId != null,
            beeline = if (beelineActive && result.offRoute) beeline(fix.point, result.progress.snapped) else null,
            finished = result.arrived,
            waitingForFix = false,
            newRoute = view.newRoute && !result.offRoute && !result.arrived && Announcement.Kind.NOW !in kinds,
        )
        return GuidanceStep(out, request, cancel)
    }

    private fun updateTrack(guide: TrackGuide, fix: NavFix): GuidanceStep {
        val result = guide.update(fix)
        view = view.copy(
            remainingM = result.progress.remainingM,
            off = result.offTrack,
            offsetM = result.progress.offsetM,
            beeline = if (result.offTrack) beeline(fix.point, result.progress.snapped) else null,
            finished = result.finished,
            waitingForFix = false,
        )
        return GuidanceStep(result.announcements)
    }

    /** Wegpunkte, die noch vor dem Standort liegen (Ziel immer); vorbeigegangene Zwischenziele fallen weg. */
    private fun openWaypoints(): List<GeoPoint> {
        val open = waypointAlong.dropLast(1).filter { (_, along) -> along > lastAlongM }.map { it.first }
        return open + waypointAlong.last().first
    }

    /** Neue Route ist da: ab jetzt führt sie (erste Ansage beim nächsten Fix: „Neue Route …“). Veraltet → false. */
    fun rerouted(id: Int, route: Route): Boolean {
        if (id != pendingId) return false
        pendingId = null
        beelineActive = false
        line = useRoute(route, rerouted = true)
        lineVersion++
        view = view.copy(
            line = line.points,
            lineVersion = lineVersion,
            nextTurn = null,
            remainingM = line.lengthM,
            remainingS = route.durationS.toDouble(),
            off = false,
            rerouting = false,
            beeline = null,
            newRoute = true,
        )
        return true
    }

    /** Neuberechnung ging nicht: Ansage und Luftlinie zur Route, bis man zurück ist. Veraltet → keine Ansage. */
    fun rerouteFailed(id: Int, failure: RerouteFailure): List<Announcement> {
        if (id != pendingId) return emptyList()
        pendingId = null
        beelineActive = true
        view = view.copy(rerouting = false)
        val text = when (failure) {
            RerouteFailure.NO_DATA -> AnnouncementTexts.NO_ROUTING_DATA
            RerouteFailure.NO_ROUTE -> AnnouncementTexts.NO_NEW_ROUTE
        }
        return listOf(Announcement(Announcement.Kind.REROUTE_FAILED, text))
    }

    companion object {
        /** Ab diesem Abstand vom Start zum ersten Wegpunkt beginnt die geführte Linie mit einem Stück Luftlinie. */
        const val OFF_ROAD_START_M = 15.0

        /**
         * BRouter beginnt am nächsten Weg. Liegt der Start (z. B. der Standort bei der Neuberechnung) weiter weg, beginnt
         * die geführte Linie mit der Luftlinie dorthin — sonst gälte man sofort wieder als „abseits“ und die
         * Neuberechnung liefe im Kreis. Hinweise rücken um den eingefügten Punkt weiter.
         */
        fun withOffRoadStart(route: Route): Route {
            val start = route.waypoints.firstOrNull() ?: return route
            val first = route.points.firstOrNull() ?: return route
            if (TrackStats.distanceMeters(start, GeoPoint(first.lat, first.lon)) <= OFF_ROAD_START_M) return route
            val lead = first.copy(lat = start.lat, lon = start.lon, timeS = first.timeS?.let { 0.0 })
            return route.copy(
                points = listOf(lead) + route.points,
                hints = route.hints.map { it.copy(pointIndex = it.pointIndex + 1) },
            )
        }

        /** Luftlinie von [from] nach [to]: Entfernung und Kompassrichtung (Großkreis-Anfangskurs). */
        fun beeline(from: GeoPoint, to: GeoPoint): Beeline {
            val lat1 = Math.toRadians(from.lat)
            val lat2 = Math.toRadians(to.lat)
            val dLon = Math.toRadians(to.lon - from.lon)
            val y = sin(dLon) * cos(lat2)
            val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
            val bearing = (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
            return Beeline(TrackStats.distanceMeters(from, to), bearing)
        }

        /** Acht Himmelsrichtungen für Anzeige und Ansage („Nordost“). */
        fun compassWord(bearingDeg: Double): String =
            listOf("Nord", "Nordost", "Ost", "Südost", "Süd", "Südwest", "West", "Nordwest")[
                (((bearingDeg % 360 + 360) % 360 + 22.5) / 45).toInt() % 8,
            ]
    }
}
