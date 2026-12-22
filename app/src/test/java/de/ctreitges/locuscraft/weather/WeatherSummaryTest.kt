package de.ctreitges.locuscraft.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

/** Auswertung für die Wetterseite: Tagesblöcke und was über Warnungen gesagt werden darf (Bedrohungsmodell W4, W5). */
class WeatherSummaryTest {
    private val place = ApproxPlace(504, 69)

    /** Deutsche Ortszeit, z. B. `at("2026-12-22T14:05")`. */
    private fun at(local: String): Instant = LocalDateTime.parse(local).atZone(GERMAN_TIME).toInstant()

    private val fetched = at("2026-12-22T05:00")

    /** Stundenwerte ab Mitternacht des 22.12. für drei Tage plus die letzte Mitternacht, wie sie der Dienst liefert. */
    private fun hours(change: (LocalDateTime, ForecastHour) -> ForecastHour? = { _, h -> h }): Forecast {
        val start = LocalDate.of(2026, 12, 22).atStartOfDay()
        return Forecast((0L..72L).mapNotNull { i ->
            val local = start.plusHours(i)
            change(local, ForecastHour(local.atZone(GERMAN_TIME).toInstant(), 5.0, 0.0, 10, 20.0))
        })
    }

    private fun summary(forecast: Forecast, now: Instant) =
        WeatherSummary.of(WeatherReport(place, Fetched(forecast, fetched), null), now)

    private fun warning(headline: String, severity: Severity = Severity.MINOR, onset: String = "2026-12-22T00:00", expires: String? = "2026-12-22T18:00") =
        WeatherWarning(headline, "Text", null, severity, at(onset), expires?.let { at(it) })

    private fun state(alerts: Alerts, now: Instant) =
        WeatherSummary.of(WeatherReport(place, null, Fetched(alerts, fetched)), now).warnings

    private fun alerts(vararg warnings: WeatherWarning, unreadable: Int = 0) = Alerts(warnings.toList(), "Reifferscheid", "Ahrweiler", unreadable)

    // --- Tagesblöcke ---

    @Test
    fun threeDaysGiveNineBlocksWithTheirOwnValues() {
        val forecast = hours { t, h ->
            when (t) {
                LocalDateTime.parse("2026-12-22T06:00") -> h.copy(temperature = -2.0) // Beginn des Vormittags
                LocalDateTime.parse("2026-12-22T09:00") -> h.copy(rainMm = 1.5, rainChance = 80, gustKmh = 61.0)
                LocalDateTime.parse("2026-12-22T10:00") -> h.copy(rainMm = 0.5)
                LocalDateTime.parse("2026-12-22T11:00") -> h.copy(temperature = 7.5)
                else -> h
            }
        }
        val blocks = summary(forecast, fetched).blocks
        assertEquals(9, blocks.size)
        assertEquals(
            WeatherBlock(LocalDate.of(2026, 12, 22), 0, DayPart.MORNING, -2.0, 7.5, 2.0, 80, 61.0, incomplete = false),
            blocks[0],
        )
        assertEquals(
            WeatherBlock(LocalDate.of(2026, 12, 24), 2, DayPart.EVENING, 5.0, 5.0, 0.0, 10, 20.0, incomplete = false),
            blocks[8],
        )
    }

    @Test
    fun rainBelongsToTheHourBeforeTheTimestamp() { // Stempel 12 Uhr = Regen von 11 bis 12 Uhr = Vormittag
        val forecast = hours { t, h ->
            when (t) {
                LocalDateTime.parse("2026-12-22T06:00") -> h.copy(rainMm = 9.0) // fiel vor 6 Uhr
                LocalDateTime.parse("2026-12-22T12:00") -> h.copy(rainMm = 3.0)
                LocalDateTime.parse("2026-12-23T00:00") -> h.copy(rainMm = 4.0, gustKmh = 70.0)
                else -> h
            }
        }
        val today = summary(forecast, fetched).blocks.take(3)
        assertEquals(listOf(3.0, 0.0, 4.0), today.map { it.rainMm })
        assertEquals("Sturm vor Mitternacht gehört zum Abend", 70.0, today[2].gustKmh!!, 0.0)
    }

    @Test
    fun rainSumHasOneDecimal() { // dreimal 0.1 ergab 0.30000000000000004 (Live-Probe: 0.6000000000000001)
        assertEquals(0.3, summary(hours { t, h -> if (t.hour in 7..9) h.copy(rainMm = 0.1) else h }, fetched).blocks[0].rainMm!!, 0.0)
    }

