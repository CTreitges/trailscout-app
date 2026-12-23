package de.ctreitges.locuscraft.elevation

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.net.URL
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPOutputStream
import kotlin.concurrent.thread
import kotlin.random.Random

/**
 * Gebietsnamen und Download der Höhendaten gegen einen lokalen Testserver, nie gegen das Netz
 * (Bedrohungsmodell E1–E6, E8, E9). Der Server antwortet roh über einen Socket, damit auch abgerissene Antworten gehen.
 */
class DemTileTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
    private val requests = CopyOnWriteArrayList<String>()
    private lateinit var dir: File

    @Before
    fun folder() {
        dir = tmp.newFolder("dem")
        goodFile.size // vor dem Lese-Zeitlimit bauen, nicht erst in der Server-Antwort
    }

    @After
    fun stop() = server.close()

    // --- Gebietsnamen ---

    @Test
    fun nameIsTheSouthWestCorner() {
        assertEquals("N50E006", DemTile.forPoint(50.5017, 6.0931)) // Botrange
        assertEquals("N50E007", DemTile.forPoint(50.3645, 7.6056)) // Deutsches Eck
        assertEquals("N00E000", DemTile.forPoint(0.5, 0.5))
    }

    @Test
    fun southAndWestRoundAwayFromZero() {
        assertEquals("S34W071", DemTile.forPoint(-33.45, -70.67)) // Santiago de Chile
        assertEquals("S01W001", DemTile.forPoint(-0.1, -0.1))
        assertEquals("N51W001", DemTile.forPoint(51.48, -0.01)) // knapp westlich von Greenwich
        assertEquals("S34E018", DemTile.forPoint(-33.92, 18.42)) // Kapstadt
    }

    @Test
    fun fullDegreesBelongToTheAreaNorthAndEastOfThem() {
        assertEquals("N51E007", DemTile.forPoint(51.0, 7.0))
        assertEquals("S33W070", DemTile.forPoint(-33.0, -70.0))
        assertEquals("N00E000", DemTile.forPoint(-0.0, -0.0))
        assertEquals("N89E179", DemTile.forPoint(90.0, 180.0))
        assertEquals("S90W180", DemTile.forPoint(-90.0, -180.0))
    }

    @Test
    fun placesOutsideTheEarthAreRejected() {
        for ((lat, lon) in listOf(Double.NaN to 6.0, 50.0 to Double.NaN, 90.01 to 6.0, 50.0 to 180.01, Double.NEGATIVE_INFINITY to 0.0)) {
            assertTrue("$lat, $lon", runCatching { DemTile.forPoint(lat, lon) }.exceptionOrNull() is IllegalArgumentException)
        }
    }

    @Test
    fun nameAndAreaFitTogether() {
        for (area in listOf(DemArea(50, 6), DemArea(-34, -71), DemArea(0, 0), DemArea(-90, -180), DemArea(89, 179))) {
            assertEquals(area, DemTile.area(DemTile.name(area)))
        }
    }

    private val badNames = listOf(
        "", "N50E06", "n50e006", "N50E006.hgt", "../N50E006", "N50E006/../../x", "N50E006\n", "N90E006", "S91E006", "N50E180", "N50W181",
        "S00E006", "N50W000", "N٥٠E006",
    )

    @Test
    fun badNamesAreRejected() { // E2
        for (bad in badNames) {
            assertFalse(bad, DemTile.isValid(bad))
            assertNull(bad, DemTile.area(bad))
        }
    }

    @Test
    fun onlyCompleteFilesCountAsLoaded() {
        fun file(name: String, bytes: Long) = java.io.RandomAccessFile(File(dir, name), "rw").use { it.setLength(bytes) }
        file("N51E006.hgt", DemTile.HGT_BYTES)
        file("N50E006.hgt", DemTile.HGT_BYTES)
        file("N50E007.hgt", 1000)
        file("N50E008.hgt.part", DemTile.HGT_BYTES)
        file("fremd.hgt", DemTile.HGT_BYTES)
        assertEquals(listOf("N50E006", "N51E006"), DemTile.loaded(dir))
        assertEquals("da, aber mit falscher Größe", listOf("N50E007"), DemTile.broken(dir))
        DemTile.removeLeftovers(dir)
        assertEquals(listOf("N50E006.hgt", "N50E007.hgt", "N51E006.hgt", "fremd.hgt"), dir.names())
        assertEquals(emptyList<String>(), DemTile.loaded(File(dir, "gibt-es-nicht")) + DemTile.broken(File(dir, "gibt-es-nicht")))
    }

    // --- Download ---

    private fun serve(respond: (OutputStream) -> Unit) {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) {
                    socket.use { s ->
                        val reader = s.getInputStream().bufferedReader()
                        requests += generateSequence { reader.readLine()?.takeIf(String::isNotEmpty) }.joinToString("\n")
                        runCatching { respond(s.getOutputStream()) }
                    }
                }
            }
        }
    }

    private fun headers(status: String, vararg lines: String) =
        (listOf("HTTP/1.1 $status") + lines + listOf("Connection: close", "", "")).joinToString("\r\n").toByteArray()

    private fun serveFile(packed: ByteArray, vararg extra: String) = serve { out ->
        out.write(headers("200 OK", "Content-Length: ${packed.size}", *extra))
        out.write(packed)
        out.flush()
    }

    private val local: (String) -> URL = { name -> URI("http://127.0.0.1:${server.localPort}/$name.hgt.gz").toURL() }

    private fun downloader(free: Long = Long.MAX_VALUE) = DemDownloader(dir, urlFor = local, usableSpace = { free }, readTimeoutMs = 1_000)

    private fun File.names() = list()!!.sorted()

    private fun assertNothingStored() = assertEquals(emptyList<String>(), dir.names())

    @Test
    fun loadedAreaIsUnpackedAndReadable() {
        val rnd = Random(1)
        serveFile(goodFile)
        val progress = mutableListOf<Pair<Long, Long>>()
        val result = downloader().download("N50E006") { got, total -> progress += got to total }
        assertEquals(DemDownload.Done(File(dir, "N50E006.hgt")), result)
        assertEquals(listOf("N50E006.hgt"), dir.names())
        assertEquals(listOf("N50E006"), DemTile.loaded(dir))
        val start = ByteArray(65_536).also { rnd.nextBytes(it, 0, it.size / 8) }
        assertTrue(start.contentEquals(File(dir, "N50E006.hgt").inputStream().use { it.readNBytes(start.size) }))
        assertEquals(goodFile.size.toLong() to goodFile.size.toLong(), progress.last())
        assertTrue("steigend, ${progress.size} Meldungen", progress.size in 10..110 && progress.zipWithNext().all { (a, b) -> a.first <= b.first })
    }

    @Test
    fun addressIsFixedHttps() { // E3
        assertEquals("https://elevation-tiles-prod.s3.amazonaws.com/skadi/N50/N50E006.hgt.gz", DemDownloader.officialUrl("N50E006").toString())
        assertEquals("https://elevation-tiles-prod.s3.amazonaws.com/skadi/S34/S34W071.hgt.gz", DemDownloader.officialUrl("S34W071").toString())
    }

    @Test
    fun badNameNeverReachesTheServer() { // E2
        serveFile(goodFile)
        for (bad in badNames) {
            assertTrue(bad, runCatching { downloader().download(bad) }.exceptionOrNull() is IllegalArgumentException)
            assertTrue(bad, runCatching { DemDownloader.officialUrl(bad) }.exceptionOrNull() is IllegalArgumentException)
        }
        assertEquals(emptyList<String>(), requests)
        assertNothingStored()
    }

    @Test
    fun fileNameNeverComesFromTheAnswer() { // E2
        serveFile(goodFile, "Content-Disposition: attachment; filename=\"../../evil.hgt\"")
        assertTrue(downloader().download("N50E006") is DemDownload.Done)
        assertEquals(listOf("N50E006.hgt"), dir.names())
        assertEquals(listOf("dem"), tmp.root.names())
    }

    @Test
    fun requestCarriesOnlyTheAreaName() { // E1
        serveFile(goodFile)
        downloader().download("N50E006")
        assertEquals("GET /N50E006.hgt.gz HTTP/1.1", requests.single().lines().first())
        assertTrue(requests.single(), requests.single().lines().any { it.equals("Accept-Encoding: identity", ignoreCase = true) })
        assertFalse(requests.single(), requests.single().contains("Cookie", ignoreCase = true))
    }

    @Test
    fun redirectIsNotFollowed() { // E3
        serve { out -> out.write(headers("302 Found", "Location: http://127.0.0.1:1/evil.gz", "Content-Length: 0")) }
        assertEquals(DemDownload.HttpError(302), downloader().download("N50E006"))
        assertEquals(1, requests.size)
        assertNothingStored()
    }

    @Test
    fun missingAreaIsNotAvailable() { // E9
        serve { out -> out.write(headers("404 Not Found", "Content-Length: 0")) }
        assertEquals(DemDownload.NotAvailable, downloader().download("N50E006"))
        assertNothingStored()
    }

    @Test
    fun answerWithoutLengthIsRejected() { // E4
        serve { out ->
            out.write(headers("200 OK"))
            out.write(goodFile)
        }
        assertEquals(DemDownload.BadSize(-1), downloader().download("N50E006"))
        assertNothingStored()
    }

    @Test
    fun tooLargeAnswerIsRejected() { // E4
        serve { out -> out.write(headers("200 OK", "Content-Length: 30000001")) }
        assertEquals(DemDownload.BadSize(30_000_001), downloader().download("N50E006"))
        assertNothingStored()
    }

    /** Der Kopf nennt 1000 Bytes, gesendet wird stückweise ohne Ende: Leere Archive entpacken zu nichts. */
    @Test
    fun moreThanAnnouncedIsStopped() = assertEndlessAnswerIsStopped(gzip(0)) // E4

    /**
     * Mit je einem Byte Inhalt läuft der Stapel nicht über, und die Größe nach dem Entpacken bleibt lange klein: Hier
     * hilft nur die Zählung der geladenen Bytes (Prüfbericht TF-MAPVIEW).
     */
    @Test
    fun moreThanAnnouncedIsStoppedWhenEveryArchiveHoldsAByte() = assertEndlessAnswerIsStopped(gzip(1)) // E4

    private fun assertEndlessAnswerIsStopped(member: ByteArray) {
        val sent = AtomicLong()
        val block = ByteArray(member.size * 3_000) { member[it % member.size] }
        serve { out ->
            out.write(headers("200 OK", "Content-Length: 1000", "Transfer-Encoding: chunked"))
            while (sent.get() < 100_000_000) {
                out.write((Integer.toHexString(block.size) + "\r\n").toByteArray())
                out.write(block)
                out.write("\r\n".toByteArray())
                sent.addAndGet(block.size.toLong())
            }
        }
        assertTrue(downloader().download("N50E006") is DemDownload.Damaged)
        assertTrue("gesendet ${sent.get()}", sent.get() < 20_000_000)
        assertNothingStored()
    }

    /** Auch mit ehrlicher Größe: Leere Teilarchive am Stück überlaufen sonst den Stapel und beenden die App. */
    @Test
    fun manyEmptyArchivesAreDamaged() { // E5
        val empty = gzip(0)
        serveFile(ByteArray(empty.size * 200_000) { empty[it % empty.size] })
        assertTrue(downloader().download("N50E006") is DemDownload.Damaged)
        assertNothingStored()
    }

    @Test
    fun unpackedTooLargeIsStoppedAndDiscarded() { // E4: 200 MB Nullen, gepackt rund 200 KB
        serveFile(gzip(200_000_000))
        assertEquals(DemDownload.Damaged("entpackt zu groß"), downloader().download("N50E006"))
        assertNothingStored()
        assertEquals(DemDownload.Damaged("entpackt zu groß"), oneShot(gzip(DemTile.HGT_BYTES + 1)))
    }

    @Test
    fun unpackedTooSmallIsDiscarded() { // E5: ein Messwert fehlt
        serveFile(gzip(DemTile.HGT_BYTES - 2))
        assertEquals(DemDownload.Damaged("entpackt 25934400 statt 25934402 Bytes"), downloader().download("N50E006"))
        assertNothingStored()
    }

    /** Zweite Antwort im selben Test über einen eigenen Server. */
    private fun oneShot(packed: ByteArray): DemDownload = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { second ->
        thread(isDaemon = true) {
            second.accept().use { s ->
                val reader = s.getInputStream().bufferedReader()
                while (reader.readLine().orEmpty().isNotEmpty()) Unit
                runCatching {
                    s.getOutputStream().write(headers("200 OK", "Content-Length: ${packed.size}"))
                    s.getOutputStream().write(packed)
                }
            }
        }
        DemDownloader(dir, urlFor = { URI("http://127.0.0.1:${second.localPort}/x").toURL() }, usableSpace = { Long.MAX_VALUE }).download("N50E006")
    }

    @Test
    fun damagedArchiveIsDiscarded() { // E5
        val flipped = goodFile.copyOf().also { it[it.size - 6] = (it[it.size - 6] + 1).toByte() } // Prüfsumme am Ende
        for ((what, packed) in listOf("kein gzip" to ByteArray(5000) { 65 }, "Prüfsumme" to flipped, "abgeschnitten" to goodFile.copyOf(goodFile.size / 2))) {
            val result = oneShot(packed)
            assertTrue("$what: $result", result is DemDownload.Damaged)
            assertNothingStored()
        }
    }

    @Test
    fun brokenConnectionKeepsTheOldFile() { // E5: abgebrochener Download
        serve { out ->
            out.write(headers("200 OK", "Content-Length: ${goodFile.size}"))
            out.write(goodFile, 0, goodFile.size / 2)
            out.flush()
        }
        File(dir, "N50E006.hgt").writeText("alte Datei")
        val result = downloader().download("N50E006")
        assertTrue("$result", result is DemDownload.Interrupted)
        result as DemDownload.Interrupted
        assertEquals(goodFile.size.toLong(), result.expectedBytes)
        assertTrue("$result", result.receivedBytes in 1..goodFile.size / 2)
        assertEquals(listOf("N50E006.hgt"), dir.names())
        assertEquals("Größe der alten Datei", 10, File(dir, "N50E006.hgt").length()) // zuerst, sonst druckt ein Fehler 26 MB
        assertEquals("alte Datei", File(dir, "N50E006.hgt").readText())
    }

    @Test
    fun tooLittleSpaceIsReportedBeforeWriting() { // E6: entpackte Größe zählt, nicht die gepackte
        serveFile(goodFile)
        val needed = 25_934_402L + 100_000_000L
        assertEquals(DemDownload.NoSpace(needed, needed - 1), downloader(free = needed - 1).download("N50E006"))
        assertNothingStored()
        assertTrue(downloader(free = needed).download("N50E006") is DemDownload.Done)
    }

    @Test
    fun fullStorageWhileWritingIsNotANetworkError() { // E6: /dev/full meldet bei jedem Schreiben „kein Platz mehr“
        assumeTrue(File("/dev/full").exists())
        serveFile(goodFile)
        Files.createSymbolicLink(File(dir, "N50E006.hgt.part").toPath(), File("/dev/full").toPath())
        val result = downloader().download("N50E006")
        assertTrue("$result", result is DemDownload.WriteFailed)
        assertNothingStored()
    }

    @Test
    fun failedRenameIsWriteFailed() {
        serveFile(goodFile)
        File(dir, "N50E006.hgt/blockiert").mkdirs() // Ziel ist ein nicht leerer Ordner
        val result = downloader().download("N50E006")
        assertTrue("$result", result is DemDownload.WriteFailed)
        assertEquals(listOf("N50E006.hgt"), dir.names())
    }

    @Test
    fun noServerMeansNoConnection() { // E9
        val port = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
        val result = DemDownloader(dir, urlFor = { URI("http://127.0.0.1:$port/x").toURL() }).download("N50E006")
        assertTrue("$result", result is DemDownload.NoConnection)
        assertNothingStored()
    }

    @Test
    fun cancelBeforeStartIsNotLost() {
        serveFile(goodFile)
        val loader = downloader()
        loader.cancel()
        assertEquals(DemDownload.Cancelled, loader.download("N50E006"))
        assertEquals(emptyList<String>(), requests)
        assertNothingStored()
    }

    @Test
    fun cancelStopsAHangingDownload() { // E8
        val release = CountDownLatch(1)
        serve { out ->
            out.write(headers("200 OK", "Content-Length: ${goodFile.size}"))
            out.write(goodFile, 0, goodFile.size / 2)
            out.flush()
            release.await(10, TimeUnit.SECONDS)
        }
        val loader = downloader()
        val started = CountDownLatch(1)
        thread {
            started.await(5, TimeUnit.SECONDS)
            loader.cancel()
        }
        val t0 = System.nanoTime()
        val result = loader.download("N50E006") { got, _ -> if (got > 0) started.countDown() }
        release.countDown()
        assertEquals(DemDownload.Cancelled, result)
        assertTrue("schnell abgebrochen", System.nanoTime() - t0 < TimeUnit.SECONDS.toNanos(5))
        assertNothingStored()
    }

    private companion object {
        private fun gzip(size: Long, fill: (ByteArray) -> Unit = {}): ByteArray {
            val packed = ByteArrayOutputStream()
            GZIPOutputStream(packed).use { gz ->
                val block = ByteArray(65_536)
                var left = size
                while (left > 0) {
                    fill(block)
                    val n = minOf(left, block.size.toLong()).toInt()
                    gz.write(block, 0, n)
                    left -= n
                }
            }
            return packed.toByteArray()
        }

        /** Richtige Größe, Inhalt so gemischt, dass gepackt mehrere MB über die Leitung gehen. */
        private val goodFile by lazy { Random(1).let { rnd -> gzip(DemTile.HGT_BYTES) { b -> rnd.nextBytes(b, 0, b.size / 8) } } }
    }
}
