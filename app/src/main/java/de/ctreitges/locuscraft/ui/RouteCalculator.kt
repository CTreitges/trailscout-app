package de.ctreitges.locuscraft.ui

import android.content.Context
import android.os.SystemClock
import android.util.Log
import de.ctreitges.locuscraft.planner.RoundResult
import de.ctreitges.locuscraft.planner.RoundTrip
import de.ctreitges.locuscraft.planner.RoundWish
import de.ctreitges.locuscraft.planner.RoutePlan
import de.ctreitges.locuscraft.routing.BRouterEngine
import de.ctreitges.locuscraft.routing.OtherRoute
import de.ctreitges.locuscraft.routing.Route
import de.ctreitges.locuscraft.routing.RouteResult
import de.ctreitges.locuscraft.routing.files.RoutingFiles

/**
 * Alle Berechnungen des Planers. Blockieren und gehören in den Hintergrund, nie zwei zugleich (dafür sorgt
 * [PlannerController.calculate]). Fehler sind Ergebnisse, keine Ausnahmen.
 */
interface RouteCalculator {
    fun route(plan: RoutePlan): RouteResult

    fun otherRoute(shown: Route, alternative: Int, isCancelled: () -> Boolean): OtherRoute

    fun roundTrip(wish: RoundWish, loaded: Set<String>, isCancelled: () -> Boolean): RoundResult

    /** Hält die laufende Berechnung an; sie endet dann als „abgebrochen“. */
    fun cancel()
}

/** Rechnet mit der eingebetteten Engine; eingerichtet wird sie bei der ersten Berechnung (Profile kopieren). */
class BRouterCalculator(private val context: Context) : RouteCalculator {
    @Volatile
    private var engine: BRouterEngine? = null

    private fun engine() = engine ?: RoutingFiles.engine(context).also { engine = it }

    override fun route(plan: RoutePlan): RouteResult = timed("Route ${plan.points.size} Punkte, ${plan.profile}", ::summary) {
        try {
            engine().route(plan.points, plan.profile, plan.alternative)
        } catch (e: Exception) {
            failed(e)
        }
    }

    override fun otherRoute(shown: Route, alternative: Int, isCancelled: () -> Boolean): OtherRoute =
        timed("Andere Strecke nach Variante $alternative", { it.javaClass.simpleName }) {
            try {
                engine().otherRoute(shown, alternative, isCancelled = isCancelled)
            } catch (e: Exception) {
                OtherRoute.Failed(failed(e))
            }
        }

    override fun roundTrip(wish: RoundWish, loaded: Set<String>, isCancelled: () -> Boolean): RoundResult =
        timed("Rundtour ${wish.lengthM} m, ${wish.profile}, ${wish.direction}", { it.javaClass.simpleName }) {
            try {
                RoundTrip(engine()).find(wish, loaded = loaded, isCancelled = isCancelled)
            } catch (e: Exception) {
                RoundResult.Failed(failed(e))
            }
        }

    override fun cancel() {
        engine?.cancel()
    }

    private fun failed(e: Exception) = RouteResult.Failed(e.message ?: e.toString())

    private fun summary(result: RouteResult) =
        (result as? RouteResult.Success)?.route?.let { "${it.lengthM} m, ${it.points.size} Linienpunkte" } ?: result.toString()

    private fun <T> timed(what: String, summary: (T) -> String, run: () -> T): T {
        val started = SystemClock.elapsedRealtime()
        return run().also { Log.i(TAG, "$what: ${SystemClock.elapsedRealtime() - started} ms, ${summary(it)}") }
    }

    private companion object {
        const val TAG = "LcPlanner"
    }
}
