package de.ctreitges.locuscraft.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.area.AreaRegion
import de.ctreitges.locuscraft.area.DataState
import de.ctreitges.locuscraft.area.TileRow
import de.ctreitges.locuscraft.planner.PlanState
import de.ctreitges.locuscraft.planner.RoundResult
import de.ctreitges.locuscraft.planner.RoundWish
import de.ctreitges.locuscraft.planner.RoutePlan
import de.ctreitges.locuscraft.routing.OtherRoute
import de.ctreitges.locuscraft.routing.Route
import de.ctreitges.locuscraft.routing.RouteResult
import de.ctreitges.locuscraft.routing.files.RoutingData
import de.ctreitges.locuscraft.routing.files.RoutingFiles
import de.ctreitges.locuscraft.track.GeoPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/** Was der Planer über kaputte Offline-Routen erfährt, steht danach in der Zeile „Offline-Routen“ (data-and-guides.md A.3). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PlannerBrokenRoutesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val dir = RoutingFiles.segmentDir(context)
    private val start = WorkBench.HERE
    private val goal = GeoPoint(50.352, 6.97)

    /** Die Engine, solange die Kachel kaputt ist und danach. */
    private var broken = true
    private val failure = RouteResult.BrokenTiles("Prüfsumme falsch")
    private val engine = object : RouteCalculator {
        override fun route(plan: RoutePlan): RouteResult = if (broken) failure else RouteResult.Success(sampleRoute(plan, 2_500))

        override fun otherRoute(shown: Route, alternative: Int, isCancelled: () -> Boolean): OtherRoute =
            if (broken) OtherRoute.Failed(failure) else OtherRoute.Found(shown, alternative = 1)

        override fun roundTrip(wish: RoundWish, loaded: Set<String>, isCancelled: () -> Boolean): RoundResult =
            if (broken) RoundResult.Failed(failure) else sampleRound(wish.start, 9_400, 0)

        override fun cancel() = Unit
    }

    @Before
    fun tilesAreLoaded() = listOf("E5_N50", "E5_N45").forEach { File(dir, "$it.rd5").writeText("x") }

    private val routing by lazy { RoutingData(context, scope, io = Dispatchers.Unconfined, online = { true }).apply { load() } }
    private val planner by lazy {
        PlannerController(
            context, scope, routing, saveRoute = { _, _, _ -> 1L }, showPlan = { _, _, _ -> }, shareFile = { _, _ -> },
            calculator = engine, background = Dispatchers.Unconfined, onMessage = {},
        ).apply { open() }
    }

    /** Der Stand, den das Blatt für die Gegend um [start] zeigt; der Vermerk wird jedes Mal neu gelesen. */
    private fun row() = TileRow.routing(
        AreaRegion.around(start.lat, start.lon), dir, brokenRouteNotes(context).broken(), emptySet(), System.currentTimeMillis(),
    ).state

    private fun plan(goal: GeoPoint = this.goal) = planner.load(listOf(start, goal), planner.plan.profile)

    @Test
    fun aBrokenRouteIsShownAsBrokenUntilARouteWorks() {
        assertEquals(DataState.PRESENT, row())
        plan()
        assertTrue("Planer: ${planner.state}", (planner.state as PlanState.NeedTiles).broken)
        assertEquals(DataState.BROKEN, row())
        broken = false
        plan()
        assertTrue("Planer: ${planner.state}", planner.state is PlanState.Ready)
        assertEquals(DataState.PRESENT, row())
    }

    @Test
    fun allAreasOfTheRouteAreNoted() {
        plan(goal = GeoPoint(49.99, 6.97))
        assertEquals(setOf("E5_N50", "E5_N45"), brokenRouteNotes(context).broken())
    }

    @Test
    fun anotherRouteAndARoundTripCountAsWell() {
        broken = false
        plan()
        broken = true
        planner.otherRoute()
        assertEquals("„Andere Strecke“ meldet kaputt", DataState.BROKEN, row())
        broken = false
        planner.otherRoute()
        assertEquals("„Andere Strecke“ gelingt", DataState.PRESENT, row())

        val round = RoundTripController(context, scope, planner, routing, { start }, noHint(), { _, _, _ -> })
        broken = true
        round.open()
        round.search()
        assertTrue("Rundtour: ${round.state}", (round.state as RoundState.NeedTiles).broken)
        assertEquals("Rundtour meldet kaputt", DataState.BROKEN, row())
        broken = false
        round.search()
        assertEquals("Rundtour gelingt", DataState.PRESENT, row())
    }

    @Test
    fun theNoteStaysOutOfBackups() {
        plan()
        val inside = context.noBackupFilesDir.walk().filter { it.isFile }.toList()
        assertEquals(1, inside.size)
        assertTrue("$inside", context.filesDir.walk().none { it.isFile && it.name == inside.single().name })
    }
}
