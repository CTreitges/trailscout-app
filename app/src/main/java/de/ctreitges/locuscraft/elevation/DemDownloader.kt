package de.ctreitges.locuscraft.elevation

import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.zip.GZIPInputStream
import java.util.zip.ZipException

/** Ergebnis eines Höhendaten-Downloads; Fehler sind Werte, keine Ausnahmen. Nur [Done] hinterlässt eine neue Datei. */
sealed interface DemDownload {
    data class Done(val file: File) : DemDownload

    /** Für dieses Gebiet gibt es keine Datei (404). */
    data object NotAvailable : DemDownload

    /** Zu wenig Platz: [neededBytes] inklusive Reserve, [freeBytes] frei. */
    data class NoSpace(val neededBytes: Long, val freeBytes: Long) : DemDownload

    /** Antwort ohne Größe oder über der Obergrenze (Bedrohungsmodell E4). */
    data class BadSize(val contentLength: Long) : DemDownload

    /** Vollständig geladen, aber nicht entpackbar oder entpackt nicht genau [DemTile.HGT_BYTES] groß (E4, E5). */
    data class Damaged(val detail: String) : DemDownload

    /** Verbindung gar nicht erst zustande gekommen (kein Netz, Server weg). */
    data class NoConnection(val detail: String) : DemDownload

    /** Verbindung mittendrin abgerissen. */
    data class Interrupted(val receivedBytes: Long, val expectedBytes: Long, val detail: String) : DemDownload

    /** Unerwartete Antwort, z. B. Umleitung (wird nicht verfolgt, E3) oder Serverfehler. */
    data class HttpError(val code: Int) : DemDownload

    /** Schreiben oder Umbenennen gescheitert, z. B. Speicher unterwegs vollgelaufen (E6). */
    data class WriteFailed(val detail: String) : DemDownload

    data object Cancelled : DemDownload
}

/**
 * Lädt ein Höhengebiet nach [demDir] und entpackt es dabei (Bedrohungsmodell E1–E9). Muster: `TileDownloader`; anders ist
 * nur, dass die Datei gepackt kommt: Sie wird beim Laden in `<Name>.hgt.part` entpackt, muss genau
 * [DemTile.HGT_BYTES] groß sein und wird erst dann umbenannt. Eine vorhandene Datei bleibt bis zum Erfolg nutzbar.
 *
 * Ein Objekt je Download. Blockiert; im Hintergrund aufrufen. [cancel] bricht von einem anderen Thread ab.
 *
 * Quelle: Server-Antwort vom 22.12.2026 (`200`, `Content-Length: 7919797`, `Content-Type: application/x-gzip`, ohne
 * `Content-Encoding`; `404` für unbekannte Namen); `java.util.zip.GZIPInputStream` (prüft CRC und Länge am Ende).
 */
