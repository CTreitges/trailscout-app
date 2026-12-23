package de.ctreitges.locuscraft.ui

import android.content.Context
import de.ctreitges.locuscraft.area.BrokenRouteNotes
import de.ctreitges.locuscraft.planner.RoundResult
import de.ctreitges.locuscraft.planner.RoundTrip
import de.ctreitges.locuscraft.planner.RoundWish
import de.ctreitges.locuscraft.planner.RoutePlan
import de.ctreitges.locuscraft.routing.OtherRoute
import de.ctreitges.locuscraft.routing.Route
import de.ctreitges.locuscraft.routing.RouteResult
import de.ctreitges.locuscraft.routing.TileName
import de.ctreitges.locuscraft.routing.files.RoutingFiles
import java.io.File

/** Der Vermerk „Offline-Routen kaputt“ auf diesem Handy; dieser Ordner kommt nie in eine Sicherung. */
fun brokenRouteNotes(context: Context) =
    BrokenRouteNotes(File(context.noBackupFilesDir, BrokenRouteNotes.FILE_NAME), RoutingFiles.segmentDir(context))

/**
 * Rechnet mit [calculator] und merkt sich in [notes], welche Offline-Routen dabei kaputt waren oder funktioniert haben.
 * Die Suche nach dem kaputten Gebiet gehört zur Berechnung: [cancel] beendet auch sie.
 */
internal class NotingCalculator(private val calculator: RouteCalculator, private val notes: BrokenRouteNotes) : RouteCalculator by calculator {
    /** Gilt für die laufende Berechnung; es läuft nie mehr als eine ([RouteCalculator]). */
    @Volatile
    private var cancelled = false

    override fun cancel() {
        cancelled = true
        calculator.cancel()
    }

    override fun route(plan: RoutePlan): RouteResult {
        cancelled = false
        val attempt = notes.attempt(TileName.tilesNear(plan.points))
        return attempt.finished(calculator.route(plan)) { cancelled }
    }

    override fun otherRoute(shown: Route, alternative: Int, isCancelled: () -> Boolean): OtherRoute {
        cancelled = false
        val attempt = notes.attempt(TileName.tilesNear(shown.waypoints))
        return when (val result = calculator.otherRoute(shown, alternative, isCancelled)) {
            is OtherRoute.Found -> result.also { attempt.worked(it.route) }
            is OtherRoute.Failed -> OtherRoute.Failed(attempt.finished(result.result) { cancelled || isCancelled() })
            OtherRoute.None -> result
        }
    }

    override fun roundTrip(wish: RoundWish, loaded: Set<String>, isCancelled: () -> Boolean): RoundResult {
        cancelled = false
        val attempt = notes.attempt(RoundTrip.tilesAround(wish, TileName::tilesNear))
        return when (val result = calculator.roundTrip(wish, loaded, isCancelled)) {
            is RoundResult.Found -> result.also { attempt.worked(it.ready.route) }
            is RoundResult.Failed -> RoundResult.Failed(attempt.finished(result.result) { cancelled || isCancelled() })
            RoundResult.NoFit, is RoundResult.StartTooFar -> result
        }
    }
}
