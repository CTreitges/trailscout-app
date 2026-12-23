package de.ctreitges.locuscraft.ui

import android.content.Context
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.io.ExportTarget
import de.ctreitges.locuscraft.io.GeoFormat
import de.ctreitges.locuscraft.planner.PlanState
import de.ctreitges.locuscraft.planner.RoundResult
import de.ctreitges.locuscraft.planner.RoundWish
import de.ctreitges.locuscraft.planner.RoutePlan
import de.ctreitges.locuscraft.planner.RouteSaving
import de.ctreitges.locuscraft.routing.OtherRoute
import de.ctreitges.locuscraft.routing.Route
import de.ctreitges.locuscraft.routing.RouteResult
import de.ctreitges.locuscraft.routing.files.RoutingData
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.TrackStats
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** „Andere Strecke“ und „Andere Runde“ suchen noch, während der Nutzer schon speichert, teilt, beendet oder abbricht. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PlannerSearchRaceTest {
    private val start = WorkBench.HERE
    private val goal = GeoPoint(50.352, 6.97)

    /** 2,0 km sind zu sehen, 3,0 km kämen aus der Suche. */
    private fun searchingOtherRoute() = WorkBench().apply {
        planner.open()
        tapMap(start)
        tapMap(goal)
        finish()
        calculator.others += OtherRoute.Found(sampleRoute(RoutePlan(listOf(start, goal)), 3_000), alternative = 1)
        planner.otherRoute()
    }

    /** 9,4 km sind zu sehen, 10,7 km kämen aus der Suche. */
    private fun searchingAnotherRound() = WorkBench().apply {
        calculator.rounds += sampleRound(start, 9_400, 0)
        works.toRound()
        round.search()
        finish()
        calculator.rounds += sampleRound(start, 10_700, 45)
        round.another()
    }

    private fun WorkBench.save(): String {
        assertTrue(planner.showsSaveScreen)
        planner.save(RouteSaving.form(planner.state as PlanState.Ready, "n", ""))
        finish()
        return called.joinToString()
    }

    private fun assertSaved(km: String, text: String) = assertTrue("gespeichert: $text", km in text)

    @Test
    fun savingKeepsTheRouteThatWasShown() {
        val bench = searchingOtherRoute()
        bench.planner.actions({ start }, noHint()).onSave()
        bench.finish()
        assertSaved("2,0", bench.save())
    }

    @Test
    fun savingKeepsTheRoundThatWasShown() {
        val bench = searchingAnotherRound()
        bench.planner.actions({ start }, noHint()).onSave()
        bench.finish()
        assertSaved("9,4", bench.save())
    }

    @Test
    fun savingInTheCloseQuestionKeepsWhatWasShown() {
        for ((bench, km) in listOf(searchingOtherRoute() to "2,0", searchingAnotherRound() to "9,4")) {
            bench.planner.requestClose()
            bench.finish()
            bench.planner.saveInsteadOfClosing()
            bench.finish()
            assertSaved(km, bench.save())
        }
    }

    @Test
    fun sharingSendsWhatWasShown() {
        for ((bench, meters) in listOf(searchingOtherRoute() to 2_000.0, searchingAnotherRound() to 9_400.0)) {
            bench.planner.actions({ start }, noHint()).onShare()
            bench.finish()
            bench.planner.share(GeoFormat.GPX)
            val draft = bench.shared.single() as ExportTarget.Draft
            assertEquals(meters, TrackStats.lengthMeters(draft.points.map { GeoPoint(it.lat, it.lon) }), 50.0)
        }
    }

    /** Wer das Formular wieder schließt, findet die Strecke unverändert und kann neu suchen. */
    @Test
    fun afterCancellingTheFormSearchingStillWorks() {
        val bench = searchingOtherRoute()
        bench.planner.saving = true
        bench.finish()
        bench.planner.saving = false
        assertFalse(bench.planner.searchingRoute)
        bench.planner.otherRoute()
        bench.finish()
        assertEquals(3_000, (bench.planner.state as PlanState.Ready).route.lengthM)
    }

    /** Rechnet, bis der Test sie lässt oder jemand abbricht. Wie bei BRouter gilt ein Abbruch nur der laufenden Berechnung. */
    private class Slow : RouteCalculator {
        val started = CountDownLatch(1)
        private val stop = CountDownLatch(1)

        @Volatile
        private var running = false

        @Volatile
        private var cancelled = false

        fun letFinish() = stop.countDown()

        override fun route(plan: RoutePlan): RouteResult {
            running = true
            started.countDown()
            stop.await(20, TimeUnit.SECONDS)
            return if (cancelled) RouteResult.Cancelled else RouteResult.Success(sampleRoute(plan, 9_400))
        }

        override fun otherRoute(shown: Route, alternative: Int, isCancelled: () -> Boolean): OtherRoute = OtherRoute.None

        override fun roundTrip(wish: RoundWish, loaded: Set<String>, isCancelled: () -> Boolean): RoundResult =
            if (isCancelled()) RoundResult.Failed(RouteResult.Cancelled) else RoundResult.NoFit

        override fun cancel() {
            if (!running) return
            cancelled = true
            stop.countDown()
        }
    }

    @Test
    fun cancellingAnotherRoundAfterRotatingLeavesThePlannerCalculating() {
        val before = WorkBench()
        before.calculator.rounds += sampleRound(start, 9_400, 0)
        before.works.toRound()
        before.round.search()
        before.finish()
        val saved = Bundle()
        before.planner.saveState(saved)
        before.round.saveState(saved)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val routing = RoutingData(context, scope, io = Dispatchers.Unconfined, dir = WorkBench.tileDir("E5_N50"), online = { true }).apply { load() }
        val engine = Slow()
        val planner = PlannerController(
            context, scope, routing, saveRoute = { _, _, _ -> 1L }, showPlan = { _, _, _ -> }, shareFile = { _, _ -> },
            calculator = engine, background = Dispatchers.IO, onMessage = {},
        )
        val round = RoundTripController(context, scope, planner, routing, { start }, noHint(), { _, _, _ -> })
        planner.restoreState(saved)
        round.restoreState(saved)
        assertTrue(engine.started.await(10, TimeUnit.SECONDS))
        round.another()
        round.cancelSearch()
        engine.letFinish()
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (planner.state == PlanState.Computing && System.nanoTime() < end) Thread.sleep(20)
        assertTrue("„Starten“ wird frei, Stand: ${planner.state}", planner.state is PlanState.Ready)
        assertFalse(round.searchingAnother)
    }
}
