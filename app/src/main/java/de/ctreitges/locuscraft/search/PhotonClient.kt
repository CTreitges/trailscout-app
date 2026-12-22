package de.ctreitges.locuscraft.search

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.concurrent.thread

/** Ergebnis einer Ortssuche; Fehler sind Werte, keine Ausnahmen (Bedrohungsmodell R17). */
sealed interface SearchResult {
    data class Hits(val places: List<Place>) : SearchResult

    /** Weniger als [SearchQuery.MIN_CHARS] Zeichen: es geht keine Anfrage raus. */
    data object TooShort : SearchResult

    /**
     * Verbindung kam nicht zustande oder riss ab (DNS, Aufbau, TLS). Ob das Gerät wirklich offline ist, weiß der Client
     * nicht — das entscheidet der Aufrufer am Netzstatus (TS-INTERNET).
     */
    data class NoConnection(val detail: String) : SearchResult

    /** Verbindung steht, aber der Server antwortet nicht in der Zeit (TS-INTERNET). */
    data class Timeout(val detail: String) : SearchResult

    /** Antwort mit anderem Status als 200, auch Umleitungen (werden nicht verfolgt, R11). */
    data class ServerError(val code: Int) : SearchResult

    /** Antwort zu groß oder kein lesbares GeoJSON (R12, R13). */
    data class BadResponse(val detail: String) : SearchResult
}

/** Was vom eingegebenen Text in die Anfrage geht (R14, R16). */
object SearchQuery {
    const val MIN_CHARS = 3
    const val MAX_CHARS = 200

    /**
     * Leerraum aller Art (auch geschützte Leerzeichen) zu einem Leerzeichen und außen weg, auf [MAX_CHARS] gekürzt,
     * ohne ein Surrogatpaar zu trennen; unter [MIN_CHARS] Zeichen ohne Leerzeichen `null` (/code-review PR #24).
     */
    fun normalize(text: String): String? {
        val spaced = text.map { if (it.isWhitespace()) ' ' else it }.joinToString("")
        val q = spaced.replace(Regex(" +"), " ").trim().take(MAX_CHARS)
            .let { if (it.isNotEmpty() && it.last().isHighSurrogate()) it.dropLast(1) else it }.trimEnd()
        return if (q.count { it != ' ' } < MIN_CHARS) null else q
    }
}

/**
 * Ortssuche bei Photon (Bedrohungsmodell R9, R11–R17). Die Anfrage enthält nur den Suchtext, `lang=de` und
 * `limit=10` — der Client kennt keinen Standort und hat dafür auch keinen Parameter. Nur HTTPS mit fester Adresse,
 * keine Umleitung, kein Cache, eigene Köpfe nur `User-Agent` und `Accept`; Antwort höchstens [maxBytes], [timeoutMs] je
 * Lesen und [totalMs] hart für die ganze Suche samt Namensauflösung und Aufbau. Blockiert; im Hintergrund aufrufen,
 * am besten mit `runInterruptible`: Wer den wartenden Thread unterbricht, trennt damit die Verbindung (TF-OFFLINE).
 *
 * Quelle: Photon `/api` (Context7: /komoot/photon — `q`, `lang`, `limit`; ohne `lat`/`lon` kein Positions-Bias),
 * Nutzungsregeln photon.komoot.io (sparsam, eigener User-Agent); `java.net.HttpURLConnection` wie im
 * Kachel-Download (`routing/files/TileDownloader.kt`).
 */
