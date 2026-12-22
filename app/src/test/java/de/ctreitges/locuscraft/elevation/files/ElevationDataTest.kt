package de.ctreitges.locuscraft.elevation.files

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sun.net.httpserver.HttpServer
import de.ctreitges.locuscraft.elevation.DemDownloader
import de.ctreitges.locuscraft.elevation.DemTile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.util.zip.GZIPOutputStream

/** Höhendaten verwalten: Laden, Löschen, Meldungen und das Neuzeichnen der Karte (lokaler Testserver). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ElevationDataTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var body = flatArea
    private var redraws = 0
    private lateinit var dir: File

    // Quelle: JDK com.sun.net.httpserver.HttpServer (wie RoutingDataTest).
    private val http = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { ex ->
            if (ex.requestURI.path.endsWith("N50E006")) {
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            } else {
                ex.sendResponseHeaders(404, -1)
                ex.close()
            }
        }
        start()
    }

    @Before
    fun folder() {
        dir = File(tmp.root, "dem") // gibt es noch nicht: load() legt ihn an
    }

    @After
    fun stop() = http.stop(0)

    private fun data(online: Boolean = true) = ElevationData(
        context,
        scope = CoroutineScope(Dispatchers.Unconfined),
        io = Dispatchers.Unconfined,
        dir = dir,
        newDownloader = { DemDownloader(dir, urlFor = { URI("http://127.0.0.1:${http.address.port}/$it").toURL() }, usableSpace = { Long.MAX_VALUE }) },
        online = { online },
        onChanged = { redraws++ },
    ).apply { load() }

    @Test
    fun loadedAreaIsListedReportedAndRedrawsTheMap() {
        val data = data()
        data.download("N50E006")
        assertEquals("Höhendaten „Eifel, Aachen, Köln“ geladen.", data.message)
        assertEquals(listOf("N50E006"), data.loaded)
        assertNull(data.progress)
        assertEquals(1, redraws)
    }

    @Test
    fun deletedAreaIsGoneAndRedrawsTheMap() {
        val data = data()
        data.download("N50E006")
        data.delete("N50E006")
        assertEquals(emptyList<String>(), data.loaded)
        assertFalse(DemTile.file(dir, "N50E006").exists())
        assertEquals("Höhendaten „Eifel, Aachen, Köln“ gelöscht.", data.message)
        assertEquals(2, redraws)
    }

    @Test
    fun failuresLeaveNothingAndDoNotRedraw() {
        val data = data()
        data.download("N10E010")
        assertEquals("Für dieses Gebiet gibt es keine Höhendaten.", data.message)
        body = ByteArray(5_000) { 65 }
        data.download("N50E006")
        assertEquals("Die Höhendaten kamen beschädigt an. Es wurde nichts gespeichert. Bitte erneut laden.", data.message)
        assertEquals(emptyList<String>(), data.loaded)
        assertEquals(emptyList<String>(), dir.list()!!.toList())
        assertEquals(0, redraws)
    }

    @Test
    fun missingConnectionNamesTheReason() {
        http.stop(0)
        val offline = data(online = false)
        offline.download("N50E006")
        assertTrue(offline.message!!, offline.message!!.startsWith("Keine Verbindung zum Internet."))
        val online = data(online = true)
        online.download("N50E006")
        assertTrue(online.message!!, online.message!!.startsWith("Der Server für die Höhendaten antwortet gerade nicht."))
    }

    @Test
    fun startRemovesLeftoversButKeepsLoadedAreas() {
        data().download("N50E006")
        File(dir, "N50E007" + DemTile.PART_SUFFIX).writeText("halb")
        assertEquals(listOf("N50E006"), data().loaded)
        assertEquals(listOf("N50E006.hgt"), dir.list()!!.toList())
    }

    private companion object {
        val flatArea: ByteArray by lazy {
            ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(ByteArray(DemTile.HGT_BYTES.toInt())) } }.toByteArray()
        }
    }
}
