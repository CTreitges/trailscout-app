package de.ctreitges.locuscraft.area.files

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET
import android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED
import android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sun.net.httpserver.HttpServer
import de.ctreitges.locuscraft.area.AreaDownloads
import de.ctreitges.locuscraft.area.AreaNetwork
import de.ctreitges.locuscraft.area.AreaQueueBench
import de.ctreitges.locuscraft.area.BrokenRouteNotes
import de.ctreitges.locuscraft.area.LoadFailure
import de.ctreitges.locuscraft.area.LoadPart
import de.ctreitges.locuscraft.area.LoadPlan
import de.ctreitges.locuscraft.area.LoadPlanFile
import de.ctreitges.locuscraft.area.PartKind
import de.ctreitges.locuscraft.area.QueuePhase
import de.ctreitges.locuscraft.area.StartResult
import de.ctreitges.locuscraft.elevation.DemDownloader
import de.ctreitges.locuscraft.elevation.DemTile
import de.ctreitges.locuscraft.elevation.files.ElevationData
import de.ctreitges.locuscraft.routing.files.DownloadOwner
import de.ctreitges.locuscraft.routing.files.RoutingData
import de.ctreitges.locuscraft.routing.files.TileDownload
import de.ctreitges.locuscraft.routing.files.TileDownloader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPOutputStream

