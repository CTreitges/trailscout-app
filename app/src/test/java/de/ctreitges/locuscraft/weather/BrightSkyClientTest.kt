package de.ctreitges.locuscraft.weather

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * Abruf und Ablage gegen einen lokalen Testserver, nie gegen api.brightsky.dev (Bedrohungsmodell W1–W9). Der Server
 * antwortet roh über einen Socket und merkt sich jede Anfrage (Zeile + Köpfe).
 */
class BrightSkyClientTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
    private val requests = CopyOnWriteArrayList<List<String>>()
    private val base get() = "http://127.0.0.1:${server.localPort}"

    private val place = ApproxPlace(504, 69)
    private val elsewhere = ApproxPlace(520, 100)
    private val today = LocalDate.of(2026, 12, 22)
    private var now = Instant.parse("2026-12-22T13:05:00Z") // 14:05 in Deutschland

    @After
    fun stop() = server.close()

    private fun serve(respond: (path: String, out: OutputStream) -> Unit) {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                if (server.isClosed) { // accept() kann nach close() noch eine Verbindung liefern: nicht mehr antworten
                    socket.close()
                    break
                }
                thread(isDaemon = true) {
                    socket.use { s ->
                        val reader = s.getInputStream().bufferedReader()
                        val lines = generateSequence { reader.readLine() }.takeWhile { it.isNotEmpty() }.toList()
                        requests += lines
                        runCatching { respond(lines[0].split(' ')[1], s.getOutputStream()) }
                    }
                }
            }
        }
    }

    private fun OutputStream.reply(status: String, body: String = "", vararg headers: String) {
        val bytes = body.toByteArray()
        val head = listOf("HTTP/1.1 $status", "Content-Length: ${bytes.size}", *headers, "Connection: close", "", "")
        write(head.joinToString("\r\n").toByteArray())
        write(bytes)
        flush()
    }

    private val forecastJson = """{"weather":[{"timestamp":"2026-12-22T15:00:00+01:00","temperature":4.4,"precipitation":0.2,""" +
        """"wind_gust_speed":38.9,"precipitation_probability":35}],"sources":[]}"""

    private fun alertsJson(name: String = "Reifferscheid", vararg headlines: String) =
        """{"alerts":[${headlines.joinToString(",") {
            """{"headline_de":"$it","description_de":"Text","severity":"minor","onset":"2026-12-22T10:00:00+01:00","expires":"2026-12-23T10:00:00+01:00"}"""
        }}],"location":{"name":"Gemeinde $name","name_short":"$name","district":"Ahrweiler"}}"""

    /** Beide Abfragen gelingen. */
    private fun serveBoth(alerts: String = alertsJson()) =
        serve { path, out -> out.reply("200 OK", if (path.startsWith("/alerts")) alerts else forecastJson) }

    private fun client(maxBytes: Int = BrightSkyClient.MAX_BYTES, timeoutMs: Int = 2_000, totalMs: Int = 5_000) =
        BrightSkyClient("TrailScout/1.2.3", base, timeoutMs, maxBytes, totalMs)

    private fun repository(dir: File = temp.root) = WeatherRepository(client(), WeatherStore(dir)) { now }

    private fun error(answer: WeatherAnswer<*>) = (answer as WeatherAnswer.Failed).error

    @Test
    fun exactPositionNeverLeavesTheClient() { // W1, W8
        serveBoth()
        val language = Locale.getDefault()
        Locale.setDefault(Locale.GERMANY) // Komma als Dezimalzeichen darf nicht in die Adresse geraten
        try {
            repository().refresh(ApproxPlace.of(50.35642817, 6.94773921)!!)
        } finally {
            Locale.setDefault(language)
        }
        assertEquals(
            listOf(
                "GET /weather?lat=50.4&lon=6.9&tz=Europe/Berlin&date=2026-12-22&last_date=2026-12-25 HTTP/1.1",
                "GET /alerts?lat=50.4&lon=6.9&tz=Europe/Berlin HTTP/1.1",
            ),
            requests.map { it[0] },
        )
        val allowed = setOf("host", "user-agent", "accept", "connection", "accept-encoding", "cache-control", "pragma")
        for (request in requests) {
            val headers = request.drop(1).associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
            assertEquals("TrailScout/1.2.3", headers["user-agent"])
            assertTrue("nur erlaubte Köpfe: ${headers.keys}", allowed.containsAll(headers.keys))
        }
        // Auch auf dem Gerät liegt nur der gerundete Ort.
        val stored = temp.root.listFiles()!!.joinToString("\n") { it.readText() }
        assertTrue(stored, "50.35" !in stored && "6.94" !in stored)
    }

    @Test
    fun roundingWorksOnBothSidesOfZeroAndRejectsNonsense() {
        assertEquals("-0.3" to "-12.3", ApproxPlace.of(-0.34, -12.349)!!.let { it.latText to it.lonText })
        assertEquals("0.0" to "0.0", ApproxPlace.of(-0.04, 0.04)!!.let { it.latText to it.lonText })
        assertEquals("90.0" to "180.0", ApproxPlace.of(89.99, 179.99)!!.let { it.latText to it.lonText })
        assertNull(ApproxPlace.of(Double.NaN, 6.9))
        assertNull(ApproxPlace.of(50.4, 180.1))
    }

    @Test
    fun addressIsFixedHttps() { // W2
        assertEquals(
            "https://api.brightsky.dev/alerts?lat=50.4&lon=6.9&tz=Europe/Berlin",
            BrightSkyClient.alertsUrl(BrightSkyClient.BASE_URL, place).toString(),
        )
    }

    @Test
    fun dayOfTheRequestIsTheGermanDay() { // 23:30 UTC ist in Deutschland schon der nächste Tag
        serveBoth()
        now = Instant.parse("2026-12-22T23:30:00Z")
        repository().refresh(place)
        assertTrue(requests[0][0], "&date=2026-12-23&last_date=2026-12-26 " in requests[0][0])
    }

    @Test
    fun redirectIsNotFollowed() { // W2
        serve { _, out -> out.reply("302 Found", "", "Location: $base/elsewhere") }
        assertEquals(WeatherError.ServerError(302), error(client().alerts(place)))
        assertEquals(1, requests.size)
    }

    @Test
    fun serverErrorIsReported() { // W9
        serve { _, out -> out.reply("503 Service Unavailable", "busy") }
        assertEquals(WeatherError.ServerError(503), error(client().forecast(place, today)))
    }

    @Test
    fun noServerMeansNoConnection() { // W9
        server.close()
        assertTrue(error(client().forecast(place, today)) is WeatherError.NoConnection)
    }

    @Test
    fun brokenAnswerIsBadResponse() { // W4: kein JSON, abgebrochen, falsche Form, zu tief
        val broken = listOf("<html>Wartung</html>", forecastJson.dropLast(5), "[]", "{}", """{"weather":7}""", """{"weather":[]}""", "[".repeat(5_000))
        var body = ""
        serve { _, out -> out.reply("200 OK", body) }
        for (b in broken) {
            body = b
            assertTrue(b.take(40), error(client().forecast(place, today)) is WeatherError.BadResponse)
            assertTrue(b.take(40), error(client().alerts(place)) is WeatherError.BadResponse)
        }
    }

    @Test
    fun tooLargeAnswerIsRejected() { // W3: angekündigt und ohne Ankündigung; das JSON selbst ist gültig
        var announce = true
        serve { _, out ->
            val body = " ".repeat(50_000) + forecastJson
            if (announce) out.reply("200 OK", body) else out.write("HTTP/1.1 200 OK\r\nConnection: close\r\n\r\n$body".toByteArray())
        }
        assertTrue(client().forecast(place, today) is WeatherAnswer.Ok)
        assertTrue(error(client(maxBytes = 1_000).forecast(place, today)) is WeatherError.BadResponse)
        announce = false
        assertTrue(client().forecast(place, today) is WeatherAnswer.Ok)
        assertTrue(error(client(maxBytes = 1_000).forecast(place, today)) is WeatherError.BadResponse)
    }

    @Test
    fun hangingServerTimesOut() { // W3
        serve { _, _ -> Thread.sleep(10_000) }
        val start = System.nanoTime()
        assertTrue(error(client(timeoutMs = 500).alerts(place)) is WeatherError.Timeout)
        assertTrue((System.nanoTime() - start) / 1_000_000 < 5_000)
    }

    @Test
    fun tricklingServerHitsTheTotalTimeLimit() { // W3: jedes einzelne Lesen ist schnell genug
        serve { _, out ->
            out.write("HTTP/1.1 200 OK\r\nConnection: close\r\n\r\n".toByteArray())
            repeat(100) {
                out.write(' '.code)
                out.flush()
                Thread.sleep(100)
            }
        }
        val start = System.nanoTime()
        assertTrue(error(client(totalMs = 1_000).alerts(place)) is WeatherError.Timeout)
        assertTrue((System.nanoTime() - start) / 1_000_000 < 5_000)
    }

    @Test
    fun placeOutsideTheWarningAreaIsNotNoWarning() { // W5: Luxemburg, echte Antwort vom 22.12.2026
        serve { path, out ->
            if (path.startsWith("/alerts")) {
                out.reply("404 Not Found", """{"detail":"Requested position is not covered by the DWD"}""")
            } else {
                out.reply("200 OK", forecastJson)
            }
        }
        val update = repository().refresh(ApproxPlace(496, 61))
        assertEquals(WeatherError.NotCovered, update.alertsError)
        val summary = WeatherSummary.of(update.report!!, now)
        assertEquals(WarningState.Unknown, summary.warnings)
        assertEquals(38.9, summary.blocks.single().gustKmh!!, 0.0) // das Wetter ist trotzdem da
    }

    @Test
    fun lastAnswerIsReadableOffline() { // W6
        serveBoth(alertsJson("Reifferscheid", "Amtliche WARNUNG vor GLÄTTE"))
        val online = repository().refresh(place)
        assertNull(online.forecastError)
        assertNull(online.alertsError)
        server.close()

        val fetchedAt = now
        now = now.plusSeconds(600)
        val restarted = repository() // App neu gestartet, kein Netz
        assertEquals(online.report, restarted.last())
        val offline = restarted.refresh(place)
        assertTrue(offline.forecastError is WeatherError.NoConnection)
        assertEquals(online.report, offline.report)

        val summary = WeatherSummary.of(offline.report!!, now)
        assertEquals(fetchedAt, summary.forecastAt)
        assertEquals("Reifferscheid", summary.municipality)
        assertEquals("Amtliche WARNUNG vor GLÄTTE", (summary.warnings as WarningState.Active).warnings.single().headline)
    }

    @Test
    fun failedWarningsKeepTheStoredOnes() { // W5
        var alertsWork = true
        serve { path, out ->
            when {
                !path.startsWith("/alerts") -> out.reply("200 OK", forecastJson)
                alertsWork -> out.reply("200 OK", alertsJson("Reifferscheid", "STURM"))
                else -> out.reply("500 Internal Server Error")
            }
        }
        repository().refresh(place)
        alertsWork = false
        now = now.plusSeconds(7_200)
        val update = repository().refresh(place)
        assertEquals(WeatherError.ServerError(500), update.alertsError)
        for (report in listOf(update.report!!, repository().last()!!)) {
            val summary = WeatherSummary.of(report, now)
            assertEquals(now, summary.forecastAt)
            val active = summary.warnings as WarningState.Active
            assertEquals("STURM", active.warnings.single().headline)
            assertEquals("zwei Stunden alt, es kann neue geben", false, active.current)
        }
    }

    @Test
    fun storedWarningComesBackAfterAVisitElsewhere() { // W5: A mit Warnung, B und wieder A ohne Warnantwort
        var alertsWork = true
        serve { path, out ->
            when {
                path.startsWith("/weather") -> out.reply("200 OK", forecastJson)
                alertsWork -> out.reply("200 OK", alertsJson(headlines = arrayOf("STURM")))
                else -> out.reply("500 Internal Server Error")
            }
        }
        val repository = repository()
        repository.refresh(place)
        alertsWork = false
        assertNull(repository.refresh(elsewhere).report!!.alerts)
        val back = repository.refresh(place)
        assertEquals(listOf("STURM"), back.report?.alerts?.value?.warnings?.map { it.headline })
        assertEquals(WeatherError.ServerError(500), back.alertsError)
    }

    /** Wie oben, aber zurück in A ist das Netz ganz weg: Die Warnung für A blieb ungezeigt, weil die Vorhersage für B neuer ist. */
    @Test
    fun storedWarningComesBackEvenWhenBothPartsFail() { // W5
        var working = setOf("/weather", "/alerts")
        serve { path, out ->
            when {
                working.none(path::startsWith) -> out.reply("500 Internal Server Error")
                path.startsWith("/weather") -> out.reply("200 OK", forecastJson)
                else -> out.reply("200 OK", alertsJson(headlines = arrayOf("STURM")))
            }
        }
        val repository = repository()
        repository.refresh(place)
        working = setOf("/weather")
        now = now.plusSeconds(600)
        repository.refresh(elsewhere)
        working = emptySet()
        val back = repository.refresh(place)
        assertEquals(place, back.report?.place)
        assertEquals(listOf("STURM"), back.report?.alerts?.value?.warnings?.map { it.headline })
        assertNull("die Vorhersage von anderswo gehört nicht dazu", back.report?.forecast)
    }

    @Test
    fun answersOfAnotherPlaceAreNotMixed() { // W7
        var alertsWork = true
        serve { path, out ->
            when {
                !path.startsWith("/alerts") -> out.reply("200 OK", forecastJson)
                alertsWork -> out.reply("200 OK", alertsJson("Reifferscheid"))
                else -> out.reply("500 Internal Server Error")
            }
        }
        repository().refresh(place)
        alertsWork = false
        now = now.plusSeconds(60)
        val update = repository().refresh(elsewhere)
        for (report in listOf(update.report!!, repository().last()!!)) {
            assertEquals(elsewhere, report.place)
            assertNull("Warnungen gehören zum alten Ort", report.alerts)
            assertEquals(WarningState.Unknown, WeatherSummary.of(report, now).warnings)
        }
    }

    @Test
    fun damagedStoreIsIgnored() { // W6
        serveBoth()
        repository().refresh(place)
        val alerts = File(temp.root, "alerts.txt")
        val good = alerts.readText()
        for (bad in listOf("", "v1 504 69", "v2" + good.drop(2), good.dropLast(10), "v1 9999 69 0\n{}", "\u0000\u0000")) {
            alerts.writeText(bad)
            val report = repository().last()!!
            assertNull(bad.take(20), report.alerts)
            assertEquals(1, report.forecast!!.value.hours.size)
        }
        File(temp.root, "forecast.txt").delete()
        assertNull(repository().last())
    }

    @Test
    fun unwritableFolderStillShowsTheAnswer() {
        serveBoth()
        val blocked = temp.newFile("datei-statt-ordner")
        val update = repository(blocked).refresh(place)
        assertEquals(1, update.report!!.forecast!!.value.hours.size)
        assertNull(repository(blocked).last())
    }

    /**
     * Um 14:05 gab es keine Warnung, um 14:25 kommt STURM, aber [breakStore] verhindert das Speichern. Gibt den Zustand
     * danach zurück: gleich, nach Neustart, nach gescheitertem Abruf.
     */
    private fun afterUnsavedWarning(second: ApproxPlace, breakStore: (File) -> Unit): Map<String, WarningState?> {
        var warn = false
        var online = true
        serve { path, out ->
            when {
                !online -> out.reply("500 Internal Server Error")
                path.startsWith("/alerts") -> out.reply("200 OK", if (warn) alertsJson("Reifferscheid", "STURM") else alertsJson())
                else -> out.reply("200 OK", forecastJson)
            }
        }
        val dir = temp.newFolder()
        fun state(report: WeatherReport?) = report?.let { WeatherSummary.of(it, now).warnings }
        val running = repository(dir)
        assertEquals(WarningState.None, state(running.refresh(place).report))
        breakStore(dir)
        warn = true
        now = now.plusSeconds(1_200)
        try {
            val shown = state(running.refresh(second).report) as WarningState.Active
            assertEquals("STURM", shown.warnings.single().headline)
            online = false
            return mapOf(
                "gleich danach" to state(running.last()),
                "nach Neustart" to state(repository(dir).last()),
                "Neustart, Abruf scheitert" to state(repository(dir).refresh(second).report),
                "Neustart, Abruf am ersten Ort scheitert" to state(repository(dir).refresh(place).report),
            )
        } finally {
            dir.setWritable(true)
        }
    }

    private fun assertNeverNoWarning(second: ApproxPlace, breakStore: (File) -> Unit) {
        for ((moment, state) in afterUnsavedWarning(second, breakStore)) {
            assertTrue("$moment: $state", state == null || state == WarningState.Unknown)
        }
    }

    /** Speicher voll: Das Schreiben beider Teile endet mit ENOSPC. */
    private fun fillDisk(dir: File) {
        for (part in WeatherStore.Part.entries) {
            Files.createSymbolicLink(File(dir, part.fileName + ".part").toPath(), File("/dev/full").toPath())
        }
    }

    /** Schreiben scheitert, und die Zwischendatei lässt sich nicht löschen. */
    private fun blockTemp(dir: File) {
        for (part in WeatherStore.Part.entries) assertTrue(File(dir, part.fileName + ".part/x").mkdirs())
    }

    /** Schreiben klappt, aber Umbenennen und Löschen scheitern (Zwischendatei und alte Datei). */
    private fun lockFolder(dir: File) {
        for (part in WeatherStore.Part.entries) File(dir, part.fileName + ".part").writeText("")
        assertTrue(dir.setWritable(false))
        assertFalse("läuft als root, der Test prüft nichts", File(dir, "probe").runCatching { createNewFile() }.getOrDefault(false))
    }

    @Test
    fun fullDiskNeverTurnsAWarningIntoNoWarning() = assertNeverNoWarning(place, ::fillDisk) // W5

    @Test
    fun fullDiskElsewhereNeverTurnsAWarningIntoNoWarning() = assertNeverNoWarning(elsewhere, ::fillDisk)

    @Test
    fun stuckTempFileNeverTurnsAWarningIntoNoWarning() = assertNeverNoWarning(place, ::blockTemp)

    @Test
    fun stuckTempFileElsewhereNeverTurnsAWarningIntoNoWarning() = assertNeverNoWarning(elsewhere, ::blockTemp)

    @Test
    fun failedRenameNeverTurnsAWarningIntoNoWarning() = assertNeverNoWarning(place, ::lockFolder)

    @Test
    fun failedRenameElsewhereNeverTurnsAWarningIntoNoWarning() = assertNeverNoWarning(elsewhere, ::lockFolder)

    @Test
    fun fullyLockedStoreIsNotTrustedWhileTheAppRuns() { // Grenze in W5: Nach einem Neustart ist die alte Datei nicht zu erkennen
        val states = afterUnsavedWarning(place) { dir ->
            assertTrue(File(dir, "alerts.txt").setWritable(false))
            lockFolder(dir)
        }
        assertEquals(WarningState.Unknown, states["gleich danach"])
    }

    @Test
    fun storeWorksAgainAfterAFailedSave() {
        serveBoth(alertsJson("Reifferscheid", "STURM"))
        val repository = repository()
        repository.refresh(place)
        fillDisk(temp.root)
        repository.refresh(place)
        assertNull(repository.last()!!.alerts)
        val update = repository.refresh(place) // der Verweis auf /dev/full ist weg, also ist wieder Platz
        assertEquals(update.report, repository.last())
        assertEquals("STURM", (WeatherSummary.of(repository.last()!!, now).warnings as WarningState.Active).warnings.single().headline)
    }
}
