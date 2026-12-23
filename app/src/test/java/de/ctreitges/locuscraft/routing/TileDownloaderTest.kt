package de.ctreitges.locuscraft.routing

import de.ctreitges.locuscraft.routing.files.TileDownload
import de.ctreitges.locuscraft.routing.files.TileDownloader
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.net.URL
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Kachel-Download gegen einen lokalen Testserver, nicht gegen brouter.de (Checkpoint Teil 1→2).
 * Bedrohungsmodell: R5 (Name/Dateiname), R7 (nur HTTPS, keine Umleitung), R8 (Temp-Datei, Content-Length, Grenze,
 * Speicher). Der Server antwortet roh über einen Socket, damit auch abgeschnittene und hängende Antworten gehen.
 */
class TileDownloaderTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
    private val requests = AtomicInteger()
    private val body = ByteArray(300_000) { (it * 7 + 3).toByte() }

    @After
    fun stop() = server.close()

    /** Beantwortet jede Anfrage mit [respond] (bekommt den Ausgabestrom nach dem Lesen der Kopfzeilen). */
    private fun serve(respond: (java.io.OutputStream) -> Unit) {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) {
                    socket.use { s ->
                        val reader = s.getInputStream().bufferedReader()
                        while (reader.readLine().orEmpty().isNotEmpty()) Unit
                        requests.incrementAndGet()
                        runCatching { respond(s.getOutputStream()) }
                    }
                }
            }
        }
    }

    private fun headers(status: String, vararg lines: String) =
        (listOf("HTTP/1.1 $status") + lines + listOf("Connection: close", "", "")).joinToString("\r\n").toByteArray()

    private fun ok(bytes: ByteArray, length: Long = bytes.size.toLong(), vararg extra: String): (java.io.OutputStream) -> Unit = { out ->
        out.write(headers("200 OK", "Content-Length: $length", *extra))
        out.write(bytes)
        out.flush()
    }

    private val local: (String) -> URL = { name -> URI("http://127.0.0.1:${server.localPort}/segments4/$name.rd5").toURL() }

    // Kurzes Lese-Zeitlimit: Das JDK unterbricht ein hängendes Lesen bei disconnect() nicht (CI-Lauf 46698326217,
    // 10 s), Android schon; Abbrechen muss auf beiden Wegen „Cancelled“ ohne Reste liefern.
    private fun downloader(dir: File, free: Long = Long.MAX_VALUE, max: Long = TileDownloader.MAX_BYTES) =
        TileDownloader(dir, urlFor = local, usableSpace = { free }, maxBytes = max, readTimeoutMs = 1_000)

    private fun File.names() = list()!!.sorted()

    @Test
    fun downloadsIntoTempFileAndRenamesWhenSizeMatches() {
        serve(ok(body))
        val dir = tmp.newFolder("seg")
        val progress = mutableListOf<Pair<Long, Long>>()
        val result = downloader(dir).download("E5_N50") { got, total -> progress += got to total }
        assertEquals(TileDownload.Done(File(dir, "E5_N50.rd5"), body.size.toLong()), result)
        assertArrayEquals(body, File(dir, "E5_N50.rd5").readBytes())
        assertEquals("keine .part-Reste", listOf("E5_N50.rd5"), dir.names())
        assertEquals(body.size.toLong() to body.size.toLong(), progress.last())
        assertTrue("Fortschritt gemeldet: $progress", progress.size >= 2 && progress.all { it.second == body.size.toLong() })
    }

    @Test
    fun officialUrlIsFixedHttpsAddress() { // R7
        assertEquals("https://brouter.de/brouter/segments4/E5_N50.rd5", TileDownloader.officialUrl("E5_N50").toString())
    }

    @Test
    fun invalidNameIsRejectedBeforeAnyRequest() { // R5
        serve(ok(body))
        val dir = tmp.newFolder("seg")
        listOf("../E5_N50", "E5_N50/../../x", "E5_N50.rd5", "").forEach { bad ->
            val thrown = runCatching { downloader(dir).download(bad) }.exceptionOrNull()
            assertTrue("$bad → $thrown", thrown is IllegalArgumentException)
            assertTrue(runCatching { TileDownloader.officialUrl(bad) }.exceptionOrNull() is IllegalArgumentException)
        }
        assertEquals(0, requests.get())
        assertEquals(emptyList<String>(), dir.names())
    }

    @Test
    fun fileNameIsNeverTakenFromResponse() { // R5
        serve(ok(body, extra = *arrayOf("Content-Disposition: attachment; filename=\"../../evil.rd5\"")))
        val root = tmp.newFolder("root")
        val dir = File(root, "seg").apply { mkdirs() }
        assertTrue(downloader(dir).download("E5_N50") is TileDownload.Done)
        assertEquals(listOf("E5_N50.rd5"), dir.names())
        assertEquals(listOf("seg"), root.names())
    }

    @Test
    fun redirectIsNotFollowed() { // R7: keine Umleitung, z. B. auf http oder einen fremden Server
        serve { out -> out.write(headers("302 Found", "Location: http://127.0.0.1:1/evil.rd5", "Content-Length: 0")) }
        val dir = tmp.newFolder("seg")
        assertEquals(TileDownload.HttpError(302), downloader(dir).download("E5_N50"))
        assertEquals(1, requests.get())
        assertEquals(emptyList<String>(), dir.names())
    }

    @Test
    fun missingTileIsNotAvailable() {
        serve { out -> out.write(headers("404 Not Found", "Content-Length: 0")) }
        val dir = tmp.newFolder("seg")
        assertEquals(TileDownload.NotAvailable, downloader(dir).download("W30_N30"))
        assertEquals(emptyList<String>(), dir.names())
    }

    @Test
    fun responseWithoutContentLengthIsRejected() { // R8: ohne Größe keine Prüfung möglich
        serve { out ->
            out.write(headers("200 OK"))
            out.write(body)
        }
        val dir = tmp.newFolder("seg")
        assertEquals(TileDownload.BadSize(-1), downloader(dir).download("E5_N50"))
        assertEquals(emptyList<String>(), dir.names())
    }

    @Test
    fun tooLargeTileIsRejectedBeforeWriting() { // R8: Obergrenze
        serve(ok(body))
        val dir = tmp.newFolder("seg")
        assertEquals(TileDownload.BadSize(body.size.toLong()), downloader(dir, max = 1000).download("E5_N50"))
        assertEquals(emptyList<String>(), dir.names())
    }

    @Test
    fun notEnoughSpaceIsReportedBeforeWriting() { // Speicherprüfung: Größe + Reserve
        serve(ok(body))
        val dir = tmp.newFolder("seg")
        val free = body.size + TileDownloader.RESERVE_BYTES - 1
        assertEquals(
            TileDownload.NoSpace(body.size + TileDownloader.RESERVE_BYTES, free),
            downloader(dir, free = free).download("E5_N50"),
        )
        assertEquals(emptyList<String>(), dir.names())
        // Genau genug Platz reicht
        assertTrue(downloader(dir, free = free + 1).download("E5_N50") is TileDownload.Done)
    }

    @Test
    fun truncatedDownloadLeavesNoHalfTileAndKeepsOldOne() { // R8: Abbruch mitten im Download
        serve { out ->
            out.write(headers("200 OK", "Content-Length: ${body.size}"))
            out.write(body, 0, body.size / 2)
            out.flush()
        }
        val dir = tmp.newFolder("seg")
        val old = File(dir, "E5_N50.rd5").apply { writeText("alte Kachel") }
        val result = downloader(dir).download("E5_N50")
        assertTrue("$result", result is TileDownload.Interrupted)
        assertEquals(body.size.toLong(), (result as TileDownload.Interrupted).expectedBytes)
        assertEquals(listOf("E5_N50.rd5"), dir.names())
        assertEquals("alte Kachel", old.readText())
    }

    @Test
    fun noServerMeansNoConnection() {
        val port = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
        val dir = tmp.newFolder("seg")
        val result = TileDownloader(dir, urlFor = { URI("http://127.0.0.1:$port/x.rd5").toURL() }).download("E5_N50")
        assertTrue("$result", result is TileDownload.NoConnection)
        assertEquals(emptyList<String>(), dir.names())
    }

    @Test
    fun failedRenameIsWriteFailedNotNetwork() { // Review PR #14: eigene Meldung statt „Verbindung abgerissen“
        serve(ok(body))
        val dir = tmp.newFolder("seg")
        File(dir, "E5_N50.rd5").mkdirs()
        File(dir, "E5_N50.rd5/blockiert").writeText("x") // Ziel ist ein nicht leerer Ordner → renameTo scheitert
        val result = downloader(dir).download("E5_N50")
        assertTrue("$result", result is TileDownload.WriteFailed)
        assertEquals(listOf("E5_N50.rd5"), dir.names())
    }

    @Test
    fun fullStorageWhileWritingIsNotANetworkError() { // /dev/full meldet bei jedem Schreiben „kein Platz mehr“
        assumeTrue(File("/dev/full").exists())
        serve(ok(body))
        val dir = tmp.newFolder("seg")
        File(dir, "E5_N50.rd5").writeText("alte Kachel")
        Files.createSymbolicLink(File(dir, "E5_N50.rd5.part").toPath(), File("/dev/full").toPath())
        val result = downloader(dir).download("E5_N50")
        assertTrue("$result", result is TileDownload.WriteFailed)
        assertEquals("halbe Datei weg, alte Kachel noch da", listOf("E5_N50.rd5"), dir.names())
        assertEquals("alte Kachel", File(dir, "E5_N50.rd5").readText())
    }

    @Test
    fun tempFileThatCannotBeCreatedIsNotANetworkError() {
        serve(ok(body))
        val dir = tmp.newFolder("seg")
        File(dir, "E5_N50.rd5.part/blockiert").mkdirs()
        val result = downloader(dir).download("E5_N50")
        assertTrue("$result", result is TileDownload.WriteFailed)
    }

    @Test
    fun cancelBeforeStartIsNotLost() { // Review PR #14: Abbrechen vor dem Start des IO-Teils ging verloren
        serve(ok(body))
        val dir = tmp.newFolder("seg")
        val loader = downloader(dir)
        loader.cancel()
        assertEquals(TileDownload.Cancelled, loader.download("E5_N50"))
        assertEquals(emptyList<String>(), dir.names())
    }

    @Test
    fun cancelWhileWaitingForResponseIsCancelled() { // Review PR #14: Abbrechen während des Verbindungsaufbaus
        val release = CountDownLatch(1)
        serve { release.await(10, TimeUnit.SECONDS) } // Server antwortet nicht
        val dir = tmp.newFolder("seg")
        val loader = downloader(dir)
        thread {
            Thread.sleep(300)
            loader.cancel()
        }
        val t0 = System.nanoTime()
        val result = loader.download("E5_N50")
        release.countDown()
        assertEquals(TileDownload.Cancelled, result)
        assertTrue("schnell abgebrochen", System.nanoTime() - t0 < TimeUnit.SECONDS.toNanos(5))
    }

    @Test
    fun cancelStopsHangingDownloadAndRemovesPart() {
        val release = CountDownLatch(1)
        serve { out ->
            out.write(headers("200 OK", "Content-Length: ${body.size}"))
            out.write(body, 0, 100_000)
            out.flush()
            release.await(10, TimeUnit.SECONDS) // Server hängt, wie bei abgerissenem Netz
        }
        val dir = tmp.newFolder("seg")
        val loader = downloader(dir)
        val started = CountDownLatch(1)
        thread {
            started.await(5, TimeUnit.SECONDS)
            loader.cancel()
        }
        val t0 = System.nanoTime()
        val result = loader.download("E5_N50") { got, _ -> if (got > 0) started.countDown() }
        release.countDown()
        assertEquals(TileDownload.Cancelled, result)
        assertTrue("schnell abgebrochen", System.nanoTime() - t0 < TimeUnit.SECONDS.toNanos(5))
        assertEquals(emptyList<String>(), dir.names())
        assertFalse(File(dir, "E5_N50.rd5.part").exists())
    }

    @Test
    fun cancelStopsSlowDownloadAtOnce() { // Daten fließen langsam weiter: Abbrechen wirkt über das Flag, nicht das Zeitlimit
        val release = CountDownLatch(1)
        serve { out ->
            out.write(headers("200 OK", "Content-Length: ${body.size}"))
            var sent = 0
            while (sent < body.size && !release.await(20, TimeUnit.MILLISECONDS)) {
                out.write(body, sent, 1000)
                out.flush()
                sent += 1000
            }
        }
        val dir = tmp.newFolder("seg")
        val loader = TileDownloader(dir, urlFor = local) // Standard-Zeitlimit 20 s
        val started = CountDownLatch(1)
        thread {
            started.await(5, TimeUnit.SECONDS)
            loader.cancel()
        }
        val t0 = System.nanoTime()
        val result = loader.download("E5_N50") { got, _ -> if (got > 0) started.countDown() }
        release.countDown()
        assertEquals(TileDownload.Cancelled, result)
        assertTrue("schnell abgebrochen", System.nanoTime() - t0 < TimeUnit.SECONDS.toNanos(3))
        assertEquals(emptyList<String>(), dir.names())
    }
}