/** Die Schlange über den echten [RoutingData] und [ElevationData], mit echten Downloads von einem lokalen Server. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class AreaQueueTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) // wie MapManager.processScope
    private val pool = Executors.newCachedThreadPool()

    /** Jede Anfrage beim Server in Reihenfolge und wie viele höchstens zugleich liefen. */
    private val requests = CopyOnWriteArrayList<String>()
    private val busy = AtomicInteger()
    private val mostAtOnce = AtomicInteger()

    /** Diese Dateien bleiben auf halbem Weg stehen, bis der Test sie freigibt. */
    private val held = ConcurrentHashMap<String, CountDownLatch>()

    /** Bei diesen Dateien reißt die Verbindung auf halbem Weg ab. */
    private val torn = ConcurrentHashMap.newKeySet<String>()

    private val http = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        executor = pool
        createContext("/") { ex ->
            val name = ex.requestURI.path.removePrefix("/")
            requests += name
            mostAtOnce.accumulateAndGet(busy.incrementAndGet(), ::maxOf)
            val body = if (name in SERVER_HAS) (if (name.startsWith("N")) ELEVATION_FILE else ROUTING_FILE) else null
            runCatching {
                if (body == null) {
                    busy.decrementAndGet()
                    ex.sendResponseHeaders(404, -1)
                } else {
                    ex.sendResponseHeaders(200, body.size.toLong())
                    ex.responseBody.write(body, 0, body.size / 2)
                    ex.responseBody.flush()
                    held[name]?.await(20, TimeUnit.SECONDS)
                    busy.decrementAndGet() // vor dem Rest: Danach kann die App schon das nächste Teil holen
                    if (name !in torn) ex.responseBody.write(body, body.size / 2, body.size - body.size / 2)
                }
            }
            ex.close()
        }
        start()
    }

    private lateinit var elevation: ElevationData
    private lateinit var routing: RoutingData
    private lateinit var notes: BrokenRouteNotes
    private lateinit var queue: AreaDownloads
    private val network = AreaQueueBench.FakeNetwork()
    private val planFile get() = File(tmp.root, LoadPlanFile.FILE_NAME)

    @Before
    fun phone() {
        fun url(name: String) = URI("http://127.0.0.1:${http.address.port}/$name").toURL()
        val dem = tmp.newFolder("dem")
        val segments = tmp.newFolder("segments")
        elevation = ElevationData(context, scope, Dispatchers.IO, dem, { DemDownloader(dem, ::url, { Long.MAX_VALUE }) }, { true }, {})
        routing = RoutingData(context, scope, Dispatchers.IO, segments, { TileDownloader(segments, ::url, { Long.MAX_VALUE }) }, { true })
        notes = BrokenRouteNotes(File(tmp.root, BrokenRouteNotes.FILE_NAME), segments)
        queue = queueWith(network, settleMs = 20)
    }

    private fun queueWith(network: AreaNetwork, settleMs: Long) = AreaDownloads(
        scope, mapOf(PartKind.ELEVATION to ElevationParts(elevation), PartKind.ROUTING to RoutingParts(routing, notes)),
        network, LoadPlanFile(planFile), freeBytes = { Long.MAX_VALUE }, settleMs = settleMs,
    )

    @After
    fun stop() {
        held.values.forEach { it.countDown() }
        scope.cancel()
        http.stop(0)
        pool.shutdownNow()
    }

    private fun hold(name: String) = CountDownLatch(1).also { held[name] = it }

    /** Der Test läuft auf dem Haupt-Thread: Was die App dort einreiht, kommt nur hier dran. */
    private fun waitUntil(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
        while (true) {
            shadowOf(Looper.getMainLooper()).idleFor(10, TimeUnit.MILLISECONDS)
            if (condition()) return
            assertTrue("$what: ${queue.state.value}, Server: $requests", System.nanoTime() < end)
            Thread.sleep(5)
        }
    }

    private fun waitForEnd() = waitUntil("Schlange zu Ende") { !queue.state.value.isRunning && elevation.owner.value == null && routing.owner.value == null }

    private fun halfway(name: String) = waitUntil("$name halb da") {
        listOfNotNull(elevation.progress, routing.progress).any { it.name == name && it.receivedBytes > 0 }
    }

    private fun start(plan: LoadPlan) = assertEquals(StartResult.Started, queue.start(plan))
    private fun files() = (elevation.dir.list()!! + routing.dir.list()!!).toSet()

    @Test
    fun loadsElevationThenRoutesOneFileAtATime() {
        start(LoadPlan(listOf("N50E006", "N50E007"), listOf("E5_N50", "E0_N50"), map = null))
        waitForEnd()
        assertEquals(QueuePhase.IDLE, queue.state.value.phase)
        assertEquals(listOf("N50E006", "N50E007", "E5_N50", "E0_N50"), requests.toList())
        assertEquals("zugleich", 1, mostAtOnce.get())
        assertEquals(setOf("N50E006.hgt", "N50E007.hgt", "E5_N50.rd5", "E0_N50.rd5"), files())
        assertEquals(listOf("N50E006", "N50E007"), elevation.loaded)
        assertEquals(setOf("E5_N50", "E0_N50"), routing.loaded.keys)
        assertFalse("nichts mehr offen", planFile.exists())
    }

    @Test
    fun cancelKeepsTheDoneFileAndLeavesNoHalfOne() {
        hold("E5_N50")
        start(LoadPlan(listOf("N50E006"), listOf("E5_N50", "E0_N50"), map = null))
        halfway("E5_N50")
        queue.cancel()
        assertEquals(QueuePhase.IDLE, queue.state.value.phase)
        waitForEnd()
        assertEquals(setOf("N50E006.hgt"), files())
        assertEquals("der Rest wird nicht mehr geholt", listOf("N50E006", "E5_N50"), requests.toList())
        assertEquals("Laden abgebrochen. Es wurde nichts gespeichert.", routing.message)
        assertFalse(planFile.exists())
    }

    @Test
    fun aDownloadOfThePlannerIsAwaitedAndSurvivesCancel() {
        val rest = hold("E5_N50")
        routing.download("E5_N50", DownloadOwner.PLANNER)
        halfway("E5_N50")
        start(LoadPlan(listOf("N50E006"), listOf("E5_N50"), map = null))
        assertEquals(QueuePhase.WAITS_FOR_OTHER, queue.state.value.phase)
        queue.cancel()
        waitUntil("Schlange weg") { queue.state.value.phase == QueuePhase.IDLE }
        assertEquals("der Planer lädt weiter", DownloadOwner.PLANNER, routing.owner.value)

        start(LoadPlan(listOf("N50E006"), listOf("E5_N50"), map = null))
        assertEquals(listOf("E5_N50"), requests.toList())
        rest.countDown()
        waitForEnd()
        assertEquals("nichts doppelt", listOf("E5_N50", "N50E006"), requests.toList())
        assertEquals(setOf("N50E006.hgt", "E5_N50.rd5"), files())
    }

    /** Der Planer lädt in `onDone` gleich seine nächste Kachel. Drängte die Schlange sich dazwischen, ginge die verloren. */
    @Test
    fun allTilesOfThePlannerComeBeforeTheQueue() {
        val rest = hold("E5_N50")
        routing.download("E5_N50", DownloadOwner.PLANNER) { routing.download("E0_N50", DownloadOwner.PLANNER) }
        start(LoadPlan(listOf("N50E006"), emptyList(), map = null))
        rest.countDown()
        waitForEnd()
        assertEquals(listOf("E5_N50", "E0_N50", "N50E006"), requests.toList())
        assertEquals("zugleich", 1, mostAtOnce.get())
        assertEquals(setOf("N50E006.hgt", "E5_N50.rd5", "E0_N50.rd5"), files())
    }

    /** Auch der Knopf für die andere Datenart: Sonst liefen zwei Downloads nebeneinander. */
    @Test
    fun whileTheQueueLoadsNobodyElseStarts() {
        val rest = hold("N50E006")
        start(LoadPlan(listOf("N50E006"), emptyList(), map = null))
        halfway("N50E006")
        val results = mutableListOf<TileDownload>()
        routing.download("E0_N50", DownloadOwner.PLANNER) { results += it }
        assertEquals(listOf<TileDownload>(TileDownload.Cancelled), results)
        assertEquals("Es lädt gerade schon etwas anderes. Versuche es gleich noch einmal.", routing.message)
        rest.countDown()
        waitForEnd()
        assertEquals(listOf("N50E006"), requests.toList())

        routing.download("E0_N50", DownloadOwner.PLANNER) { results += it }
        waitForEnd()
        assertTrue("danach wieder frei: $results", results.last() is TileDownload.Done)
    }

    @Test
    fun whatTheServerDoesNotHaveIsNamedAndTheRestLoads() {
        start(LoadPlan(listOf("N10E010", "N50E006"), listOf("W30_N30", "E5_N50"), map = null))
        waitForEnd()
        assertEquals(setOf("N10E010", "W30_N30"), queue.unavailable.value)
        assertEquals(setOf("N50E006.hgt", "E5_N50.rd5"), files())
        assertEquals(QueuePhase.IDLE, queue.state.value.phase)
    }

    @Test
    fun aTornConnectionStopsTheQueueUntilTheNextTap() {
        torn += "E5_N50"
        start(LoadPlan(listOf("N50E006"), listOf("E5_N50", "E0_N50"), map = null))
        waitForEnd()
        assertEquals(LoadFailure.Interrupted, queue.state.value.failure)
        assertEquals(LoadPart(PartKind.ROUTING, "E5_N50"), queue.state.value.part)
        assertEquals(setOf("N50E006.hgt"), files())
        waitUntil("eine Weile später") { true }
        assertEquals("nichts wiederholt sich", listOf("N50E006", "E5_N50"), requests.toList())

        torn.clear()
        assertEquals(StartResult.Started, queue.again())
        waitForEnd()
        assertEquals("nur der Rest", listOf("N50E006", "E5_N50", "E5_N50", "E0_N50"), requests.toList())
        assertEquals(setOf("N50E006.hgt", "E5_N50.rd5", "E0_N50.rd5"), files())
    }

    @Test
    fun aBrokenFileIsLoadedAgainAGoodOneIsSkipped() {
        val broken = File(routing.dir, "E5_N50.rd5").apply { writeText("kaputt") }
        File(routing.dir, "E0_N50.rd5").writeText("gut")
        DemTile.file(elevation.dir, "N50E006").writeText("zu kurz")
        notes.report(notes.stamps(listOf("E5_N50")))
        start(LoadPlan(listOf("N50E006"), listOf("E5_N50", "E0_N50"), map = null))
        waitForEnd()
        assertEquals(listOf("N50E006", "E5_N50"), requests.toList())
        assertEquals(ROUTING_FILE.size.toLong(), broken.length())
        assertEquals("der Vermerk ist weg", emptySet<String>(), notes.broken())
        assertEquals(StartResult.NothingToDo, queue.start(LoadPlan(listOf("N50E006"), listOf("E5_N50", "E0_N50"), map = null)))
    }

    /** Gelingt eine Route durch das Gebiet, ist es für die Schlange heil wie für das Blatt: nichts wird unnötig geladen. */
    @Test
    fun anAreaThatWorksAgainIsNotLoadedOnceMore() {
        for (name in listOf("E0_N50", "E5_N50")) File(routing.dir, "$name.rd5").writeText("kaputt")
        notes.report(notes.stamps(listOf("E0_N50", "E5_N50")))
        torn += "E5_N50"
        start(LoadPlan(emptyList(), listOf("E0_N50", "E5_N50"), null))
        waitForEnd()
        assertEquals("das zweite ist gescheitert und noch kaputt", setOf("E5_N50"), notes.broken())
        notes.worked(setOf("E5_N50"))
        assertEquals(StartResult.NothingToDo, queue.start(LoadPlan(emptyList(), listOf("E0_N50", "E5_N50"), null)))
        waitForEnd()
        assertEquals(listOf("E0_N50", "E5_N50"), requests.toList())
    }

    /** Ein Vermerk über zwei Gebiete: Ist das erste neu geladen, ist das zweite immer noch kaputt. */
    @Test
    fun bothBrokenFilesOfOneNoteAreLoadedAgain() {
        for (name in listOf("E0_N50", "E5_N50")) File(routing.dir, "$name.rd5").writeText("kaputt")
        notes.report(notes.stamps(listOf("E0_N50", "E5_N50")))
        start(LoadPlan(emptyList(), listOf("E0_N50", "E5_N50"), null))
        waitForEnd()
        assertEquals(listOf("E0_N50", "E5_N50"), requests.toList())
        assertArrayEquals(ROUTING_FILE, File(routing.dir, "E5_N50.rd5").readBytes())
    }

    // --- Android sperrt der App das Netz: Bildschirm aus oder andere App vorn ---

    /**
     * Das WLAN aus Sicht des echten [NetworkWatch]. Wie Android: Wer sich anmeldet, hört gleich Netz, Eigenschaften und
     * Sperre. Gesperrt heißt: `activeNetwork` ist null, das WLAN selbst bleibt gemeldet.
     */
    private inner class BlockablePhone {
        private val manager = context.getSystemService(ConnectivityManager::class.java)
        private val network = manager.activeNetwork!!
        private val wifi = ShadowNetworkCapabilities.newInstance().also { caps ->
            listOf(NET_CAPABILITY_INTERNET, NET_CAPABILITY_VALIDATED, NET_CAPABILITY_NOT_METERED).forEach { shadowOf(caps).addCapability(it) }
        }
        private val told = Collections.newSetFromMap(IdentityHashMap<ConnectivityManager.NetworkCallback, Boolean>())
        private var reported = false

        /** So oft hat sich die Schlange angemeldet. */
        val listened get() = told.size
        val listening get() = shadowOf(manager).networkCallbacks.size

        init {
            shadowOf(manager).setNetworkCapabilities(network, wifi)
            shadowOf(manager).setNetworkCallbacksEnabled(false) // Robolectric meldete beim Sperren „Netz verloren“, Android nicht
        }

        /** [tell] = false: Der Rückruf erfährt nichts von der Sperre, nur `activeNetwork` sagt es. */
        fun block(on: Boolean, tell: Boolean = true) {
            shadowOf(manager).setDefaultNetworkActive(!on)
            if (!tell) return
            reported = on
            shadowOf(manager).networkCallbacks.toList().forEach { it.onBlockedStatusChanged(network, on) }
        }

        /** Lässt die App zwei Sekunden machen und meldet Android dabei jeden neuen Rückruf an. */
        fun run() = repeat(200) {
            shadowOf(Looper.getMainLooper()).idleFor(10, TimeUnit.MILLISECONDS)
            shadowOf(manager).networkCallbacks.toList().filter { told.add(it) }.forEach {
                it.onAvailable(network)
                it.onCapabilitiesChanged(network, wifi)
                it.onBlockedStatusChanged(network, reported)
            }
            Thread.sleep(1)
        }
    }

    /** Lädt N50E006 bis zur Hälfte, dann sperrt Android das Netz, und die Verbindung reißt ab. */
    private fun blockHalfway(anyway: Boolean, tell: Boolean): BlockablePhone {
        val phone = BlockablePhone()
        queue = queueWith(NetworkWatch(context), settleMs = 1_000)
        val half = hold("N50E006")
        torn += "N50E006"
        assertEquals(StartResult.Started, queue.start(LoadPlan(listOf("N50E006"), emptyList(), map = null), anyway))
        phone.run()
        halfway("N50E006")
        phone.block(true, tell)
        held.clear()
        half.countDown()
        repeat(3) { phone.run() }
        assertEquals("ein Ladeversuch", listOf("N50E006"), requests.toList())
        assertEquals("eine Anmeldung bei Android", 1, phone.listened)
        return phone
    }

    private fun aBlockIsWaitedFor(anyway: Boolean) {
        val phone = blockHalfway(anyway, tell = true)
        assertTrue("wartet: ${queue.state.value}", queue.state.value.isRunning && queue.state.value.phase != QueuePhase.LOADING)
        assertEquals("keine halbe Datei", emptySet<String>(), files())
        torn.clear()
        phone.block(false)
        waitForEnd()
        assertEquals("nach der Sperre ohne Tipp fertig", setOf("N50E006.hgt"), files())
        assertEquals(listOf("N50E006", "N50E006"), requests.toList())
        assertEquals("abgemeldet", 0, phone.listening)
    }

    @Test
    fun aBlockIsWaitedForInTheWifi() = aBlockIsWaitedFor(anyway = false)

    @Test
    fun aBlockIsWaitedForWithLoadAnyway() = aBlockIsWaitedFor(anyway = true)

    /** Erfährt der Rückruf nichts von der Sperre, hält die Schlange nach dem Abriss an, statt es immer neu zu versuchen. */
    @Test
    fun anUnreportedBlockStopsTheQueue() {
        val phone = blockHalfway(anyway = true, tell = false)
        assertEquals(QueuePhase.STOPPED, queue.state.value.phase)
        assertEquals(LoadFailure.Interrupted, queue.state.value.failure)
        assertEquals("abgemeldet", 0, phone.listening)
    }

    /** Die Schlange der App findet nach einem Neustart ihren Plan im Ordner ohne Sicherung und lädt nichts von selbst. */
    @Test
    fun theAppsQueueReadsItsPlanAndWaitsForATap() {
        File(context.noBackupFilesDir, "area-plan.txt").apply { parentFile!!.mkdirs() }.writeText("ROUTING W30_N30 wifi\nELEVATION N10E010 any")
        val app = AreaQueue.create(context)
        shadowOf(Looper.getMainLooper()).idle()
        val state = app.state.value
        assertEquals(QueuePhase.STOPPED, state.phase)
        assertEquals(listOf(LoadPart(PartKind.ELEVATION, "N10E010"), LoadPart(PartKind.ROUTING, "W30_N30")), state.open)
        assertEquals(setOf(LoadPart(PartKind.ELEVATION, "N10E010")), state.anyNetwork)
        assertEquals("Karten lädt noch der Browser", false, app.canLoadMaps)
        assertEquals(null, RoutingData.get(context).progress)
        assertEquals(null, ElevationData.get(context).progress)
    }

    private companion object {
        val SERVER_HAS = setOf("N50E006", "N50E007", "E5_N50", "E0_N50")
        val ROUTING_FILE = ByteArray(300_000) { it.toByte() }
        val ELEVATION_FILE: ByteArray by lazy {
            ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(ByteArray(DemTile.HGT_BYTES.toInt())) } }.toByteArray()
        }
    }
}
