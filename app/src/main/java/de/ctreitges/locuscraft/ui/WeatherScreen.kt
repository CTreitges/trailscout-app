package de.ctreitges.locuscraft.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.ui.components.ScreenBackHandler
import de.ctreitges.locuscraft.ui.components.TsPrimaryButton
import de.ctreitges.locuscraft.ui.components.TsTopBar
import de.ctreitges.locuscraft.ui.theme.TsDimens
import de.ctreitges.locuscraft.ui.theme.ts
import de.ctreitges.locuscraft.weather.DayPart
import de.ctreitges.locuscraft.weather.GERMAN_TIME
import de.ctreitges.locuscraft.weather.Severity
import de.ctreitges.locuscraft.weather.WarningState
import de.ctreitges.locuscraft.weather.WeatherBlock
import de.ctreitges.locuscraft.weather.WeatherSummary
import de.ctreitges.locuscraft.weather.WeatherWarning
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

/** Takt für Uhrzeit und Gegend. Kurz, damit nach der Rückkehr bald die neue Position gilt; abgefragt wird nur der Speicher. */
private const val TICK_MS = 5_000L

/**
 * Wetterseite (A14): Warnungen oben, darunter die Tagesblöcke, „Wetter holen“ fest unten. [here] liefert die jetzige
 * Gegend und wird laufend gefragt. [visible]: Kommt die App wieder nach vorn, gelten sofort die neue Uhrzeit und Gegend,
 * sonst stünde „keine Warnung“ kurz länger da als erlaubt.
 */
