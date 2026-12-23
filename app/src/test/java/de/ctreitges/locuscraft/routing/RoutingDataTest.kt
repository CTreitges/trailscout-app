package de.ctreitges.locuscraft.routing

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sun.net.httpserver.HttpServer
import de.ctreitges.locuscraft.routing.files.RoutingData
import de.ctreitges.locuscraft.routing.files.TileDownload
import de.ctreitges.locuscraft.routing.files.TileDownloader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.URI
import java.nio.file.Files

/** Verwaltung „Offline-Routen“: Laden, Löschen und Meldungen für den Nutzer (lokaler Testserver statt brouter.de). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class RoutingDataTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val body = ByteArray(300_000) { it.toByte() }

    // Quelle: JDK com.sun.net.httpserver.HttpServer (createContext, sendResponseHeaders mit fester Länge).
    private val http = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { ex ->
            if (ex.requestURI.path.endsWith("E5_N50.rd5")) {
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            } else {
                ex.sendResponseHeaders(404, -1)
                ex.close()
            }
        }
        start()
    }

    @After
    fun stop() = http.stop(0)

    private fun manager(dir: File) = RoutingData(
        context,
        scope = CoroutineScope(Dispatchers.Unconfined),
        io = Dispatchers.Unconfined,
        dir = dir,
        newDownloader = { TileDownloader(dir, urlFor = { URI("http://127.0.0.1:${http.address.port}/$it.rd5").toURL() }) },
    )

    @Test
    fun downloadAddsTileAndReports() {
        val dir = tmp.newFolder("seg")
        val data = manager(dir).apply { load() }
        assertEquals(emptyMap<String, Long>(), data.loaded)
        data.download("E5_N50")
        assertEquals(mapOf("E5_N50" to 300_000L), data.loaded)
        assertNull(data.progress)
        assertEquals("Offline-Routen „Nordwesten: Eifel, Köln, Frankfurt, Hamburg“ geladen (300 KB).", data.message)
    }

    /** Planer (M2a Teil 3): Ergebnis je Download für das Laden mehrerer Kacheln; alte Meldung lässt sich vergessen. */
    @Test
    fun downloadReportsResultAndMessageCanBeCleared() {
        val dir = tmp.newFolder("seg")
        val data = manager(dir).apply { load() }
        val results = mutableListOf<TileDownload>()
        data.download("E5_N50") { results += it }
        data.download("W30_N30") { results += it }
        assertEquals(2, results.size)
        assertEquals(300_000L, (results[0] as TileDownload.Done).bytes)
        assertEquals(TileDownload.NotAvailable, results[1])
        data.clearMessage()
        assertNull(data.message)
    }

    @Test
    fun deleteRemovesTileAndReports() {
        val dir = tmp.newFolder("seg")
        val data = manager(dir).apply { load() }
        data.download("E5_N50")
        data.delete("E5_N50")
        assertEquals(emptyMap<String, Long>(), data.loaded)
        assertEquals(emptyList<String>(), dir.list()!!.toList())
        assertEquals("Offline-Routen „Nordwesten: Eifel, Köln, Frankfurt, Hamburg“ gelöscht (300 KB frei).", data.message)
    }

    @Test
    fun missingAreaIsReported() {
        val data = manager(tmp.newFolder("seg"))
        data.download("W30_N30")
        assertEquals(emptyMap<String, Long>(), data.loaded)
        assertEquals("Für dieses Gebiet gibt es keine Offline-Routen.", data.message)
    }

    /** Voller Speicher mitten im Laden: vorher stand da „Die Verbindung ist abgerissen“, und noch einmal laden half nie. */
    @Test
    fun fullStorageIsReportedAsStorage() {
        assumeTrue(File("/dev/full").exists()) // meldet bei jedem Schreiben „kein Platz mehr“
        val dir = tmp.newFolder("seg")
        Files.createSymbolicLink(File(dir, "E5_N50.rd5.part").toPath(), File("/dev/full").toPath())
        val data = manager(dir)
        data.download("E5_N50")
        assertEquals(
            "Die Offline-Routen ließen sich nicht speichern. Prüfe, ob auf dem Handy Platz ist, und lade sie noch einmal.",
            data.message,
        )
        assertEquals(emptyMap<String, Long>(), data.loaded)
        assertEquals("halbe Datei weg", emptyList<String>(), dir.list()!!.toList())
    }

    @Test
    fun unexpectedErrorIsReportedNotCrash() { // Review PR #14: RuntimeException aus dem Netz-Stack beendete die App
        val dir = tmp.newFolder("seg")
        val data = RoutingData(
            context,
            scope = CoroutineScope(Dispatchers.Unconfined),
            io = Dispatchers.Unconfined,
            dir = dir,
            newDownloader = { TileDownloader(dir, urlFor = { error("kaputt") }) },
        )
        data.download("E5_N50")
        assertNull(data.progress)
        assertEquals("Der Server hat unerwartet geantwortet. Es wurde nichts gespeichert. Versuche es später noch einmal.", data.message)
    }

    /** Downloader gegen einen Port, an dem niemand lauscht: Verbindung kommt nicht zustande. */
    private fun unreachable(dir: File, online: (() -> Boolean)?): RoutingData {
        val port = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
        val downloader = { TileDownloader(dir, urlFor = { URI("http://127.0.0.1:$port/$it.rd5").toURL() }) }
        val scope = CoroutineScope(Dispatchers.Unconfined)
        return if (online == null) {
            RoutingData(context, scope, Dispatchers.Unconfined, dir, downloader)
        } else {
            RoutingData(context, scope, Dispatchers.Unconfined, dir, downloader, online)
        }
    }

    private val noInternet = "Keine Internetverbindung. Schalte WLAN oder mobile Daten ein und lade noch einmal."
    private val serverDown = "Der Server für die Offline-Routen antwortet gerade nicht. Es wurde nichts gespeichert. Versuche es später noch einmal."

    @Test
    fun unreachableServerWithWorkingNetworkIsNotNoInternet() { // TS-INTERNET
        val data = unreachable(tmp.newFolder("seg"), online = { true })
        data.download("E5_N50")
        assertEquals(serverDown, data.message)
    }

    @Test
    fun withoutNetworkItSaysNoInternet() { // TS-INTERNET
        val data = unreachable(tmp.newFolder("seg"), online = { false })
        data.download("E5_N50")
        assertEquals(noInternet, data.message)
    }

    @Test
    fun byDefaultTheDevicesNetworkStateDecides() { // TS-INTERNET: Standard fragt das Gerät (ConnectivityManager)
        // Context7: Robolectric ShadowConnectivityManager.setNetworkCapabilities, ShadowNetworkCapabilities.addCapability
        val cm = context.getSystemService(ConnectivityManager::class.java)
        fun network(vararg capabilities: Int) = shadowOf(cm).setNetworkCapabilities(
            cm.activeNetwork,
            ShadowNetworkCapabilities.newInstance().also { caps -> capabilities.forEach { shadowOf(caps).addCapability(it) } },
        )
        val data = unreachable(tmp.newFolder("seg"), online = null)
        network(NetworkCapabilities.NET_CAPABILITY_INTERNET, NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        data.download("E5_N50")
        assertEquals(serverDown, data.message)
        network(NetworkCapabilities.NET_CAPABILITY_INTERNET) // z. B. WLAN mit Anmeldeseite: nicht geprüft
        data.download("E5_N50")
        assertEquals(noInternet, data.message)
    }

    @Test
    fun loadRemovesLeftoversOfAbortedDownloads() {
        val dir = tmp.newFolder("seg")
        File(dir, "E5_N50.rd5.part").writeText("halb")
        File(dir, "E5_N45.rd5").writeText("ganz")
        val data = manager(dir).apply { load() }
        assertEquals(listOf("E5_N45.rd5"), dir.list()!!.toList())
        assertEquals(mapOf("E5_N45" to 4L), data.loaded)
    }
}
