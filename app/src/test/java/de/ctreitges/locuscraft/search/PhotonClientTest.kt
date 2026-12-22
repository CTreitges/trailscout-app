package de.ctreitges.locuscraft.search

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.runInterruptible
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URLDecoder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Photon-Client gegen einen lokalen Testserver, nie gegen photon.komoot.io. Bedrohungsmodell R9 (nur der Suchtext
 * verlässt das Gerät), R11 (HTTPS, keine Umleitung), R12 (Größe, Zeitlimit), R14 (Text kann keine Parameter
 * anhängen), R15 (Köpfe), R17 (Fehler als Werte). Der Server antwortet roh über einen Socket und merkt sich jede
 * Anfrage (Zeile + Köpfe).
 */
class PhotonClientTest {
    private val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
    private val requests = CopyOnWriteArrayList<List<String>>()
    private val base get() = "http://127.0.0.1:${server.localPort}/api"

    @After
    fun stop() = server.close()

    private fun serve(respond: (OutputStream) -> Unit) {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) {
                    socket.use { s ->
                        val reader = s.getInputStream().bufferedReader()
                        val lines = generateSequence { reader.readLine() }.takeWhile { it.isNotEmpty() }.toList()
                        requests += lines
                        runCatching { respond(s.getOutputStream()) }
                    }
                }
            }
        }
    }

    private fun reply(status: String, body: String = "", vararg headers: String): (OutputStream) -> Unit = { out ->
        val bytes = body.toByteArray()
        val head = listOf("HTTP/1.1 $status", "Content-Length: ${bytes.size}", *headers, "Connection: close", "", "")
        out.write(head.joinToString("\r\n").toByteArray())
        out.write(bytes)
        out.flush()
    }

    private val oneHit = """{"type":"FeatureCollection","features":[{"type":"Feature","properties":{"name":"Adenau",""" +
        """"countrycode":"DE","state":"Rheinland-Pfalz"},"geometry":{"type":"Point","coordinates":[6.93,50.38]}}]}"""

    private fun client(maxBytes: Int = PhotonClient.MAX_BYTES, timeoutMs: Int = 2_000) =
        PhotonClient("TrailScout/1.2.3", base, timeoutMs, maxBytes)

    private fun queryOf(requestLine: String): Map<String, String> =
        requestLine.substringAfter('?').substringBefore(' ').split('&').associate {
            URLDecoder.decode(it.substringBefore('='), Charsets.UTF_8) to URLDecoder.decode(it.substringAfter('='), Charsets.UTF_8)
        }

    @Test
    fun requestCarriesOnlyTheSearchText() { // R9, R15
        serve(reply("200 OK", oneHit))
        val result = client().search("  Nürburg\n  Ring ")
        assertEquals(1, (result as SearchResult.Hits).places.size)
        val request = requests.single()
        assertTrue(request[0], request[0].startsWith("GET /api?"))
        assertEquals(mapOf("q" to "Nürburg Ring", "lang" to "de", "limit" to "10"), queryOf(request[0]))
        val headers = request.drop(1).associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
        assertEquals("TrailScout/1.2.3", headers["user-agent"])
        // cache-control/pragma: no-cache setzt das JDK wegen useCaches = false.
        val allowed = setOf("host", "user-agent", "accept", "connection", "accept-encoding", "cache-control", "pragma")
        assertTrue("nur erlaubte Köpfe: ${headers.keys}", allowed.containsAll(headers.keys))
    }

    @Test
    fun addressIsFixedHttps() { // R11
        assertEquals("https://photon.komoot.io/api", PhotonClient.BASE_URL)
        assertEquals(
            "https://photon.komoot.io/api?q=Daun&lang=de&limit=10",
            PhotonClient.requestUrl(PhotonClient.BASE_URL, "Daun").toString(),
        )
    }

    @Test
    fun textCannotAddParameters() { // R14
        val url = PhotonClient.requestUrl(PhotonClient.BASE_URL, "a&lat=50.3&lon=6.9#x=1 ?b")
        assertEquals(listOf("q", "lang", "limit"), url.query.split('&').map { it.substringBefore('=') })
        assertEquals(null, url.ref)
        assertEquals(mapOf("q" to "a&lat=50.3&lon=6.9#x=1 ?b", "lang" to "de", "limit" to "10"), queryOf("GET /api?${url.query} HTTP/1.1"))
    }

    @Test
    fun tooShortTextSendsNothing() { // R16
        serve(reply("200 OK", oneHit))
        assertEquals(SearchResult.TooShort, client().search(" a  b "))
        assertEquals(SearchResult.TooShort, client().search(""))
        assertEquals(0, requests.size)
    }

    @Test
    fun longTextIsCutTo200Characters() { // R14
        serve(reply("200 OK", oneHit))
        client().search("x".repeat(5_000))
        assertEquals(SearchQuery.MAX_CHARS, queryOf(requests.single()[0]).getValue("q").length)
    }

    @Test
    fun cuttingTheTextKeepsSurrogatePairsAndNoBreakSpacesDoNotCount() { // /code-review PR #24
        val emoji = "x".repeat(SearchQuery.MAX_CHARS - 1) + "😀"
        val cut = SearchQuery.normalize(emoji)!!
        assertEquals(SearchQuery.MAX_CHARS - 1, cut.length)
        assertTrue(cut.none { Character.isSurrogate(it) })
        assertEquals(null, SearchQuery.normalize("     "))
        assertEquals("a b c", SearchQuery.normalize("a b c"))
    }

    @Test
    fun anyExceptionIsBadResponseNotACrash() { // /code-review PR #24: URISyntaxException (checked) entkam search()
        val broken = PhotonClient("TrailScout/1.2.3", "http://127.0.0.1 x/api")
        assertTrue(broken.search("Daun") is SearchResult.BadResponse)
    }

    @Test
    fun redirectIsNotFollowed() { // R11: auch nicht auf http oder einen fremden Server
        serve(reply("302 Found", "", "Location: http://127.0.0.1:${server.localPort}/elsewhere"))
        assertEquals(SearchResult.ServerError(302), client().search("Daun"))
        assertEquals(1, requests.size)
    }

    @Test
    fun serverErrorIsReported() { // R17
        serve(reply("503 Service Unavailable", "busy"))
        assertEquals(SearchResult.ServerError(503), client().search("Daun"))
    }

    @Test
    fun brokenAnswerIsBadResponse() { // R13, R17
        serve(reply("200 OK", "<html>Wartung</html>"))
        assertTrue(client().search("Daun") is SearchResult.BadResponse)
    }

    @Test
    fun emptyAnswerIsNoHits() {
        serve(reply("200 OK", """{"type":"FeatureCollection","features":[]}"""))
        assertEquals(SearchResult.Hits(emptyList()), client().search("xqzjvwqk"))
    }

    @Test
    fun tooLargeAnswerIsRejected() { // R12: angekündigt zu groß und ohne Ankündigung zu groß
        serve(reply("200 OK", " ".repeat(5_000) + oneHit))
        assertTrue(client(maxBytes = 1_000).search("Daun") is SearchResult.BadResponse)
        server.close()
        val unannounced = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
        unannounced.use { srv ->
            thread(isDaemon = true) {
                srv.accept().use { s ->
                    val reader = s.getInputStream().bufferedReader()
                    while (reader.readLine().orEmpty().isNotEmpty()) Unit
                    val out = s.getOutputStream()
                    out.write("HTTP/1.1 200 OK\r\nConnection: close\r\n\r\n".toByteArray())
                    // Gültiges JSON mit viel Leerraum davor: nur die Grenze selbst kann es ablehnen.
                    runCatching {
                        repeat(100) { out.write(ByteArray(1_000) { ' '.code.toByte() }) }
                        out.write(oneHit.toByteArray())
                    }
                }
            }
            val result = PhotonClient("TrailScout/1.2.3", "http://127.0.0.1:${srv.localPort}/api", 2_000, 1_000).search("Daun")
            assertTrue(result.toString(), result is SearchResult.BadResponse)
        }
    }

    @Test
    fun hangingServerTimesOut() { // R12: Server nimmt an, antwortet nie
        serve { Thread.sleep(10_000) }
        val start = System.nanoTime()
        val result = client(timeoutMs = 500).search("Daun")
        val ms = (System.nanoTime() - start) / 1_000_000
        // TS-INTERNET: Der Server ist erreichbar, nur zu langsam — das ist kein „kein Internet“.
        assertTrue(result.toString(), result is SearchResult.Timeout)
        assertTrue("nach $ms ms", ms < 5_000)
    }

    @Test
    fun defaultTotalLimitIsThirtySeconds() { // TF-OFFLINE: vorher 60 s, im schlimmsten Fall rund 105 s
        assertEquals(30_000, PhotonClient.TOTAL_MS)
    }

    @Test
    fun silentServerIsCutOffAtTheTotalLimit() { // V9: die Gesamtgrenze griff erst beim Lesen des Inhalts
        val hungUp = serveSilently()
        val start = System.nanoTime()
        val result = PhotonClient("TrailScout/1.2.3", base, timeoutMs = 6_000, totalMs = 700).search("Daun")
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue(result.toString(), result is SearchResult.Timeout)
        assertTrue("nach $ms ms", ms < 2_500)
        assertTrue("Verbindung getrennt", hungUp.await(2, TimeUnit.SECONDS))
        assertEquals("keine zweite Anfrage", 1, requests.size)
    }

    @Test
    fun closingTheSearchDisconnects(): Unit = runBlocking { // V9: Schließen brach nur das Warten ab, die Anfrage lief weiter
        val hungUp = serveSilently()
        val client = PhotonClient("TrailScout/1.2.3", base, timeoutMs = 6_000, totalMs = 6_000)
        val job = launch(Dispatchers.Default) { runInterruptible(Dispatchers.IO) { client.search("Daun") } }
        val waitUntil = System.nanoTime() + 3_000_000_000
        while (requests.isEmpty() && System.nanoTime() < waitUntil) delay(10)
        assertEquals("Anfrage läuft", 1, requests.size)
        val start = System.nanoTime()
        job.cancelAndJoin()
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue("Abbruch nach $ms ms", ms < 1_000)
        assertTrue("Verbindung getrennt", hungUp.await(2, TimeUnit.SECONDS))
        assertEquals("keine zweite Anfrage", 1, requests.size)
    }

    /** Nimmt die Anfrage an und schweigt; der Zähler fällt, sobald der Client auflegt. */
    private fun serveSilently(): CountDownLatch {
        val hungUp = CountDownLatch(1)
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) {
                    socket.use { s ->
                        val reader = s.getInputStream().bufferedReader()
                        requests += generateSequence { reader.readLine() }.takeWhile { it.isNotEmpty() }.toList()
                        runCatching { reader.read() } // endet erst mit dem Auflegen
                        hungUp.countDown()
                    }
                }
            }
        }
        return hungUp
    }

    @Test
    fun slowButAnsweringServerIsAHit() { // TS-INTERNET: Antwort nach dem ersten Warten, innerhalb der Grenzen
        serve { out ->
            Thread.sleep(1_500)
            reply("200 OK", oneHit)(out)
        }
        val result = PhotonClient("TrailScout/1.2.3", base, timeoutMs = 3_000, totalMs = 4_000).search("Daun")
        assertEquals(1, (result as SearchResult.Hits).places.size)
    }

    @Test
    fun tricklingServerHitsTheTotalTimeLimit() { // Review PR #24 (R12): readTimeout gilt je read(), nicht für die ganze Antwort
        serve { out ->
            out.write("HTTP/1.1 200 OK\r\nConnection: close\r\n\r\n".toByteArray())
            out.flush()
            repeat(100) {
                out.write(' '.code)
                out.flush()
                Thread.sleep(100)
            }
        }
        val start = System.nanoTime()
        val result = PhotonClient("TrailScout/1.2.3", base, timeoutMs = 2_000, totalMs = 1_000).search("Daun")
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue(result.toString(), result is SearchResult.Timeout)
        assertTrue("nach $ms ms", ms < 3_000)
    }

    @Test
    fun noServerMeansNoConnection() { // R17: kein Netz
        server.close()
        assertTrue(client().search("Daun") is SearchResult.NoConnection)
    }
}
