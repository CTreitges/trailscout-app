package de.ctreitges.locuscraft.routing.files

import de.ctreitges.locuscraft.routing.TileName
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/** Ergebnis eines Kachel-Downloads; Fehler sind Werte, keine Ausnahmen. */
sealed interface TileDownload {
    data class Done(val file: File, val bytes: Long) : TileDownload

    /** brouter.de hat für dieses Gebiet keine Daten (404, z. B. nur Meer). */
    data object NotAvailable : TileDownload

    /** Zu wenig Platz: [neededBytes] inklusive Reserve, [freeBytes] frei. */
    data class NoSpace(val neededBytes: Long, val freeBytes: Long) : TileDownload

    /** Antwort ohne Größe oder über der Obergrenze (Bedrohungsmodell R8). */
    data class BadSize(val contentLength: Long) : TileDownload

    /** Verbindung gar nicht erst zustande gekommen (kein Netz, Server weg). */
    data class NoConnection(val detail: String) : TileDownload

    /** Verbindung mittendrin abgerissen oder weniger/mehr Bytes als angekündigt; nichts gespeichert. */
    data class Interrupted(val receivedBytes: Long, val expectedBytes: Long, val detail: String) : TileDownload

    /** Unerwartete Antwort, z. B. Umleitung (wird nicht verfolgt, R7) oder Serverfehler. */
    data class HttpError(val code: Int) : TileDownload

    /** Nicht ablegbar (Speicher voll oder Umbenennen der Temp-Datei fehlgeschlagen); nichts gespeichert. */
    data class WriteFailed(val detail: String) : TileDownload

    data object Cancelled : TileDownload
}

/**
 * Lädt Routingkacheln von brouter.de in [segmentDir] (Bedrohungsmodell R5, R7, R8):
 * - nur geprüfte Kachelnamen, URL aus dem Namen gebaut, Dateiname nie aus der Antwort;
 * - nur HTTPS mit fester Adresse, Umleitungen werden nicht verfolgt;
 * - Größe aus `Content-Length` Pflicht und höchstens [maxBytes]; freier Platz vorher geprüft;
 * - Download in `<Name>.rd5.part`, Größe gegen `Content-Length`, erst dann umbenennen — abgebrochene Downloads
 *   hinterlassen keine halbe Kachel, eine vorhandene alte Kachel bleibt bis zum Erfolg nutzbar.
 *
 * Ein Objekt je Download (Review PR #14: so geht ein frühes [cancel] nicht verloren). Blockiert; im Hintergrund
 * aufrufen. [cancel] bricht von einem anderen Thread ab, auch während des Verbindungsaufbaus: Android trennt per
 * `disconnect()` die Verbindung sofort; wo die Plattform ein hängendes Lesen nicht unterbricht (JDK), endet es
 * spätestens nach dem Lese-Zeitlimit, und das Ergebnis ist trotzdem [TileDownload.Cancelled].
 *
 * Quelle: Server-Antwort brouter.de vom 01.12.2026 (`200`, `Content-Length: 183094016`, `404` für leere Gebiete);
 * `java.net.HttpURLConnection` (JDK: `instanceFollowRedirects`, `contentLengthLong`, `disconnect`).
 */
class TileDownloader(
    private val segmentDir: File,
    private val urlFor: (String) -> URL = ::officialUrl,
    private val usableSpace: (File) -> Long = File::getUsableSpace,
    private val maxBytes: Long = MAX_BYTES,
    private val readTimeoutMs: Int = READ_TIMEOUT_MS,
) {
    @Volatile
    private var connection: HttpURLConnection? = null

    @Volatile
    private var cancelled = false

    /** [onProgress] bekommt geladene und erwartete Bytes, höchstens etwa einmal je Prozent. */
    fun download(name: String, onProgress: (Long, Long) -> Unit = { _, _ -> }): TileDownload {
        require(TileName.isValid(name)) { "ungültiger Kachelname" }
        if (cancelled) return TileDownload.Cancelled
        val part = File(segmentDir, name + PART_SUFFIX)
        val target = File(segmentDir, name + SUFFIX)
        val conn = try {
            (urlFor(name).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = readTimeoutMs
                connection = this // vor connect(), damit cancel() auch den Aufbau trennt
                connect()
            }
        } catch (e: IOException) {
            connection = null
            return if (cancelled) TileDownload.Cancelled else TileDownload.NoConnection(e.toString())
        }
        var received = 0L
        var expected = -1L
        try {
            val code = conn.responseCode
            if (cancelled) return TileDownload.Cancelled
            when (code) {
                HttpURLConnection.HTTP_OK -> Unit
                HttpURLConnection.HTTP_NOT_FOUND -> return TileDownload.NotAvailable
                else -> return TileDownload.HttpError(code)
            }
            expected = conn.contentLengthLong
            if (expected <= 0 || expected > maxBytes) return TileDownload.BadSize(expected)
            val needed = expected + RESERVE_BYTES
            val free = usableSpace(segmentDir)
            if (free < needed) return TileDownload.NoSpace(needed, free)

            val step = maxOf(expected / 100, 1)
            var nextReport = 0L
            conn.inputStream.use { input ->
                val file = try {
                    part.outputStream()
                } catch (e: IOException) {
                    return TileDownload.WriteFailed(e.toString())
                }
                file.use { output ->
                    val buffer = ByteArray(BUFFER_BYTES)
                    while (!cancelled) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        received += n
                        if (received > expected) break // Server schickt mehr als angekündigt → unten verworfen
                        try {
                            output.write(buffer, 0, n)
                        } catch (e: IOException) { // Speicher voll: noch einmal laden hilft nicht, anders als beim Abriss
                            return TileDownload.WriteFailed(e.toString())
                        }
                        if (received >= nextReport) {
                            onProgress(received, expected)
                            nextReport = received + step
                        }
                    }
                }
            }
            if (cancelled) return TileDownload.Cancelled
            if (received != expected) return TileDownload.Interrupted(received, expected, "Größe passt nicht")
            if (!part.renameTo(target)) return TileDownload.WriteFailed("Umbenennen nach ${target.name} fehlgeschlagen")
            onProgress(received, expected)
            return TileDownload.Done(target, received)
        } catch (e: IOException) {
            return when {
                cancelled -> TileDownload.Cancelled
                received == 0L && expected < 0 -> TileDownload.NoConnection(e.toString())
                else -> TileDownload.Interrupted(received, expected, e.toString())
            }
        } finally {
            connection = null
            conn.disconnect()
            part.delete() // nach Erfolg schon umbenannt, sonst Rest verwerfen
        }
    }

    /** Bricht einen laufenden Download ab; [download] liefert dann [TileDownload.Cancelled]. */
    fun cancel() {
        cancelled = true
        connection?.disconnect()
    }

    companion object {
        const val SUFFIX = ".rd5"
        const val PART_SUFFIX = ".rd5.part"

        /** Feste Quelle (R7); nur der Kachelname kommt dazu. */
        const val BASE_URL = "https://brouter.de/brouter/segments4/"

        /** Größte Kachel heute ≈ 450 MB; 1 GB als Obergrenze gegen kaputte Antworten (R8). */
        const val MAX_BYTES = 1_000_000_000L

        /** So viel bleibt nach dem Download mindestens frei, damit das Handy weiterläuft. */
        const val RESERVE_BYTES = 100_000_000L

        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 20_000
        private const val BUFFER_BYTES = 64 * 1024

        fun officialUrl(name: String): URL {
            require(TileName.isValid(name)) { "ungültiger Kachelname" }
            return URI(BASE_URL + name + SUFFIX).toURL()
        }
    }
}