@Composable
fun WeatherScreen(
    weather: WeatherController,
    here: () -> WeatherSpot?,
    visible: Boolean,
    modifier: Modifier = Modifier,
    clock: () -> Instant = Instant::now,
) {
    ScreenBackHandler(onBack = weather::close)
    var now by remember { mutableStateOf(clock()) }
    LaunchedEffect(visible) {
        if (!visible) return@LaunchedEffect
        while (true) {
            weather.look(here())
            now = clock()
            delay(TICK_MS)
        }
    }
    // Eine Antwort kann neuer sein als der letzte Takt: Sie darf nicht aus der Zukunft kommen.
    val report = weather.report
    val time = remember(now, report) { maxOf(now, clock()) }
    val summary = remember(report, time) { report?.let { WeatherSummary.of(it, time) } }
    val scroll = rememberScrollState()
    Column(modifier.fillMaxSize()) {
        TsTopBar(stringResource(R.string.help_name_weather), onBack = weather::close, help = HelpPlace.WEATHER)
        Column(
            Modifier.weight(1f).fillMaxWidth().scrollbar(scroll).verticalScroll(scroll)
                .padding(horizontal = TsDimens.screenPadding, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(TsDimens.itemSpacing),
        ) {
            if (weather.placeMissing) Notice(stringResource(R.string.wui_place_missing), R.drawable.ic_error, MaterialTheme.colorScheme.error)
            val attempt = weather.lastAttempt
            if (summary == null) {
                attempt?.alerts?.let { ProblemNotice(it, forWarnings = true) }
                attempt?.forecast?.takeIf { it != attempt.alerts }?.let { ProblemNotice(it, forWarnings = false) }
                Text(stringResource(R.string.wui_intro), style = MaterialTheme.typography.bodyLarge)
            } else {
                if (weather.isElsewhere) {
                    val name = summary.municipality ?: stringResource(R.string.wui_elsewhere_unnamed)
                    Notice(stringResource(R.string.wui_elsewhere, name), R.drawable.ic_warning, MaterialTheme.ts.warning)
                }
                Warnings(summary, attempt?.alerts, weather, time)
                HorizontalDivider()
                Forecast(summary, attempt?.forecast?.takeIf { it != attempt.alerts }, time)
                HorizontalDivider()
            }
            About(weather.spot)
        }
        TsPrimaryButton(
            stringResource(if (weather.loading) R.string.wui_loading else R.string.help_name_weather_get),
            onClick = weather::fetch,
            enabled = !weather.loading,
            modifier = Modifier.fillMaxWidth().padding(horizontal = TsDimens.screenPadding, vertical = 8.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

@Composable
private fun Warnings(summary: WeatherSummary, problem: WeatherProblem?, weather: WeatherController, now: Instant) {
    val state = summary.warnings
    val stand = summary.alertsAt?.let { moment(it, now) }
    SectionTitle(stringResource(R.string.wui_warnings))
    Place(summary)
    when {
        state is WarningState.Active -> {
            state.warnings.forEach { WarningCard(it, now) }
            if (stand != null) Announced(stringResource(R.string.wui_as_of, stand))
            if (!weather.isHere) UnknownHere(weather.spot) else if (!state.current) Notice(stringResource(R.string.wui_warnings_maybe_more), R.drawable.ic_warning, MaterialTheme.ts.warning)
        }
        // „Keine Warnung“ einer anderen oder früheren Gegend sagt nichts über hier (W5).
        state == WarningState.None && weather.isHere && stand != null -> Announced(stringResource(R.string.wui_warnings_none, stand))
        else -> {
            UnknownHere(weather.spot)
            if (stand != null) Text(stringResource(R.string.wui_last_answer, stand), style = MaterialTheme.typography.bodyLarge)
        }
    }
    problem?.let { ProblemNotice(it, forWarnings = true) }
}

/** Weder Warnung noch Entwarnung für hier; liegt es am Standort, steht der Grund dabei. */
@Composable
private fun UnknownHere(spot: WeatherSpot?) {
    val unknown = stringResource(R.string.wui_warnings_unknown)
    val reason = when (spot?.source) {
        SpotSource.LOCATION -> null
        SpotSource.OLD_LOCATION -> stringResource(R.string.wui_here_old)
        SpotSource.MAP, null -> stringResource(R.string.wui_here_unknown)
    }
    Notice(if (reason == null) unknown else "$unknown $reason", R.drawable.ic_warning, MaterialTheme.ts.warning)
}

/** Die Gemeinde kommt aus der Antwort: Durch die Rundung kann es die Nachbargemeinde sein. */
@Composable
private fun Place(summary: WeatherSummary) {
    val name = summary.municipality ?: return
    val district = summary.district
    val text = if (district == null) stringResource(R.string.wui_place, name) else stringResource(R.string.wui_place_district, name, district)
    Text(text, style = MaterialTheme.typography.titleMedium.hyphenated())
}

@Composable
private fun WarningCard(warning: WeatherWarning, now: Instant) {
    val severe = warning.severity >= Severity.SEVERE
    val container = if (severe) MaterialTheme.colorScheme.errorContainer else MaterialTheme.ts.warningContainer
    val content = if (severe) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.ts.onWarningContainer
    var expanded by rememberSaveable(warning.headline, warning.onset.toEpochMilli()) { mutableStateOf(false) }
    Surface(color = container, contentColor = content, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(painterResource(R.drawable.ic_warning), contentDescription = null, modifier = Modifier.size(24.dp))
                    Text(stringResource(warning.severity.label()), style = MaterialTheme.typography.labelLarge.hyphenated(), modifier = Modifier.weight(1f))
                }
                Text(warning.headline, style = MaterialTheme.typography.titleMedium.hyphenated())
                val from = moment(warning.onset, now)
                Text(
                    warning.expires?.let { stringResource(R.string.wui_valid, from, moment(it, now)) }
                        ?: stringResource(R.string.wui_valid_open, from),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            if (expanded) {
                if (warning.description.isNotEmpty()) Text(warning.description, style = MaterialTheme.typography.bodyLarge.hyphenated())
                warning.instruction?.let { Text(it, style = MaterialTheme.typography.bodyLarge.hyphenated()) }
            }
            if (warning.description.isNotEmpty() || warning.instruction != null) {
                TextButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.heightIn(min = TsDimens.minTouch),
                    colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current),
                ) { Text(stringResource(if (expanded) R.string.wui_warning_less else R.string.wui_warning_more)) }
            }
        }
    }
}

private fun Severity.label(): Int = when (this) {
    Severity.UNKNOWN -> R.string.wui_level_unknown
    Severity.MINOR -> R.string.wui_level_1
    Severity.MODERATE -> R.string.wui_level_2
    Severity.SEVERE -> R.string.wui_level_3
    Severity.EXTREME -> R.string.wui_level_4
}

@Composable
private fun Forecast(summary: WeatherSummary, problem: WeatherProblem?, now: Instant) {
    val at = summary.forecastAt
    SectionTitle(stringResource(R.string.wui_forecast))
    if (at != null) Text(stringResource(R.string.wui_as_of, moment(at, now)), style = MaterialTheme.typography.bodyLarge)
    problem?.let { ProblemNotice(it, forWarnings = false) }
    if (summary.blocks.isEmpty()) {
        Text(
            stringResource(if (at == null) R.string.wui_forecast_none else R.string.wui_forecast_over),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
    summary.blocks.groupBy { it.day }.forEach { (day, blocks) ->
        val name = when (blocks.first().daysAhead) {
            0 -> stringResource(R.string.wui_today)
            1 -> stringResource(R.string.wui_tomorrow)
            else -> WEEKDAY.format(day)
        }
        Text(
            stringResource(R.string.wui_day, name, DAY.format(day)),
            style = MaterialTheme.typography.titleLarge.hyphenated(),
            modifier = Modifier.semantics { heading() },
        )
        blocks.forEach { Block(it) }
    }
}

@Composable
private fun Block(block: WeatherBlock) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(block.part.label()), style = MaterialTheme.typography.titleMedium.hyphenated())
            Text(temperature(block), style = MaterialTheme.typography.bodyLarge)
            Text(rain(block), style = MaterialTheme.typography.bodyLarge.hyphenated())
            Text(
                block.gustKmh?.let { stringResource(R.string.wui_gusts, it.roundToInt()) } ?: stringResource(R.string.wui_gusts_unknown),
                style = MaterialTheme.typography.bodyLarge,
            )
            if (block.incomplete) Text(stringResource(R.string.wui_incomplete), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

private fun DayPart.label(): Int = when (this) {
    DayPart.MORNING -> R.string.wui_morning
    DayPart.AFTERNOON -> R.string.wui_afternoon
    DayPart.EVENING -> R.string.wui_evening
}

@Composable
private fun temperature(block: WeatherBlock): String {
    val min = block.minTemperature?.roundToInt()
    val max = block.maxTemperature?.roundToInt()
    return when {
        min == null || max == null -> stringResource(R.string.wui_temperature_unknown)
        min == max -> stringResource(R.string.wui_temperature_one, min)
        else -> stringResource(R.string.wui_temperature, min, max)
    }
}

/** „Kein Niederschlag“ steht nur da, wenn alle Stunden vorliegen und keine eine Wahrscheinlichkeit nennt. */
@Composable
private fun rain(block: WeatherBlock): String {
    val mm = block.rainMm ?: return stringResource(R.string.wui_rain_unknown)
    val chance = block.rainChance ?: 0
    val amount = String.format(Locale.GERMANY, "%.1f", mm)
    return when {
        chance > 0 -> stringResource(R.string.wui_rain_chance, amount, chance)
        mm > 0 || block.incomplete -> stringResource(R.string.wui_rain, amount)
        else -> stringResource(R.string.wui_rain_none)
    }
}

/** Was verschickt wird, steht vor dem ersten Abruf da und bleibt danach stehen. */
@Composable
private fun About(spot: WeatherSpot?) {
    if (spot != null) {
        val text = when (spot.source) {
            SpotSource.LOCATION -> R.string.wui_spot_location
            SpotSource.OLD_LOCATION -> R.string.wui_spot_old
            SpotSource.MAP -> R.string.wui_spot_map
        }
        Text(stringResource(text), style = MaterialTheme.typography.bodyLarge)
    }
    listOf(R.string.wui_privacy, R.string.wui_no_alarm, R.string.wui_source).forEach {
        Text(stringResource(it), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge.hyphenated(), modifier = Modifier.semantics { heading() })
}

/** Ergebnis eines Abrufs, wird nach dem laufenden Satz vorgelesen. */
@Composable
private fun Announced(text: String) {
    Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

/**
 * Fehler des letzten Abrufs. Kein `TsMessageBar`: Der ließe sich schließen, dann stünde eine alte „keine Warnung“ ohne
 * ihren Fehler da (W5).
 */
@Composable
private fun ProblemNotice(problem: WeatherProblem, forWarnings: Boolean) {
    val text = when (problem) {
        WeatherProblem.NO_CONNECTION -> R.string.wui_problem_offline
        WeatherProblem.SLOW -> R.string.wui_problem_slow
        WeatherProblem.FAILED -> if (forWarnings) R.string.wui_problem_warnings else R.string.wui_problem_forecast
        WeatherProblem.NOT_COVERED -> R.string.wui_problem_not_covered
    }
    Notice(stringResource(text), R.drawable.ic_error, MaterialTheme.colorScheme.error)
}

@Composable
private fun Notice(text: String, @DrawableRes icon: Int, tint: Color) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
    }
}

private val TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY)
private val DAY = DateTimeFormatter.ofPattern("d.M.", Locale.GERMANY)
private val WEEKDAY = DateTimeFormatter.ofPattern("EEEE", Locale.GERMANY)

/** Zeitpunkt in deutscher Zeit: heute nur die Uhrzeit, gestern und morgen mit dem Wort, sonst mit Datum. */
@Composable
private fun moment(at: Instant, now: Instant): String {
    val local = at.atZone(GERMAN_TIME)
    val time = TIME.format(local)
    return when (ChronoUnit.DAYS.between(now.atZone(GERMAN_TIME).toLocalDate(), local.toLocalDate())) {
        0L -> time
        -1L -> stringResource(R.string.wui_time_yesterday, time)
        1L -> stringResource(R.string.wui_time_tomorrow, time)
        else -> stringResource(R.string.wui_time_date, DAY.format(local), time)
    }
}
