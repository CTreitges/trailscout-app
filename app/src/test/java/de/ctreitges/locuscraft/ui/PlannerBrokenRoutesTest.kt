package de.ctreitges.locuscraft.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sun.net.httpserver.HttpServer
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.area.AreaRegion
import de.ctreitges.locuscraft.area.DataState
import de.ctreitges.locuscraft.area.TileRow
import de.ctreitges.locuscraft.planner.PlanError
import de.ctreitges.locuscraft.planner.PlanState
import de.ctreitges.locuscraft.planner.RoundDirection
import de.ctreitges.locuscraft.planner.RoundResult
import de.ctreitges.locuscraft.planner.RoundWish
import de.ctreitges.locuscraft.planner.RoutePlan
import de.ctreitges.locuscraft.routing.OtherRoute
import de.ctreitges.locuscraft.routing.Route
import de.ctreitges.locuscraft.routing.RouteResult
import de.ctreitges.locuscraft.routing.TileFixture
import de.ctreitges.locuscraft.routing.files.RoutingData
import de.ctreitges.locuscraft.routing.files.RoutingFiles
import de.ctreitges.locuscraft.routing.files.TileDownloader
import de.ctreitges.locuscraft.track.GeoPoint
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/** Was der Planer über kaputte Offline-Routen erfährt, steht danach in der Zeile „Offline-Routen“ (data-and-guides.md A.3). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PlannerBrokenRoutesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val dir = RoutingFiles.segmentDir(context)
    private var start = WorkBench.HERE
    private val goal = GeoPoint(50.352, 6.97)

    /** Die Engine, solange die Kachel kaputt ist und danach. */
    private var broken = true
    private var failure = RouteResult.BrokenTiles("top index checksum error")

    /** Geschieht, während die Engine rechnet. */
    private var meanwhile = {}
    private val engine = object : RouteCalculator {
        override fun route(plan: RoutePlan): RouteResult = if (broken) failure.also { meanwhile() } else RouteResult.Success(sampleRoute(plan, 2_500))

        override fun otherRoute(shown: Route, alternative: Int, isCancelled: () -> Boolean): OtherRoute =
            if (broken) OtherRoute.Failed(failure).also { meanwhile() } else OtherRoute.Found(shown, alternative = 1)

        override fun roundTrip(wish: RoundWish, loaded: Set<String>, isCancelled: () -> Boolean): RoundResult =
            if (broken) RoundResult.Failed(failure).also { meanwhile() } else sampleRound(wish.start, 9_400, 0)

        override fun cancel() = Unit
    }

    /** Was der Server liefert; fehlt ein Name, scheitert der Download. */
    private val server = mutableMapOf<String, ByteArray>()
    private val requests = CopyOnWriteArrayList<String>()
    private val http = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { exchange ->
            val name = exchange.requestURI.path.removePrefix("/")
            requests += name
            val bytes = server[name]
            exchange.sendResponseHeaders(if (bytes == null) 503 else 200, bytes?.size?.toLong() ?: -1)
            bytes?.let { exchange.responseBody.write(it) }
            exchange.close()
        }
        start()
    }

    /** Beide lassen sich öffnen: Der Schaden, den die nachgestellte Engine meldet, liegt weiter hinten. */
    @Before
    fun tilesAreLoaded() = listOf("E5_N50", "E5_N45").forEach { File(dir, "$it.rd5").writeBytes(TileFixture.healthy()) }

    @After
    fun stop() = http.stop(0)

    private val routing by lazy {
        fun url(name: String) = URI("http://127.0.0.1:${http.address.port}/$name").toURL()
        RoutingData(context, scope, io = Dispatchers.Unconfined, newDownloader = { TileDownloader(dir, ::url, { Long.MAX_VALUE }) }, online = { true }).apply { load() }
    }
    private var background: CoroutineDispatcher = Dispatchers.Unconfined
    private val planner by lazy {
        PlannerController(
            context, scope, routing, saveRoute = { _, _, _ -> 1L }, showPlan = { _, _, _ -> }, shareFile = { _, _ -> },
            calculator = engine, background = background, onMessage = {},
        ).apply { open() }
    }

    /** Die Zeile, die das Blatt für die Gegend um [start] zeigt; der Vermerk wird jedes Mal neu gelesen. */
    private fun fullRow() = TileRow.routing(
        AreaRegion.around(start.lat, start.lon), dir, brokenRouteNotes(context).broken(), emptySet(), System.currentTimeMillis(),
    )

    private fun row() = fullRow().state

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

    /** Start kurz nördlich der Gebietsgrenze 50,0° N: Angebot und Vermerk nennen immer dieselben Gebiete. */
    @Test
    fun plannerAndRoundTripOfferExactlyTheNotedAreas() {
        start = GeoPoint(50.01, 6.95)
        val round = RoundTripController(context, scope, planner, routing, { start }, noHint(), { _, _, _ -> })
        round.open()
        round.chooseDirection(RoundDirection.SOUTH)
        round.search()
        assertEquals("ohne Namen: Start und Nachbar", RoundState.NeedTiles(listOf("E5_N50", "E5_N45"), broken = true), round.state)
        assertEquals(setOf("E5_N50", "E5_N45"), brokenRouteNotes(context).broken())

        listOf("E5_N50", "E5_N45").forEach { File(dir, "$it.rd5").appendText("neu") }
        failure = RouteResult.BrokenTiles("lookup version mismatch (old rd5?) lookups.dat=11 E5_N45.rd5=10")
        round.search()
        assertEquals("die Engine nennt den Nachbarn", RoundState.NeedTiles(listOf("E5_N45"), broken = true), round.state)
        assertEquals(setOf("E5_N45"), brokenRouteNotes(context).broken())
        assertEquals("das Blatt lädt nur den Nachbarn neu", listOf("E5_N45"), fullRow().toLoad)

        plan(goal = GeoPoint(50.02, 7.1))
        assertEquals("Umweg über die Grenze", PlanState.NeedTiles(listOf("E5_N45"), broken = true), planner.state)
        assertEquals(setOf("E5_N45"), brokenRouteNotes(context).broken())
    }

    /** Zwei Gebiete, der zweite Download scheitert: Der nächste Tipp lädt nur noch das zweite, in der Rundtour wie im Planer. */
    @Test
    fun afterAFailedDownloadOnlyTheRestIsLoaded() {
        start = GeoPoint(50.01, 6.95)
        server["E5_N50"] = ByteArray(200_000) { 1 }
        val rest = listOf("E5_N50", "E5_N45", "E5_N45")
        val round = RoundTripController(context, scope, planner, routing, { start }, noHint(), { _, _, _ -> })
        round.open()
        round.chooseDirection(RoundDirection.SOUTH)
        round.search()
        repeat(2) {
            round.loadTiles()
            assertEquals("Rundtour, Tipp ${it + 1}", RoundState.NeedTiles(listOf("E5_N45"), broken = true), round.state)
        }
        assertEquals("Rundtour", rest, requests)
        server["E5_N45"] = ByteArray(200_000) { 1 }
        broken = false
        round.loadTiles()
        assertTrue("danach sucht sie gleich: ${planner.state}", planner.state is PlanState.Ready)

        broken = true
        server -= "E5_N45"
        requests.clear()
        plan(goal = GeoPoint(49.9, 6.95))
        repeat(2) { planner.loadTiles((planner.state as PlanState.NeedTiles).tiles) }
        assertEquals("Planer", rest, requests)
    }

    /** Threads, die gerade den Inhalt der Dateien lesen. */
    private fun checking() = Thread.getAllStackTraces().filterValues { stack -> stack.any { "TileCheck" in it.className } }.keys

    /**
     * Zwei Gebiete zu je 2 GB, die Prüfung dauert Sekunden: Sie läuft nie im Haupt-Thread, und „Abbrechen“ beendet sie im
     * Planer und in der Rundtour, sodass die nächste Berechnung gleich beginnt.
     */
    @Test
    fun theCheckRunsInTheBackgroundAndEndsWithTheCalculation() {
        failure = RouteResult.BrokenTiles("checkum error")
        for (name in listOf("E5_N50", "E5_N45")) TileFixture.saveHuge(File(dir, "$name.rd5").apply { delete() })
        // Der Thread selbst, nicht sein Name: Mit Assertions (Gradle) hängt kotlinx.coroutines „ @coroutine#n“ an den Namen.
        var calculating: Thread? = null
        Executors.newSingleThreadExecutor { task -> Thread(task, "rechnet").also { calculating = it } }.asCoroutineDispatcher().use { single ->
            background = single
            val round = RoundTripController(context, scope, planner, routing, { start }, noHint(), { _, _, _ -> })
            fun nextStarts() = runBlocking { planner.calculate { } }
            fun assertEnds(what: String, begin: () -> Unit, cancel: () -> Unit) {
                broken = true
                begin()
                val limit = System.nanoTime() + 10_000_000_000
                while (checking().isEmpty() && System.nanoTime() < limit) Thread.sleep(1)
                assertEquals("$what: liest nur in diesem Thread", setOf(calculating), checking())
                val cancelled = System.nanoTime()
                cancel()
                nextStarts()
                val ms = (System.nanoTime() - cancelled) / 1_000_000
                assertTrue("$what: die nächste Berechnung wartet $ms ms", ms < 1_000)
                assertEquals("$what: Vermerk", emptySet<String>(), brokenRouteNotes(context).broken())
            }
            assertEnds("Route", { plan() }, { planner.stop() })
            broken = false
            plan()
            nextStarts()
            assertTrue("Planer: ${planner.state}", planner.state is PlanState.Ready)
            assertEnds("Andere Strecke", { planner.otherRoute() }, { planner.cancelSearch() })
            assertTrue("die gezeigte Route bleibt: ${planner.state}", planner.state is PlanState.Ready)
            round.open()
            assertEnds("Rundtour", { round.search() }, { round.cancelSearch() })
            assertEquals("Rundtour", RoundState.Choosing, round.state)
        }
    }

    /** Das kaputte Gebiet kommt neu an, während die App noch rechnet: kein Knopf zum Laden, der Text sagt nur, dass es nicht ging. */
    @Test
    fun anAreaReloadedDuringTheCalculationIsNotOffered() {
        broken = false
        plan()
        broken = true
        failure = RouteResult.BrokenTiles("checkum error")
        val tile = File(dir, "E5_N45.rd5")
        fun damage() = tile.writeBytes(TileFixture.withContent { it == 7 })
        meanwhile = { tile.writeBytes(TileFixture.healthy()) }

        damage()
        planner.otherRoute()
        assertEquals("„Andere Strecke“", context.getString(R.string.rtui_other_route_failed), planner.notice)
        assertEquals("„Andere Strecke“: Vermerk", emptySet<String>(), brokenRouteNotes(context).broken())
        damage()
        plan()
        assertEquals("Planer", PlanState.Failed(PlanError.FAILED, "checkum error"), planner.state)
        assertEquals("Planer: Vermerk", emptySet<String>(), brokenRouteNotes(context).broken())
        val round = RoundTripController(context, scope, planner, routing, { start }, noHint(), { _, _, _ -> })
        round.open()
        damage()
        round.search()
        assertEquals("Rundtour", RoundState.Failed(RoundProblem.FAILED), round.state)
        assertEquals("Rundtour: Vermerk", emptySet<String>(), brokenRouteNotes(context).broken())
        assertEquals("die Zeile „Offline-Routen“", DataState.PRESENT, row())
    }

    @Test
    fun theNoteStaysOutOfBackups() {
        plan()
        val inside = context.noBackupFilesDir.walk().filter { it.isFile }.toList()
        assertEquals(1, inside.size)
        assertTrue("$inside", context.filesDir.walk().none { it.isFile && it.name == inside.single().name })
    }
}
