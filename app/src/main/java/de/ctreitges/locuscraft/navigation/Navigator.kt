package de.ctreitges.locuscraft.navigation

import de.ctreitges.locuscraft.routing.Route
import de.ctreitges.locuscraft.track.GeoPoint
import kotlin.math.max

/**
 * Abbiege-Navigation auf einer berechneten Route, reine Logik ohne Android: je Fix Fortschritt, nächste Abbiegung,
 * Abweichung und die fälligen Ansagen. Nach [Announcement.Kind.OFF_ROUTE] berechnet die App neu und startet mit der
 * neuen Route einen neuen [Navigator] mit [rerouted] = true (Ansage „Neue Route …“ statt „Navigation gestartet …“).
 *
 * Ansagen je Abbiegung: einmal „In … Metern …“ (Abstand ≤ [GuidanceRules.preAnnounceM]) und einmal „Jetzt …“
 * (≤ [GuidanceRules.nowM]); nur die nächste Abbiegung wird angesagt, abseits der Route keine. Lage, Abbiegungen und
 * Ziel folgen nur verlässlichen Fixes ([LineTracker]).
 */
class Navigator(
    val route: Route,
    val rules: GuidanceRules = GuidanceRules.forProfile(route.profile),
    private val rerouted: Boolean = false,
) {
    private val line = RouteLine(
        points = route.points.map { GeoPoint(it.lat, it.lon) },
        timesS = route.points.map { it.timeS }.takeIf { times -> times.all { it != null } }?.map { it!! },
    )

    /** Ansagbare Hinweise (Index in `route.hints`) mit ihrer Handlung und Laufmetern, in Fahrtrichtung. */
    private val turns: List<Turn> = route.hints.withIndex()
        .filter { (_, hint) -> hint.pointIndex in route.points.indices }
        .mapNotNull { (index, hint) ->
            AnnouncementTexts.action(hint)?.let { Turn(index, it, line.alongAt(hint.pointIndex)) }
        }
        .sortedBy { it.alongM }

    private class Turn(val hintIndex: Int, val action: String, val alongM: Double) {
        var preDone = false
        var nowDone = false
    }

    private val deviation = DeviationDetector(rules)
    private val tracker = LineTracker(line, rules)
    private var started = false
    private var destinationAnnounced = false
    private var arrived = false

    fun update(fix: NavFix): NavUpdate {
        val located = tracker.locate(fix)
        val projection = located.projection
        val along = located.alongM
        val remainingM = max(0.0, line.lengthM - along)
        val out = mutableListOf<Announcement>()

        if (!arrived) {
            if (!started) {
                started = true
                val text = if (rerouted) AnnouncementTexts.newRoute(remainingM) else AnnouncementTexts.start(remainingM)
                out += Announcement(Announcement.Kind.START, text)
            }
            when (deviation.update(projection.offsetM, fix.accuracyM)) {
                DeviationDetector.Change.LEFT ->
                    out += Announcement(Announcement.Kind.OFF_ROUTE, AnnouncementTexts.OFF_ROUTE)
                DeviationDetector.Change.RETURNED ->
                    out += Announcement(Announcement.Kind.BACK_ON_ROUTE, AnnouncementTexts.BACK_ON_ROUTE)
                null -> Unit
            }
            if (!deviation.isOff) {
                if (remainingM <= rules.arrivalM) {
                    arrived = true
                    out += Announcement(Announcement.Kind.ARRIVAL, AnnouncementTexts.ARRIVED)
                } else {
                    announce(along, remainingM, out)
                }
            }
        }

        val next = nextTurn(along)
        return NavUpdate(
            progress = Progress(
                alongM = along,
                remainingM = remainingM,
                remainingS = remainingSeconds(along, remainingM),
                offsetM = projection.offsetM,
                snapped = projection.point,
            ),
            nextTurn = next?.let {
                UpcomingTurn(it.hintIndex, route.hints[it.hintIndex], it.alongM - along, AnnouncementTexts.label(it.action))
            },
            offRoute = deviation.isOff,
            arrived = arrived,
            announcements = out,
        )
    }

    /**
     * Erste noch nicht vollständig angesagte Abbiegung vor dem Standort (ohne Nebenwirkung, auch für die Anzeige);
     * überholte (z. B. während einer GPS-Lücke) werden nicht nachträglich angesagt.
     */
    private fun nextTurn(along: Double): Turn? = turns.firstOrNull { !it.nowDone && it.alongM >= along }

    private fun announce(along: Double, remainingM: Double, out: MutableList<Announcement>) {
        val turn = nextTurn(along)
        if (turn == null) {
            if (!destinationAnnounced && remainingM <= rules.preAnnounceM) {
                destinationAnnounced = true
                out += Announcement(Announcement.Kind.DESTINATION_AHEAD, AnnouncementTexts.destinationAhead(remainingM))
            }
            return
        }
        val distance = turn.alongM - along
        when {
            distance <= rules.nowM -> {
                turn.preDone = true
                turn.nowDone = true
                val following = turns.firstOrNull { it.alongM > turn.alongM && !it.nowDone }
                    ?.takeIf { it.alongM - turn.alongM <= rules.chainM }
                following?.preDone = true
                out += Announcement(
                    Announcement.Kind.NOW,
                    AnnouncementTexts.now(turn.action, following?.action),
                    turn.hintIndex,
                )
            }
            !turn.preDone && distance <= rules.preAnnounceM -> {
                turn.preDone = true
                out += Announcement(Announcement.Kind.PRE, AnnouncementTexts.pre(turn.action, distance), turn.hintIndex)
            }
        }
    }

    /** Restzeit aus den Planzeiten der Engine, sonst anteilig aus der Gesamtdauer. */
    private fun remainingSeconds(along: Double, remainingM: Double): Double? {
        val total = line.totalTimeS
        val at = line.timeAt(along)
        if (total != null && at != null) return max(0.0, total - at)
        if (route.durationS <= 0 || line.lengthM <= 0) return null
        return route.durationS * remainingM / line.lengthM
    }
}