class PhotonClient(
    private val userAgent: String,
    private val baseUrl: String = BASE_URL,
    private val timeoutMs: Int = TIMEOUT_MS,
    private val maxBytes: Int = MAX_BYTES,
    private val totalMs: Int = TOTAL_MS,
) {
    fun search(text: String): SearchResult {
        val query = SearchQuery.normalize(text) ?: return SearchResult.TooShort
        val call = Call()
        val answer = FutureTask { request(query, call) }
        // Eigener Thread: Namensauflösung und Lesen lassen sich nicht unterbrechen, das Warten darauf schon.
        thread(isDaemon = true, name = "photon") { answer.run() }
        return try {
            answer.get(totalMs.toLong(), TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            call.cancel()
            SearchResult.Timeout("Suche dauert über $totalMs ms")
        } catch (e: InterruptedException) { // Suche geschlossen; runInterruptible macht daraus den Abbruch der Coroutine
            call.cancel()
            throw e
        } catch (e: ExecutionException) {
            // Auffangnetz (Review PR #24): keine Ausnahme beim Bauen oder Lesen darf die App beenden (R17) — auch keine
            // geprüfte wie URISyntaxException.
            SearchResult.BadResponse(e.cause.toString())
        }
    }

    /** Eine laufende Anfrage, die ein anderer Thread beenden kann. */
    private class Call {
        @Volatile
        var connection: HttpURLConnection? = null

        @Volatile
        var cancelled = false
            private set

        /** Trennt in einem eigenen Thread, weil `disconnect()` auf ein laufendes Lesen warten kann. */
        fun cancel() {
            cancelled = true
            connection?.let { thread(isDaemon = true, name = "photon-close") { it.disconnect() } }
        }
    }

    private fun request(query: String, call: Call): SearchResult {
        val conn = try {
            (requestUrl(baseUrl, query).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                useCaches = false
                connectTimeout = minOf(timeoutMs, CONNECT_TIMEOUT_MS)
                readTimeout = timeoutMs
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept", "application/json")
                call.connection = this
                connect()
            }
        } catch (e: SocketTimeoutException) {
            return SearchResult.Timeout(e.toString())
        } catch (e: IOException) {
            return SearchResult.NoConnection(e.toString())
        }
        try {
            if (call.cancelled) return SearchResult.Timeout("abgebrochen") // während des Aufbaus: nichts mehr schicken
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) return SearchResult.ServerError(code)
            if (conn.contentLengthLong > maxBytes) return SearchResult.BadResponse("zu groß: ${conn.contentLengthLong} Bytes")
            val body = ByteArrayOutputStream()
            conn.inputStream.use { input ->
                val buffer = ByteArray(BUFFER_BYTES)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    body.write(buffer, 0, n)
                    if (body.size() > maxBytes) return SearchResult.BadResponse("zu groß: über $maxBytes Bytes")
                }
            }
            return try {
                SearchResult.Hits(PhotonParser.parse(body.toString(Charsets.UTF_8)))
            } catch (e: JsonException) {
                SearchResult.BadResponse(e.message.orEmpty())
            }
        } catch (e: SocketTimeoutException) { // Server erreicht, Antwort bleibt aus
            return SearchResult.Timeout(e.toString())
        } catch (e: IOException) {
            return SearchResult.NoConnection(e.toString())
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        /** Öffentliche Instanz (Annahme: eigener Server erst, wenn der Besitzer es will). */
        const val BASE_URL = "https://photon.komoot.io/api"

        const val MAX_BYTES = 256 * 1024

        /** Verbindungsaufbau; gemessen unter 0,3 s. */
        private const val CONNECT_TIMEOUT_MS = 15_000

        /**
         * Ganze Suche, hart: danach wird getrennt (TF-OFFLINE, vorher im schlimmsten Fall rund 105 s). photon.komoot.io
         * brauchte am 09.12.2026 28–39 s (TS-INTERNET), am 22.12.2026 rund 0,1 s. Ist der Dienst wieder so langsam,
         * endet die Suche mit [SearchResult.Timeout]; Orte findet dann die Suche ohne Internet (Paket `offline`).
         */
        internal const val TOTAL_MS = 30_000

        /** Warten auf Daten je Lesen; länger als [TOTAL_MS] wartet ohnehin niemand. */
        internal const val TIMEOUT_MS = TOTAL_MS
        private const val BUFFER_BYTES = 16 * 1024

        /** Die ganze Anfrage: Basis + kodierter Suchtext + feste Parameter — sonst nichts (R9, R14). */
        fun requestUrl(base: String, query: String): URL =
            URI(base + "?q=" + URLEncoder.encode(query, Charsets.UTF_8) + "&lang=de&limit=" + PhotonParser.MAX_HITS).toURL()
    }
}