    @Test
    fun pastHoursNoLongerCount() {
        val forecast = hours { t, h -> if (t == LocalDateTime.parse("2026-12-22T13:00")) h.copy(rainMm = 8.0, gustKmh = 90.0) else h }
        val first = summary(forecast, at("2026-12-22T14:05")).blocks.first()
        assertEquals(DayPart.AFTERNOON, first.part)
        assertEquals("der Schauer ist vorbei", 0.0, first.rainMm!!, 0.0)
        assertEquals(20.0, first.gustKmh!!, 0.0)
    }

    @Test
    fun dayChangeMovesTodayForward() { // Abruf am 22., gelesen am 23.: „heute“ ist der 23.
        val forecast = hours { t, h -> if (t.toLocalDate() == LocalDate.of(2026, 12, 23)) h.copy(temperature = 9.0) else h }
        val before = summary(forecast, at("2026-12-22T23:59")).blocks.first()
        assertEquals(LocalDate.of(2026, 12, 22) to DayPart.EVENING, before.day to before.part)

        val after = summary(forecast, at("2026-12-23T00:00")).blocks
        assertEquals(listOf(0, 0, 0, 1, 1, 1), after.map { it.daysAhead })
        assertEquals(LocalDate.of(2026, 12, 23), after.first().day)
        assertEquals(9.0, after.first().maxTemperature!!, 0.0)

        assertEquals(emptyList<WeatherBlock>(), summary(forecast, at("2026-12-26T08:00")).blocks)
    }

    @Test
    fun missingHoursAreMarkedInsteadOfLookingDry() {
        val gap = LocalDateTime.parse("2026-12-22T08:00")
        val nullRain = summary(hours { t, h -> if (t == gap) h.copy(rainMm = null) else h }, fetched).blocks
        assertEquals(listOf(true, false, false), nullRain.take(3).map { it.incomplete })
        assertTrue(summary(hours { t, h -> if (t == gap) null else h }, fetched).blocks[0].incomplete)
        val nothing = summary(hours { _, h -> h.copy(temperature = null, rainMm = null, rainChance = null, gustKmh = null) }, fetched).blocks[0]
        assertEquals(listOf(null, null, null, null), listOf(nothing.maxTemperature, nothing.rainMm, nothing.rainChance, nothing.gustKmh))
    }

    @Test
    fun clockChangeDaysKeepTheirBlocks() { // 28.03.2027: Tag mit 23 Stunden
        val start = at("2027-03-28T00:00")
        val forecast = Forecast((0L..23L).map { ForecastHour(start.plusSeconds(it * 3600), it.toDouble(), 1.0, 0, 10.0) })
        val blocks = summary(forecast, start).blocks
        assertEquals(listOf(6.0, 6.0, 6.0), blocks.map { it.rainMm })
        assertEquals("6 Uhr Sommerzeit ist die fünfte Stunde", 5.0, blocks[0].minTemperature!!, 0.0)
        assertTrue(blocks.none { it.incomplete })
    }

    // --- Warnungen ---

    @Test
    fun noWarningIsOnlySaidForAFreshAnswer() {
        assertEquals(WarningState.None, state(alerts(), fetched))
        assertEquals(WarningState.None, state(alerts(), fetched.plusSeconds(3_600)))
    }

    @Test
    fun oldAnswerDoesNotSayNoWarning() {
        assertEquals(WarningState.Unknown, state(alerts(), fetched.plusSeconds(3_601)))
        assertEquals("Uhr zurückgestellt", WarningState.Unknown, state(alerts(), fetched.minusSeconds(60)))
    }

    @Test
    fun answerWithoutMunicipalityDoesNotSayNoWarning() {
        assertEquals(WarningState.Unknown, state(BrightSkyParser.alerts("""{"alerts":[],"location":null}"""), fetched))
    }

    @Test
    fun severalWarningsWorstFirst() {
        val state = state(
            alerts(
                warning("FROST"),
                warning("STURM später", Severity.SEVERE, onset = "2026-12-22T12:00"),
                warning("GEWITTER", Severity.SEVERE, onset = "2026-12-22T08:00"),
                warning("ohne Stufe", Severity.UNKNOWN),
            ),
            fetched,
        ) as WarningState.Active
        assertEquals(listOf("GEWITTER", "STURM später", "FROST", "ohne Stufe"), state.warnings.map { it.headline })
        assertTrue(state.current)
    }