class DemDownloader(
    private val demDir: File,
    private val urlFor: (String) -> URL = ::officialUrl,
    private val usableSpace: (File) -> Long = File::getUsableSpace,
    private val readTimeoutMs: Int = READ_TIMEOUT_MS,
) {
    @Volatile
    private var connection: HttpURLConnection? = null

    @Volatile
    private var cancelled = false

    /** [onProgress] bekommt geladene und erwartete (gepackte) Bytes, höchstens etwa einmal je Prozent. */
    fun download(name: String, onProgress: (Long, Long) -> Unit = { _, _ -> }): DemDownload {
        require(DemTile.isValid(name)) { "ungültiger Gebietsname" }
        if (cancelled) return DemDownload.Cancelled
        val conn = try {
            (urlFor(name).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = readTimeoutMs
                // Android entpackt sonst unter Umständen selbst und meldet dann keine Content-Length.
                setRequestProperty("Accept-Encoding", "identity")
                connection = this // vor connect(), damit cancel() auch den Aufbau trennt
                connect()
            }
        } catch (e: IOException) {
            connection = null
            return if (cancelled) DemDownload.Cancelled else DemDownload.NoConnection(e.toString())
        }
        val part = File(demDir, name + DemTile.PART_SUFFIX)
        try {
            val code = try {
                conn.responseCode
            } catch (e: IOException) {
                return if (cancelled) DemDownload.Cancelled else DemDownload.NoConnection(e.toString())
            }
            val result = when (code) {
                HttpURLConnection.HTTP_OK -> receive(conn, part, File(demDir, name + DemTile.SUFFIX), onProgress)
                HttpURLConnection.HTTP_NOT_FOUND -> DemDownload.NotAvailable
                else -> DemDownload.HttpError(code)
            }
            return if (cancelled && result !is DemDownload.Done) DemDownload.Cancelled else result
        } finally {
            connection = null
            conn.disconnect()
            part.delete() // nach Erfolg schon umbenannt, sonst Rest verwerfen
        }
    }

    private fun receive(conn: HttpURLConnection, part: File, target: File, onProgress: (Long, Long) -> Unit): DemDownload {
        val expected = conn.contentLengthLong
        if (expected <= 0 || expected > MAX_PACKED_BYTES) return DemDownload.BadSize(expected)
        val needed = DemTile.HGT_BYTES + RESERVE_BYTES
        val free = usableSpace(demDir)
        if (free < needed) return DemDownload.NoSpace(needed, free)

        var received = 0L
        var unpacked = 0L
        try {
            val counting = CountingStream(conn.inputStream, expected) { received = it }
            GZIPInputStream(counting, BUFFER_BYTES).use { input ->
                val output = try {
                    part.outputStream()
                } catch (e: IOException) {
                    return DemDownload.WriteFailed(e.toString())
                }
                output.use {
                    val buffer = ByteArray(BUFFER_BYTES)
                    var nextReport = 0L
                    while (!cancelled) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        unpacked += n
                        if (unpacked > DemTile.HGT_BYTES) return DemDownload.Damaged("entpackt zu groß")
                        try {
                            output.write(buffer, 0, n)
                        } catch (e: IOException) {
                            return DemDownload.WriteFailed(e.toString())
                        }
                        if (received >= nextReport) {
                            onProgress(received, expected)
                            nextReport = received + maxOf(expected / 100, 1)
                        }
                    }
                }
            }
        } catch (e: ZipException) {
            return DemDownload.Damaged(e.toString())
        } catch (e: StackOverflowError) {
            // GZIPInputStream ruft sich für jedes leere Teilarchiv selbst auf; Tausende davon beendeten sonst die App.
            return DemDownload.Damaged("zu viele leere Teilarchive")
        } catch (e: IOException) {
            // Alles angekommen und trotzdem zu Ende: Das Archiv selbst ist abgeschnitten.
            return if (received >= expected) DemDownload.Damaged(e.toString()) else DemDownload.Interrupted(received, expected, e.toString())
        }
        if (cancelled) return DemDownload.Cancelled
        // GZIPInputStream verschluckt Fehler hinter dem ersten Teilarchiv, darum hier noch einmal.
        if (received > expected) return DemDownload.Damaged("mehr Bytes als angekündigt")
        if (unpacked != DemTile.HGT_BYTES) return DemDownload.Damaged("entpackt $unpacked statt ${DemTile.HGT_BYTES} Bytes")
        if (!part.renameTo(target)) return DemDownload.WriteFailed("Umbenennen nach ${target.name} fehlgeschlagen")
        onProgress(expected, expected)
        return DemDownload.Done(target)
    }

    /** Bricht einen laufenden Download ab; [download] liefert dann [DemDownload.Cancelled]. */
    fun cancel() {
        cancelled = true
        connection?.disconnect()
    }

    /**
     * Zählt die gepackten Bytes aus dem Netz, für Fortschritt und „abgerissen oder kaputt?“, und bricht ab, sobald mehr
     * als die angekündigten [limit] ankommen (E4): `Content-Length` bindet eine stückweise gesendete Antwort nicht.
     */
    private class CountingStream(input: InputStream, private val limit: Long, private val onCount: (Long) -> Unit) : FilterInputStream(input) {
        private var count = 0L

        override fun read(): Int = super.read().also { if (it >= 0) add(1) }

        override fun read(b: ByteArray, off: Int, len: Int): Int =
            super.read(b, off, len).also { if (it > 0) add(it) }

        private fun add(bytes: Int) {
            count += bytes
            onCount(count)
            if (count > limit) throw IOException("mehr als $limit Bytes")
        }
    }

    companion object {
        /** Feste Quelle (E3); nur der Gebietsname kommt dazu. */
        const val BASE_URL = "https://elevation-tiles-prod.s3.amazonaws.com/skadi/"

        /** Entpackt sind es immer 25,9 MB; gepackt kann eine richtige Datei kaum größer sein (E4). */
        const val MAX_PACKED_BYTES = 30_000_000L

        /** So viel bleibt nach dem Entpacken mindestens frei, damit das Handy weiterläuft (E6). */
        const val RESERVE_BYTES = 100_000_000L

        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 20_000
        private const val BUFFER_BYTES = 64 * 1024

        fun officialUrl(name: String): URL {
            require(DemTile.isValid(name)) { "ungültiger Gebietsname" }
            return URI(BASE_URL + name.take(3) + "/" + name + DemTile.SUFFIX + ".gz").toURL()
        }
    }
}
