package de.ctreitges.locuscraft.weather

import de.ctreitges.locuscraft.search.JsonException
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.time.LocalDate

/** Antwort einer Abfrage: gelesener Wert mit dem Originaltext zum Speichern, oder der Fehler. */
sealed interface WeatherAnswer<out T> {
    data class Ok<T>(val value: T, val body: String) : WeatherAnswer<T>
    data class Failed(val error: WeatherError) : WeatherAnswer<Nothing>
}

/**
 * Wetter und amtliche Warnungen von Bright Sky (Bedrohungsmodell W1–W4, W8, W9). Der Client kennt nur [ApproxPlace],
 * nie den genauen Standort. Feste HTTPS-Adresse, keine Umleitung, kein Cache, eigene Köpfe nur `User-Agent` und
 * `Accept`, Größe und Zeit begrenzt. Blockiert; im Hintergrund aufrufen.
 *
 * Quelle: https://api.brightsky.dev/openapi.json (`/weather`, `/alerts`); Aufbau wie `search/PhotonClient.kt`.
 */
class BrightSkyClient(
    private val userAgent: String,
    private val baseUrl: String = BASE_URL,
    private val timeoutMs: Int = TIMEOUT_MS,
    private val maxBytes: Int = MAX_BYTES,
    private val totalMs: Int = TOTAL_MS,
) {
    /** Stundenwerte für [today] und die zwei Tage danach. */
    fun forecast(place: ApproxPlace, today: LocalDate): WeatherAnswer<Forecast> =
        fetch(BrightSkyParser::forecast) { forecastUrl(baseUrl, place, today) }

    /** Warnungen für die Gemeinde am gerundeten Ort. */
    fun alerts(place: ApproxPlace): WeatherAnswer<Alerts> {
        val answer = fetch(BrightSkyParser::alerts) { alertsUrl(baseUrl, place) }
        // „Requested position is not covered by the DWD“ (Probe 22.12.2026, Luxemburg)
        val notCovered = answer == WeatherAnswer.Failed(WeatherError.ServerError(HttpURLConnection.HTTP_NOT_FOUND))
        return if (notCovered) WeatherAnswer.Failed(WeatherError.NotCovered) else answer
    }

    private fun <T> fetch(parse: (String) -> T, url: () -> URL): WeatherAnswer<T> = try {
        val body = read(url())
        WeatherAnswer.Ok(parse(body), body)
    } catch (e: Refused) {
        WeatherAnswer.Failed(e.error)
    } catch (e: SocketTimeoutException) {
        WeatherAnswer.Failed(WeatherError.Timeout(e.toString()))
    } catch (e: IOException) {
        WeatherAnswer.Failed(WeatherError.NoConnection(e.toString()))
    } catch (e: JsonException) {
        WeatherAnswer.Failed(WeatherError.BadResponse(e.message.orEmpty()))
    } catch (e: Exception) { // Auffangnetz: Eine fremde Antwort darf die App nie beenden (W4). Nicht suspend.
        WeatherAnswer.Failed(WeatherError.BadResponse(e.toString()))
    }

    private class Refused(val error: WeatherError) : Exception()

    private fun read(url: URL): String {
        val deadline = System.nanoTime() + totalMs * 1_000_000L
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.connectTimeout = minOf(timeoutMs, CONNECT_TIMEOUT_MS)
            conn.readTimeout = timeoutMs
            conn.setRequestProperty("User-Agent", userAgent)
            conn.setRequestProperty("Accept", "application/json")
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw Refused(WeatherError.ServerError(code))
            if (conn.contentLengthLong > maxBytes) throw tooLarge()
            val body = ByteArrayOutputStream()
            conn.inputStream.use { input ->
                val buffer = ByteArray(BUFFER_BYTES)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    body.write(buffer, 0, n)
                    if (body.size() > maxBytes) throw tooLarge()
                    if (System.nanoTime() > deadline) throw Refused(WeatherError.Timeout("Antwort dauert über $totalMs ms"))
                }
            }
            return body.toString(Charsets.UTF_8)
        } finally {
            conn.disconnect()
        }
    }

    private fun tooLarge() = Refused(WeatherError.BadResponse("zu groß: über $maxBytes Bytes"))

    companion object {
        const val BASE_URL = "https://api.brightsky.dev"

        /** Drei Tage Wetter waren am 22.12.2026 rund 31 KB. */
        const val MAX_BYTES = 1024 * 1024
        private const val TIMEOUT_MS = 15_000
        private const val CONNECT_TIMEOUT_MS = 10_000

        /** Ganze Anfrage, geprüft beim Lesen des Inhalts; davor gelten Aufbau- und Lese-Zeitlimit. */
        private const val TOTAL_MS = 25_000
        private const val BUFFER_BYTES = 16 * 1024

        /** `last_date` = Mitternacht nach dem dritten Tag: Dieser Wert enthält noch den Regen von 23 bis 24 Uhr. */
        internal fun forecastUrl(base: String, place: ApproxPlace, today: LocalDate): URL =
            URI("$base/weather?${position(place)}&date=$today&last_date=${today.plusDays(FORECAST_DAYS)}").toURL()

        internal fun alertsUrl(base: String, place: ApproxPlace): URL = URI("$base/alerts?${position(place)}").toURL()

        private fun position(place: ApproxPlace) = "lat=${place.latText}&lon=${place.lonText}&tz=${GERMAN_TIME.id}"
    }
}

/** Heute und zwei Tage danach. */
internal const val FORECAST_DAYS = 3L
