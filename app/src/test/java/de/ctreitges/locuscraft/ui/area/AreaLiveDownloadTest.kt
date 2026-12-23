package de.ctreitges.locuscraft.ui.area

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sun.net.httpserver.HttpServer
import de.ctreitges.locuscraft.area.AreaDownloads
import de.ctreitges.locuscraft.area.AreaQueueBench
import de.ctreitges.locuscraft.area.AreaRegion
import de.ctreitges.locuscraft.area.LoadPlan
import de.ctreitges.locuscraft.area.LoadPlanFile
import de.ctreitges.locuscraft.area.PartKind
import de.ctreitges.locuscraft.area.files.ElevationParts
import de.ctreitges.locuscraft.area.files.RoutingParts
import de.ctreitges.locuscraft.elevation.DemDownloader
import de.ctreitges.locuscraft.elevation.DemTile
import de.ctreitges.locuscraft.elevation.files.ElevationData
import de.ctreitges.locuscraft.map.MapManager
import de.ctreitges.locuscraft.routing.files.DownloadOwner
import de.ctreitges.locuscraft.routing.files.RoutingData
import de.ctreitges.locuscraft.routing.files.TileDownloader
import de.ctreitges.locuscraft.ui.brokenRouteNotes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream

/**
 * Was das Blatt nacheinander sagt, während Planer, Einstellungen oder die Schlange laden: echte Downloads von einem lokalen
 * Server, echter Vermerk „kaputt“ und die Quelle, die auch die App nimmt ([AreaSource.of]).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
class AreaLiveDownloadTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val tmp = TemporaryFolder()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) // wie MapManager.processScope
    private val pool = Executors.newCachedThreadPool()

    /** Diese Dateien bleiben auf halbem Weg stehen, bis der Test sie freigibt. */
    private val held = ConcurrentHashMap<String, CountDownLatch>()

    /** Bei diesen Dateien reißt die Verbindung auf halbem Weg ab. */
    private val torn = ConcurrentHashMap.newKeySet<String>()

    private val http = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        executor = pool
        createContext("/") { ex ->
            val name = ex.requestURI.path.removePrefix("/")
            val body = if (name.startsWith("N")) ELEVATION_FILE else ROUTING_FILE
            runCatching {
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.write(body, 0, body.size / 2)
                ex.responseBody.flush()
                held[name]?.await(20, TimeUnit.SECONDS)
                if (name !in torn) ex.responseBody.write(body, body.size / 2, body.size - body.size / 2)
            }
            ex.close()
        }
        start()
    }

    private fun url(name: String) = URI("http://127.0.0.1:${http.address.port}/$name").toURL()
    private val maps by lazy { MapManager(app, scope, onShowMap = {}) {} }
    private lateinit var elevation: ElevationData
    private lateinit var routing: RoutingData
    private lateinit var queue: AreaDownloads
    private val texts by lazy { AreaTexts(app.resources) }

    @Before
    fun phone() {
        val dem = ElevationData.dir(app).apply { mkdirs() }
        elevation = ElevationData(app, scope, dir = dem, newDownloader = { DemDownloader(dem, ::url, { Long.MAX_VALUE }) }, online = { true }, onChanged = {})
        routing = RoutingData(app, scope, newDownloader = { TileDownloader(routing.dir, ::url, { Long.MAX_VALUE }) }, online = { true })
        queue = newQueue()
    }

    private fun newQueue() = AreaDownloads(
        scope, mapOf(PartKind.ELEVATION to ElevationParts(elevation), PartKind.ROUTING to RoutingParts(routing, brokenRouteNotes(app))),
        AreaQueueBench.FakeNetwork(), LoadPlanFile(File(tmp.root, LoadPlanFile.FILE_NAME)), freeBytes = { Long.MAX_VALUE }, settleMs = 20,
    )

    @After
    fun stop() {
        held.values.forEach { it.countDown() }
        scope.cancel()
        http.stop(0)
        pool.shutdownNow()
    }

    private fun hold(name: String) = CountDownLatch(1).also { held[name] = it }
    private fun tile(name: String) = File(routing.dir, "$name.rd5")
    private fun elevationThere(vararg names: String) = names.forEach { name ->
        RandomAccessFile(DemTile.file(elevation.dir, name), "rw").use { it.setLength(DemTile.HGT_BYTES) }
    }

    /** Was die Zeile nacheinander zeigte: Text und Knopf. Zahlen beim Laden stehen als „n“, sonst hinge es vom Tempo ab. */
    private val seen = mutableListOf<String>()
    private var footer = ""

    /** Öffnet das Blatt für [region] und schreibt mit, was die Zeile [kind] sagt. */
    private fun open(region: AreaRegion, kind: PartKind) {
        val source = AreaSource.of(app, maps, routing, elevation, queue)
        rule.setContent {
            val view = source.viewOf(region)
            SideEffect {
                if (view == null) return@SideEffect
                val row = texts.row(view.rows.single { it.kind == kind })
                val line = row.status.replace(Regex("^[0-9,]+ (MB|von).*"), "lädt n") + " | " + row.button
                if (seen.lastOrNull() != line) seen += line
                footer = when (val foot = view.footer) {
                    is AreaFooter.Done -> texts.closing(foot.closing, view.rows.first().button)
                    is AreaFooter.LoadAll -> texts.loadAll(foot)
                    is AreaFooter.Cancel -> "Abbrechen"
                    AreaFooter.None -> ""
                }
            }
        }
        until("gelesen") { seen.isNotEmpty() }
    }

    private fun until(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
        while (true) {
            shadowOf(Looper.getMainLooper()).idleFor(5, TimeUnit.MILLISECONDS)
            rule.waitForIdle()
            if (condition()) return
            assertTrue("$what: ${queue.state.value}, gesehen: $seen", System.nanoTime() < end)
            Thread.sleep(5)
        }
    }

    /** Alles zu Ende geladen und danach noch in Ruhe gelesen. */
    private fun awaitEnd() {
        until("zu Ende") { !queue.state.value.isRunning && routing.owner.value == null && elevation.owner.value == null }
        val end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(400)
        until("Ruhe") { System.nanoTime() > end }
    }

    private fun halfway(name: String) = until("$name halb da") {
        listOfNotNull(elevation.progress, routing.progress).any { it.name == name && it.receivedBytes > 0 } && seen.last().startsWith("lädt")
    }

    private fun assertFromLoadingToHere() {
        val loading = seen.indexOfFirst { it.startsWith("lädt") }
        assertEquals("$seen", listOf("lädt n | null", "Ist da | null"), seen.drop(loading))
    }

    // --- Punkt 1: ein anderer lädt ---

    @Test
    fun aTileOfThePlannerGoesFromLoadingStraightToHere() {
        elevationThere("N50E006")
        val rest = hold("E5_N50")
        open(AreaRegion.around(50.4, 6.5), PartKind.ROUTING)
        assertEquals(listOf("Fehlt · etwa 183 MB | Laden"), seen)
        rule.runOnIdle { routing.download("E5_N50", DownloadOwner.PLANNER) }
        halfway("E5_N50")
        rest.countDown()
        awaitEnd()
        assertFromLoadingToHere()
    }

    /** Der Planer lädt gleich seine nächste Kachel: Auch dann springt die erste nicht zurück. */
    @Test
    fun theNextTileOfThePlannerDoesNotResetTheFirst() {
        val rest = hold("E5_N50")
        val next = hold("E0_N50")
        open(AreaRegion.around(50.4, 6.5), PartKind.ROUTING)
        rule.runOnIdle { routing.download("E5_N50", DownloadOwner.PLANNER) { routing.download("E0_N50", DownloadOwner.PLANNER) } }
        halfway("E5_N50")
        rest.countDown()
        until("die nächste") { routing.progress?.name == "E0_N50" && seen.last().startsWith("Ist da") }
        next.countDown()
        awaitEnd()
        assertFromLoadingToHere()
    }

    @Test
    fun elevationFromTheSettingsGoesFromLoadingStraightToHere() {
        val rest = hold("N50E006")
        open(AreaRegion.around(50.4, 6.5), PartKind.ELEVATION)
        rule.runOnIdle { elevation.download("N50E006", DownloadOwner.SETTINGS) }
        halfway("N50E006")
        rest.countDown()
        awaitEnd()
        assertFromLoadingToHere()
    }

    /** Die eigene Schlange: am Ende eines Teils nicht noch einmal „Verbindung wird aufgebaut“. */
    @Test
    fun aPartOfTheQueueGoesFromLoadingStraightToHere() {
        val rest = hold("E5_N50")
        open(AreaRegion.around(50.4, 6.5), PartKind.ROUTING)
        rule.runOnIdle { queue.start(LoadPlan(emptyList(), listOf("E5_N50"), null)) }
        halfway("E5_N50")
        rest.countDown()
        awaitEnd()
        assertFromLoadingToHere()
    }

    /** Kommt die Datei nicht an, sagt die Zeile das: Der alte Stand wird nicht festgehalten. */
    @Test
    fun aFailedTileOfThePlannerIsMissingAgain() {
        torn += "E5_N50"
        val rest = hold("E5_N50")
        open(AreaRegion.around(50.4, 6.5), PartKind.ROUTING)
        rule.runOnIdle { routing.download("E5_N50", DownloadOwner.PLANNER) }
        halfway("E5_N50")
        rest.countDown()
        awaitEnd()
        assertEquals("Fehlt · etwa 183 MB | Laden", seen.last())
    }

    // --- Punkt 2: ein Vermerk über zwei Gebiete ---

    private val border = AreaRegion.around(50.4, 5.0)

    /** Zwei kaputte Gebiete, ein Vermerk; das Blatt ist offen. */
    private fun openWithTwoBrokenTiles() {
        elevationThere("N50E004", "N50E005")
        assertEquals(listOf("E0_N50", "E5_N50"), border.routing)
        border.routing.forEach { tile(it).writeText("kaputt") }
        brokenRouteNotes(app).run { report(stamps(border.routing)) }
        open(border, PartKind.ROUTING)
        assertEquals("Datei ist kaputt · etwa 263 MB | Neu laden", seen.last())
    }

    private fun assertOnlyTheSecondIsStillBroken() {
        assertEquals("das erste ist neu", ROUTING_FILE.size.toLong(), tile("E0_N50").length())
        assertEquals("das zweite ist das alte", "kaputt", tile("E5_N50").readText())
        assertTrue("$seen", seen.none { it.startsWith("Ist da") })
    }

    @Test
    fun theSecondBrokenFileFailsAndTheSheetOffersOnceMore() {
        torn += "E5_N50"
        openWithTwoBrokenTiles()
        rule.runOnIdle { queue.start(LoadPlan(emptyList(), border.routing, null)) }
        awaitEnd()
        assertOnlyTheSecondIsStillBroken()
        assertEquals("Nicht geladen | Noch einmal", seen.last())

        torn.clear()
        rule.runOnIdle { queue.again() }
        awaitEnd()
        assertEquals("Ist da | null", seen.last())
        assertEquals(ROUTING_FILE.size.toLong(), tile("E5_N50").length())
    }

    @Test
    fun theSecondBrokenFileIsCancelledAndStaysBroken() {
        val rest = hold("E5_N50")
        openWithTwoBrokenTiles()
        rule.runOnIdle { queue.start(LoadPlan(emptyList(), border.routing, null)) }
        halfway("E5_N50")
        rule.runOnIdle { queue.cancel() }
        rest.countDown()
        awaitEnd()
        assertOnlyTheSecondIsStillBroken()
        assertEquals("Datei ist kaputt · etwa 183 MB | Neu laden", seen.last())
        assertTrue(footer, footer.startsWith("Alles laden") || footer.startsWith("Offline-Routen laden"))
    }

    /** Auch der Planer lädt beide nacheinander; scheitert das zweite, weiß es das Blatt. */
    @Test
    fun theSecondBrokenFileFailsInThePlanner() {
        torn += "E5_N50"
        openWithTwoBrokenTiles()
        rule.runOnIdle { routing.download("E0_N50", DownloadOwner.PLANNER) { routing.download("E5_N50", DownloadOwner.PLANNER) } }
        awaitEnd()
        assertOnlyTheSecondIsStillBroken()
        assertEquals("Datei ist kaputt · etwa 183 MB | Neu laden", seen.last())
    }

    /** Neustart zwischen beiden Gebieten: Blatt und Schlange fangen leer an und wissen es trotzdem. */
    @Test
    fun afterARestartTheSecondIsStillBrokenAndLoadsAgain() {
        elevationThere("N50E004", "N50E005")
        border.routing.forEach { tile(it).writeText("kaputt") }
        brokenRouteNotes(app).run { report(stamps(border.routing)) }
        torn += "E5_N50"
        queue.start(LoadPlan(emptyList(), border.routing, null))
        awaitEnd()

        queue = newQueue()
        open(border, PartKind.ROUTING)
        assertEquals("Datei ist kaputt · etwa 183 MB | Neu laden", seen.last())
        torn.clear()
        rule.runOnIdle { queue.again() }
        awaitEnd()
        assertEquals("Ist da | null", seen.last())
        assertEquals(ROUTING_FILE.size.toLong(), tile("E5_N50").length())
    }

    private companion object {
        val ROUTING_FILE = ByteArray(300_000) { it.toByte() }
        val ELEVATION_FILE: ByteArray by lazy {
            ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(ByteArray(DemTile.HGT_BYTES.toInt())) } }.toByteArray()
        }
    }
}
