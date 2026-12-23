package de.ctreitges.locuscraft.ui

import android.content.Context
import de.ctreitges.locuscraft.area.BrokenRouteNotes
import de.ctreitges.locuscraft.area.FileStamp
import de.ctreitges.locuscraft.planner.RoundResult
import de.ctreitges.locuscraft.planner.RoundWish
import de.ctreitges.locuscraft.planner.RoutePlan
import de.ctreitges.locuscraft.routing.OtherRoute
import de.ctreitges.locuscraft.routing.Route
import de.ctreitges.locuscraft.routing.RouteResult
import de.ctreitges.locuscraft.routing.TileName
import de.ctreitges.locuscraft.routing.files.RoutingFiles
import de.ctreitges.locuscraft.track.GeoPoint
import java.io.File

/** Der Vermerk „Offline-Routen kaputt“ auf diesem Handy; dieser Ordner kommt nie in eine Sicherung. */
fun brokenRouteNotes(context: Context) =
    BrokenRouteNotes(File(context.noBackupFilesDir, BrokenRouteNotes.FILE_NAME), RoutingFiles.segmentDir(context))

/** Rechnet mit [calculator] und merkt sich in [notes], welche Offline-Routen dabei kaputt waren oder funktioniert haben. */
internal class NotingCalculator(private val calculator: RouteCalculator, private val notes: BrokenRouteNotes) : RouteCalculator by calculator {
    override fun route(plan: RoutePlan): RouteResult {
        val before = stamps(plan.points)
        val result = calculator.route(plan)
        if (result is RouteResult.Success) worked(result.route) else failed(result, before)
        return result
    }

    override fun otherRoute(shown: Route, alternative: Int, isCancelled: () -> Boolean): OtherRoute {
        val before = stamps(shown.waypoints)
        val result = calculator.otherRoute(shown, alternative, isCancelled)
        when (result) {
            is OtherRoute.Found -> worked(result.route)
            is OtherRoute.Failed -> failed(result.result, before)
            OtherRoute.None -> Unit
        }
        return result
    }

    override fun roundTrip(wish: RoundWish, loaded: Set<String>, isCancelled: () -> Boolean): RoundResult {
        val before = stamps(listOf(wish.start)) // dieselben Gebiete, die die Rundtour dann zum Neuladen anbietet
        val result = calculator.roundTrip(wish, loaded, isCancelled)
        when (result) {
            is RoundResult.Found -> worked(result.ready.route)
            is RoundResult.Failed -> failed(result.result, before)
            RoundResult.NoFit, is RoundResult.StartTooFar -> Unit
        }
        return result
    }

    private fun stamps(points: List<GeoPoint>) = notes.stamps(TileName.tilesFor(points))

    private fun worked(route: Route) = notes.worked(route.points.mapTo(HashSet()) { TileName.forPoint(it.lat, it.lon) })

    private fun failed(result: RouteResult, before: Map<String, FileStamp>) {
        if (result is RouteResult.BrokenTiles) notes.report(before)
    }
}