    @Test
    fun expiredWarningDisappears() {
        val both = alerts(warning("kurz", expires = "2026-12-22T05:30"), warning("lang", expires = "2026-12-22T18:00"))
        assertEquals(listOf("lang"), (state(both, at("2026-12-22T05:30")) as WarningState.Active).warnings.map { it.headline })
        assertEquals("alte Antwort, abgelaufen: unbekannt", WarningState.Unknown, state(both, at("2026-12-22T18:00")))
    }

    @Test
    fun warningWithoutEndStaysForADay() {
        val open = alerts(warning("offen", expires = null))
        assertTrue(state(open, at("2026-12-23T04:59")) is WarningState.Active)
        assertEquals(WarningState.Unknown, state(open, at("2026-12-23T05:00")))
    }

    @Test
    fun unreadableWarningIsNeverNoWarning() {
        val good = """{"headline_de":"WARNUNG","description_de":"","severity":"moderate","onset":"2026-12-22T00:00:00+01:00","expires":null}"""
        val bad = listOf(
            "7", "{}",
            good.replace("\"WARNUNG\"", "null"),
            good.replace("2026-12-22T00:00:00+01:00", "gestern"),
            good.replace("\"expires\":null", "\"expires\":\"bald\""),
        )
        for (entry in bad) {
            val only = BrightSkyParser.alerts("""{"alerts":[$entry],"location":null}""")
            assertEquals(entry, WarningState.Unknown, state(only, fetched))
            val mixed = state(BrightSkyParser.alerts("""{"alerts":[$entry,$good]}"""), fetched) as WarningState.Active
            assertEquals(entry, listOf("WARNUNG"), mixed.warnings.map { it.headline })
            assertEquals(entry, false, mixed.current)
        }
        val many = BrightSkyParser.alerts("""{"alerts":[${List(60) { good }.joinToString(",")}]}""")
        assertEquals("mehr als die Grenze zählt als unlesbar", 50 to 10, many.warnings.size to many.unreadable)
    }

    @Test
    fun testWarningsOfTheServiceAreIgnored() {
        val json = """{"alerts":[{"status":"test","headline_de":"PROBE","description_de":"","onset":"2026-12-22T00:00:00+01:00"}],"location":{"name":"Adenau"}}"""
        assertEquals(WarningState.None, state(BrightSkyParser.alerts(json), fetched))
    }

    @Test
    fun warningTextKeepsLinesButNoControlCharacters() { // Aufbau wie die echte Antwort vom 22.12.2026
        val json = """{"alerts":[{"status":"actual","severity":"extreme","headline_de":"Amtliche WARNUNG\u202e vor GLÄTTE",""" +
            """"description_de":"Es besteht  Glättegefahr.\u0007\n","instruction_de":"Hinweis auf: Rutschgefahr. \nHandlungsempfehlungen: \n\nVerhalten anpassen",""" +
            """"onset":"2026-12-22T00:00:00+01:00","expires":"2026-12-22T10:00:00+01:00"}],""" +
            """"location":{"name":"Gemeinde Reifferscheid","name_short":"Reifferscheid","district":"Ahrweiler"}}"""
        val parsed = BrightSkyParser.alerts(json)
        assertEquals("Reifferscheid" to "Ahrweiler", parsed.municipality to parsed.district)
        assertEquals(
            WeatherWarning(
                "Amtliche WARNUNG vor GLÄTTE",
                "Es besteht Glättegefahr.",
                "Hinweis auf: Rutschgefahr.\nHandlungsempfehlungen:\nVerhalten anpassen",
                Severity.EXTREME,
                at("2026-12-22T00:00"),
                at("2026-12-22T10:00"),
            ),
            parsed.warnings.single(),
        )
        val long = BrightSkyParser.alerts(json.replace("Glättegefahr", "x".repeat(9_000))).warnings.single().description
        assertEquals(BrightSkyParser.MAX_TEXT to true, long.length to long.endsWith("…"))
    }

    @Test
    fun impossibleNumbersBecomeUnknown() {
        val hour = BrightSkyParser.forecast(
            """{"weather":[{"timestamp":"2026-12-22T07:00:00+01:00","temperature":999,"precipitation":-1,"precipitation_probability":101,"wind_gust_speed":"stark"},""" +
                """{"timestamp":"kaputt","temperature":1}]}""",
        ).hours.single()
        assertEquals(ForecastHour(at("2026-12-22T07:00"), null, null, null, null), hour)
        assertNull(BrightSkyParser.alerts("""{"alerts":[]}""").municipality)
    }
}
