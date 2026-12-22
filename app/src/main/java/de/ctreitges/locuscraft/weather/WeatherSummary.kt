package de.ctreitges.locuscraft.weather

import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** Tagesblöcke in deutscher Zeit; [endHour] 24 = Mitternacht. */
enum class DayPart(val startHour: Int, val endHour: Int) { MORNING(6, 12), AFTERNOON(12, 18), EVENING(18, 24) }

/**
 * Wetter eines Tagesblocks. Im laufenden Block zählen nur die Stunden, die noch kommen. [daysAhead]: 0 = heute.
 * [rainMm] ist die Summe, [rainChance] und [gustKmh] sind der höchste Stundenwert. [incomplete]: Für mindestens eine
 * Stunde fehlen Regen oder Böen, die Werte können also zu niedrig sein.
 */
data class WeatherBlock(
    val day: LocalDate,
    val daysAhead: Int,
    val part: DayPart,
    val minTemperature: Double?,
    val maxTemperature: Double?,
    val rainMm: Double?,
    val rainChance: Int?,
    val gustKmh: Double?,
    val incomplete: Boolean,
)

/** Was die App über Warnungen sagen darf (Bedrohungsmodell W5). */
sealed interface WarningState {
    /**
     * Gültige oder angekündigte Warnungen, schwerste zuerst. [current] `false`: Es kann inzwischen weitere geben, weil
     * die Antwort alt oder zum Teil unlesbar ist.
     */
    data class Active(val warnings: List<WeatherWarning>, val current: Boolean) : WarningState

    /** Frische, vollständig lesbare Antwort ohne Warnung. Nur dann darf „keine Warnung“ dastehen. */
    data object None : WarningState

    /** Keine, alte oder unlesbare Antwort: weder Warnung noch Entwarnung. */
    data object Unknown : WarningState
}

/** Alles für die Wetterseite; [forecastAt] und [alertsAt] sind die Abrufzeiten für „Stand …“. */
data class WeatherSummary(
    val warnings: WarningState,
    val blocks: List<WeatherBlock>,
    val municipality: String?,
    val district: String?,
    val forecastAt: Instant?,
    val alertsAt: Instant?,
) {
    companion object {
        /** So lange gilt eine Antwort ohne Warnung als aktuell. */
        val FRESH: Duration = Duration.ofMinutes(60)

        /** Eine Warnung ohne genanntes Ende verschwindet spätestens so lange nach dem Abruf. */
        private val OPEN_END: Duration = Duration.ofHours(24)

        /** Wertet [report] zum Zeitpunkt [now] aus; „heute“ richtet sich nach [now], nicht nach dem Abruf. */
        fun of(report: WeatherReport, now: Instant): WeatherSummary = WeatherSummary(
            warnings = warnings(report.alerts, now),
            blocks = report.forecast?.value?.let { blocks(it, now) }.orEmpty(),
            municipality = report.alerts?.value?.municipality,
            district = report.alerts?.value?.district,
            forecastAt = report.forecast?.at,
            alertsAt = report.alerts?.at,
        )

        private fun warnings(alerts: Fetched<Alerts>?, now: Instant): WarningState {
            if (alerts == null) return WarningState.Unknown
            val valid = alerts.value.warnings.filter { now < (it.expires ?: (alerts.at + OPEN_END)) }
                .sortedWith(compareByDescending<WeatherWarning> { it.severity }.thenBy { it.onset })
            val age = Duration.between(alerts.at, now)
            // Negatives Alter: Die Uhr wurde verstellt, das Alter ist unbekannt. Ohne Gemeinde in der Antwort steht nicht fest,
            // dass der DWD dort überhaupt warnt.
            val current = !age.isNegative && age <= FRESH && alerts.value.unreadable == 0 && alerts.value.municipality != null
            return when {
                valid.isNotEmpty() -> WarningState.Active(valid, current)
                current -> WarningState.None
                else -> WarningState.Unknown
            }
        }

        private fun blocks(forecast: Forecast, now: Instant): List<WeatherBlock> {
            val byTime = forecast.hours.associateBy { it.time }
            val today = now.atZone(GERMAN_TIME).toLocalDate()
            return (0 until FORECAST_DAYS.toInt()).flatMap { ahead ->
                DayPart.entries.mapNotNull { block(byTime, today, ahead, it, now) }
            }
        }

        private fun block(byTime: Map<Instant, ForecastHour>, today: LocalDate, ahead: Int, part: DayPart, now: Instant): WeatherBlock? {
            val day = today.plusDays(ahead.toLong())
            val start = day.atStartOfDay(GERMAN_TIME).withHour(part.startHour).toInstant()
            // Regen und Böen gelten für die Stunde vor dem Zeitstempel: Vormittag 6–12 Uhr = Stempel 7 bis 12 Uhr.
            val times = (1..part.endHour - part.startHour).map { start + Duration.ofHours(it.toLong()) }.filter { it > now }
            val hours = times.mapNotNull { byTime[it] }
            if (hours.isEmpty()) return null
            val temperatures = (hours + listOfNotNull(byTime[start]?.takeIf { start > now })).mapNotNull { it.temperature }
            val rain = hours.mapNotNull { it.rainMm }
            val gusts = hours.mapNotNull { it.gustKmh }
            return WeatherBlock(
                day = day,
                daysAhead = ahead,
                part = part,
                minTemperature = temperatures.minOrNull(),
                maxTemperature = temperatures.maxOrNull(),
                rainMm = if (rain.isEmpty()) null else Math.round(rain.sum() * 10) / 10.0, // Messwerte haben eine Nachkommastelle
                rainChance = hours.mapNotNull { it.rainChance }.maxOrNull(),
                gustKmh = gusts.maxOrNull(),
                incomplete = rain.size < times.size || gusts.size < times.size,
            )
        }
    }
}
