package de.ctreitges.locuscraft.weather

import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/** Der DWD warnt nur für Deutschland; Tage und Tagesblöcke gelten darum immer in deutscher Zeit. */
internal val GERMAN_TIME: ZoneId = ZoneId.of("Europe/Berlin")

/**
 * Ungefähre Gegend in ganzen Zehntelgrad (rund 11 × 7 km). Etwas Genaueres kann der Typ nicht enthalten, darum nimmt
 * der Wetterabruf nur ihn an (Bedrohungsmodell W1).
 */
data class ApproxPlace(val latTenths: Int, val lonTenths: Int) {
    init {
        require(latTenths in -900..900 && lonTenths in -1800..1800) { "außerhalb der Erde" }
    }

    val latText get() = decimal(latTenths)
    val lonText get() = decimal(lonTenths)

    companion object {
        /** Rundet auf 0,1°; `null`, wenn die Koordinaten ungültig sind. */
        fun of(lat: Double, lon: Double): ApproxPlace? =
            if (lat in -90.0..90.0 && lon in -180.0..180.0) ApproxPlace((lat * 10).roundToInt(), (lon * 10).roundToInt()) else null

        /** Immer mit Punkt, unabhängig von der Sprache des Geräts. */
        private fun decimal(tenths: Int) = (if (tenths < 0) "-" else "") + abs(tenths) / 10 + "." + abs(tenths) % 10
    }
}

/**
 * Stundenwert der Vorhersage. [rainMm], [gustKmh] und [rainChance] gelten für die Stunde VOR [time], [temperature] (°C)
 * für den Zeitpunkt selbst. `null` = der Dienst nennt keinen brauchbaren Wert.
 */
data class ForecastHour(
    val time: Instant,
    val temperature: Double?,
    val rainMm: Double?,
    val rainChance: Int?,
    val gustKmh: Double?,
)

data class Forecast(val hours: List<ForecastHour>)

/** Warnstufen des DWD, aufsteigend; [UNKNOWN], wenn die Antwort keine bekannte Stufe nennt. */
enum class Severity { UNKNOWN, MINOR, MODERATE, SEVERE, EXTREME }

/** Amtliche Warnung mit dem deutschen Originaltext des DWD. */
data class WeatherWarning(
    val headline: String,
    val description: String,
    val instruction: String?,
    val severity: Severity,
    val onset: Instant,
    val expires: Instant?,
)

/**
 * Warnungen für die Gemeinde [municipality] im Kreis [district]. [unreadable] zählt Einträge, die da waren, aber nicht
 * lesbar sind: Dann darf nirgends „keine Warnung“ stehen (W5).
 */
data class Alerts(
    val warnings: List<WeatherWarning>,
    val municipality: String?,
    val district: String?,
    val unreadable: Int = 0,
)

/** Warum ein Abruf scheiterte; Fehler sind Werte, keine Ausnahmen (W9). */
sealed interface WeatherError {
    /** Verbindung kam nicht zustande oder riss ab. Ob das Gerät offline ist, prüft der Aufrufer am Netzstatus. */
    data class NoConnection(val detail: String) : WeatherError
    data class Timeout(val detail: String) : WeatherError
    data class ServerError(val code: Int) : WeatherError
    data class BadResponse(val detail: String) : WeatherError

    /** Der Ort liegt außerhalb des Gebiets, für das der DWD warnt (Ausland). */
    data object NotCovered : WeatherError
}

/** Ein Teil der Antwort mit dem Zeitpunkt seines Abrufs. */
data class Fetched<out T>(val value: T, val at: Instant)

/** Letzte bekannte Antworten für [place]; ein Teil fehlt, wenn er für diesen Ort nie ankam. */
data class WeatherReport(val place: ApproxPlace, val forecast: Fetched<Forecast>?, val alerts: Fetched<Alerts>?)
