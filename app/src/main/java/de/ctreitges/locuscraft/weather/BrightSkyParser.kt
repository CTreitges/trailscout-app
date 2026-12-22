package de.ctreitges.locuscraft.weather

import de.ctreitges.locuscraft.search.JsonException
import de.ctreitges.locuscraft.search.JsonReader
import java.time.DateTimeException
import java.time.Instant
import java.time.OffsetDateTime

/**
 * Liest die Antworten von Bright Sky als untrusted Daten (Bedrohungsmodell W4, W5). Unmögliche Zahlen gelten als
 * unbekannt. Ist die Antwort als Ganzes unbrauchbar, gibt es [JsonException].
 *
 * Quelle: https://api.brightsky.dev/openapi.json (Version 2.2.12) und echte Antworten vom 22.12.2026.
 */
object BrightSkyParser {
    /** Vier Tage; angefragt sind drei. */
    private const val MAX_HOURS = 96
    private const val MAX_WARNINGS = 50
    private const val MAX_NAME = 80
    internal const val MAX_TEXT = 4_000

    fun forecast(json: String): Forecast {
        val entries = root(json)["weather"] as? List<*> ?: throw JsonException("keine weather-Liste")
        val hours = entries.asSequence().mapNotNull { hour(it as? Map<*, *>) }.distinctBy { it.time }.take(MAX_HOURS)
            .sortedBy { it.time }.toList()
        if (hours.isEmpty()) throw JsonException("keine lesbare Stunde")
        return Forecast(hours)
    }

    fun alerts(json: String): Alerts {
        val root = root(json)
        val entries = (root["alerts"] as? List<*> ?: throw JsonException("keine alerts-Liste"))
            .filterNot { (it as? Map<*, *>)?.get("status") == "test" } // Probewarnung des DWD, keine echte
        val warnings = entries.take(MAX_WARNINGS).mapNotNull { warning(it as? Map<*, *>) }
        val location = root["location"] as? Map<*, *>
        return Alerts(
            warnings = warnings,
            municipality = cleanText(location?.get("name_short") as? String ?: location?.get("name") as? String, MAX_NAME),
            district = cleanText(location?.get("district") as? String, MAX_NAME),
            unreadable = entries.size - warnings.size,
        )
    }

    private fun root(json: String) = JsonReader.parse(json) as? Map<*, *> ?: throw JsonException("kein Objekt")

    private fun hour(entry: Map<*, *>?): ForecastHour? {
        val time = time(entry?.get("timestamp")) ?: return null
        fun number(key: String, range: ClosedFloatingPointRange<Double>) = (entry?.get(key) as? Double)?.takeIf { it in range }
        return ForecastHour(
            time = time,
            temperature = number("temperature", -60.0..60.0),
            rainMm = number("precipitation", 0.0..500.0),
            rainChance = number("precipitation_probability", 0.0..100.0)?.toInt(),
            gustKmh = number("wind_gust_speed", 0.0..400.0),
        )
    }

    private fun warning(entry: Map<*, *>?): WeatherWarning? {
        val headline = cleanText(entry?.get("headline_de") as? String, MAX_TEXT) ?: return null
        val onset = time(entry?.get("onset")) ?: return null
        // Fehlt das Ende, ist es offen. Steht dort etwas Unlesbares, ist der ganze Eintrag unlesbar.
        val expires = entry?.get("expires")?.let { time(it) ?: return null }
        return WeatherWarning(
            headline = headline,
            description = cleanText(entry?.get("description_de") as? String, MAX_TEXT).orEmpty(),
            instruction = cleanText(entry?.get("instruction_de") as? String, MAX_TEXT),
            severity = SEVERITIES[entry?.get("severity")] ?: Severity.UNKNOWN,
            onset = onset,
            expires = expires,
        )
    }

    private val SEVERITIES = mapOf<Any?, Severity>(
        "minor" to Severity.MINOR,
        "moderate" to Severity.MODERATE,
        "severe" to Severity.SEVERE,
        "extreme" to Severity.EXTREME,
    )

    private fun time(raw: Any?): Instant? = try {
        (raw as? String)?.let { OffsetDateTime.parse(it).toInstant() }
    } catch (_: DateTimeException) {
        null
    }

    /**
     * Zeilen bleiben erhalten (die Hinweise des DWD sind Listen); Steuerzeichen, unsichtbare Format-Zeichen wie
     * Richtungsmarken und einzelne Surrogate fallen weg. Höchstens [max] Zeichen, `null` für leeren Text.
     */
    private fun cleanText(raw: String?, max: Int): String? {
        if (raw == null) return null
        val out = StringBuilder()
        raw.codePoints().forEach { cp ->
            when {
                cp == '\n'.code -> out.append('\n')
                Character.isWhitespace(cp) || Character.isSpaceChar(cp) -> out.append(' ')
                cp in 0xD800..0xDFFF || Character.isISOControl(cp) || Character.getType(cp) == Character.FORMAT.toInt() -> Unit
                else -> out.appendCodePoint(cp)
            }
        }
        val text = out.lines().map { it.replace(SPACES, " ").trim() }.filter { it.isNotEmpty() }.joinToString("\n")
        if (text.length <= max) return text.ifEmpty { null }
        val cut = text.take(max - 1)
        return (if (cut.last().isHighSurrogate()) cut.dropLast(1) else cut).trimEnd() + "…"
    }

    private val SPACES = Regex(" +")
}
