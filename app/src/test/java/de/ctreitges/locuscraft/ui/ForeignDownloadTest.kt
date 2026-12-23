package de.ctreitges.locuscraft.ui

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sun.net.httpserver.HttpServer
import de.ctreitges.locuscraft.planner.PlanState
import de.ctreitges.locuscraft.planner.RoundResult
import de.ctreitges.locuscraft.routing.RouteResult
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.routing.files.TileDownloader
import de.ctreitges.locuscraft.track.GeoPoint
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Ein Download aus den Einstellungen übersteht Rundtour und Planer; was sie selbst laden, endet mit ihnen. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ForeignDownloadTest {
    private val half = ByteArray(150_000) { 1 }
    private val rest = CountDownLatch(1)
    private val pool = Executors.newCachedThreadPool()

    /** Schickt die halbe Datei und wartet dann auf [rest]. */
    private val http = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        executor = pool
        createContext("/") { ex ->
            ex.sendResponseHeaders(200, 2L * half.size)
            runCatching {
                ex.responseBody.write(half)
                ex.responseBody.flush()
                rest.await(20, TimeUnit.SECONDS)
                ex.responseBody.write(half)
            }
            ex.close()
        }
        start()
    }
    private val a = GeoPoint(50.34, 6.95)
    private val b = GeoPoint(50.35, 6.95)

    @After
    fun stop() {
        rest.countDown()
        http.stop(0)
        pool.shutdownNow()
    }

    private fun bench(vararg loaded: String) = WorkBench(
        tileDir = WorkBench.tileDir(*loaded),
        downloader = { dir -> TileDownloader(dir, urlFor = { URI("http://127.0.0.1:${http.address.port}/$it.rd5").toURL() }) },
        io = Dispatchers.IO,
    )

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!condition()) {
            assertTrue(what, System.nanoTime() < end)
            Thread.sleep(10)
        }
    }

    private fun WorkBench.waitForBytes() = waitUntil("erste Daten") { (routing.progress?.receivedBytes ?: 0) > 0 }

    private fun WorkBench.assertFinishes() {
        assertNotNull("läuft weiter", routing.progress)
        rest.countDown()
        waitUntil("Download zu Ende") { routing.progress == null && routing.message != null }
        assertEquals("ganz geladen: ${routing.message}", 2L * half.size, routing.loaded[OTHER])
    }

    private fun WorkBench.assertCancelled(name: String) {
        waitUntil("abgebrochen") { routing.progress == null && routing.message != null }
        assertTrue(routing.message, routing.message.orEmpty().contains("abgebrochen"))
        assertFalse(name in routing.loaded)
    }

    /** Rundtour, der Routing-Daten fehlen; der Download aus den Einstellungen läuft schon. */
    private fun roundBesideForeignDownload() = bench("E5_N50").apply {
        needTiles()
        routing.download(OTHER)
        waitForBytes()
    }

    private fun WorkBench.needTiles() {
        calculator.rounds += RoundResult.Failed(RouteResult.MissingTiles(listOf(OTHER)))
        round.open()
        round.search()
        finish()
        assertTrue("${round.state}", round.state is RoundState.NeedTiles)
    }

    @Test
    fun endingTheRoundLeavesADownloadFromTheSettingsAlone() {
        val bench = roundBesideForeignDownload()
        bench.round.close()
        bench.assertFinishes()
    }

    @Test
    fun changingTheLengthLeavesADownloadFromTheSettingsAlone() {
        val bench = roundBesideForeignDownload()
        bench.round.chooseLength(5_000)
        assertEquals(RoundState.Choosing, bench.round.state)
        bench.assertFinishes()
    }

    @Test
    fun navigatingFromThePlannerLeavesADownloadFromTheSettingsAlone() {
        val bench = bench("E5_N50")
        bench.planner.load(listOf(a, b), RoutingProfile.HIKING)
        bench.finish()
        bench.routing.download(OTHER)
        bench.waitForBytes()
        bench.startNavigation()
        assertTrue(bench.planner.suspended)
        bench.assertFinishes()
    }

    @Test
    fun theRoundStillEndsItsOwnDownload() {
        for (leave in listOf<(RoundTripController) -> Unit>({ it.close() }, { it.chooseLength(5_000) })) {
            val bench = bench("E5_N50")
            bench.needTiles()
            bench.round.loadTiles()
            bench.waitForBytes()
            leave(bench.round)
            bench.assertCancelled(OTHER)
        }
    }

    @Test
    fun thePlannerStillEndsItsOwnDownload() {
        val bench = bench()
        bench.planner.load(listOf(a, b), RoutingProfile.HIKING)
        bench.finish()
        assertTrue("${bench.planner.state}", bench.planner.state is PlanState.NeedTiles)
        bench.planner.loadTiles(listOf("E5_N50"))
        bench.waitForBytes()
        bench.startNavigation()
        bench.assertCancelled("E5_N50")
    }

    /** Solange „Daten für diese Gegend“ lädt, sagen Planer und Rundtour das; danach laden sie nur nach einem neuen Tipp. */
    @Test
    fun whileTheAreaQueueLoadsPlannerAndRoundStartNothing() {
        val planning = bench().apply {
            planner.load(listOf(a, b), RoutingProfile.HIKING)
            finish()
        }
        val round = bench("E5_N50").apply { needTiles() }
        for ((bench, load) in listOf(planning to { planning.planner.loadTiles(listOf("E5_N50")) }, round to { round.round.loadTiles() })) {
            bench.routing.reserved = true
            load()
            assertEquals("Es lädt gerade schon etwas anderes. Versuche es gleich noch einmal.", bench.routing.message)
            assertNull(bench.routing.progress)
            bench.routing.reserved = false
            bench.finish()
            assertNull("nichts startet von selbst", bench.routing.progress)
            load()
            bench.waitForBytes()
        }
        assertTrue("${planning.planner.state}", planning.planner.state is PlanState.NeedTiles)
        assertTrue("${round.round.state}", round.round.state is RoundState.NeedTiles)
    }

    /** „Abbrechen“ neben dem sichtbaren Fortschritt ist kein Beenden: Der Nutzer meint genau diesen Download. */
    @Test
    fun theCancelButtonStopsTheDownloadItStandsNextTo() {
        val bench = roundBesideForeignDownload()
        bench.round.actions().onCancelLoad()
        bench.assertCancelled(OTHER)
    }

    private companion object {
        const val OTHER = "E0_N50"
    }
}
