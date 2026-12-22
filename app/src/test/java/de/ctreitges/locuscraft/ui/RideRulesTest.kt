package de.ctreitges.locuscraft.ui

import de.ctreitges.locuscraft.guide.NavState
import de.ctreitges.locuscraft.location.LocationAccess
import de.ctreitges.locuscraft.navigation.GuidanceView
import de.ctreitges.locuscraft.recording.LiveValues
import de.ctreitges.locuscraft.recording.RecordingProblem
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

/** Große Anzeige (Audit A11): welche Zahlen dort stehen und welcher Hinweis vorgeht. */
class RideRulesTest {
    private val noon = 1_800_014_400_000L // 15.01.2027, 12:00 UTC
    private val fix = CompassFix(GeoPoint(50.2, 6.8), accuracyM = 5f, speedMps = 18 / 3.6, altitudeM = 500.4)
    private val live = RecordingUi.Active(LiveValues(65 * 60_000L, 12_340.0), paused = false, waitingForGps = false)
    private val route = GuidanceView(
        isTrack = false, title = null, line = emptyList(), lineVersion = 0, nextTurn = null,
        remainingM = 2300.0, remainingS = 2100.0, off = false, offsetM = 3.0, rerouting = false, beeline = null,
        finished = false, waitingForFix = false,
    )

    private fun input(
        recording: RecordingUi = live,
        fix: CompassFix? = this.fix,
        ageMs: Long = 1_000,
        view: GuidanceView? = null,
        access: LocationAccess = LocationAccess.PRECISE,
        locationOn: Boolean = true,
        nowMillis: Long = noon,
        noGps: Boolean = false,
    ) = RideInput(nowMillis, recording, 321.6, fix, ageMs, view?.let { NavState(it, noGps) }, access, locationOn)

    private fun shown(input: RideInput) = RideRules.values(input, ZoneOffset.UTC).associate { it.field to it.number }

    private fun speed(kmh: Double) = shown(input(fix = fix.copy(speedMps = kmh / 3.6)))[RideField.SPEED]

    @Test
    fun recordingShowsSixValues() {
        val expected = listOf(
            RideValue(RideField.SPEED, "18", "km/h"), RideValue(RideField.DISTANCE, "12,34", "km"),
            RideValue(RideField.TIME, "1:05", "Std."), RideValue(RideField.ALTITUDE, "500", "m"),
            RideValue(RideField.ASCENT, "322", "m"), RideValue(RideField.CLOCK, "12:00"),
        )
        assertEquals(expected, RideRules.values(input(), ZoneOffset.UTC))
    }

    @Test
    fun navigationShowsRestAndArrivalInstead() {
        val values = shown(input(view = route))
        assertEquals(6, values.size)
        assertEquals("2,3", values[RideField.REMAINING])
        assertEquals("12:35", values[RideField.ARRIVAL])
        assertTrue(RideField.DISTANCE !in values && RideField.TIME !in values)
    }

    /** Einem Track folgen: keine Restzeit, also keine erfundene Ankunft, sondern weiter die Zeit unterwegs. */
    @Test
    fun trackWithoutRemainingTimeKeepsTheTimeUnderway() {
        val values = shown(input(view = route.copy(isTrack = true, remainingS = null)))
        assertEquals("1:05", values[RideField.TIME])
        assertTrue(RideField.ARRIVAL !in values)
    }

    @Test
    fun arrivedShowsTheTourAgain() {
        val arrived = input(view = route.copy(finished = true))
        assertEquals("12,34", shown(arrived)[RideField.DISTANCE])
        assertEquals(RideNotice.Arrived(isTrack = false), RideRules.notice(arrived))
    }

    @Test
    fun standingStillShowsZeroInsteadOfFlicker() {
        assertEquals("0", speed(0.0))
        assertEquals("0", speed(0.94))
        assertEquals("1,0", speed(1.01))
        assertEquals("4,8", speed(4.8))
        assertEquals("10", speed(9.96))
        assertEquals("24", speed(24.4))
    }

    /** Kein altes Tempo und keine alte Höhe im Tunnel; Strecke und Zeit der Tour bleiben. */
    @Test
    fun oldPositionHidesSpeedAndHeight() {
        val values = shown(input(ageMs = OLD))
        assertNull(values[RideField.SPEED])
        assertNull(values[RideField.ALTITUDE])
        assertEquals("12,34", values[RideField.DISTANCE])
        assertEquals(RideNotice.Searching, RideRules.notice(input(ageMs = OLD)))
    }

    @Test
    fun withoutRecordingOnlySpeedHeightAndClockAreLeft() {
        assertEquals(setOf(RideField.SPEED, RideField.ALTITUDE, RideField.CLOCK), shown(input(RecordingUi.Idle)).keys)
    }

    @Test
    fun noticeNamesWhatMattersMost() {
        fun problem(p: RecordingProblem) = live.copy(problem = p)
        val off = route.copy(off = true, offsetM = 80.0)
        assertNull(RideRules.notice(input()))
        assertEquals(RideNotice.Problem(RecordingProblem.STANDS), RideRules.notice(input(problem(RecordingProblem.STANDS), ageMs = OLD)))
        assertEquals(RideNotice.NoPermission, RideRules.notice(input(fix = null, access = LocationAccess.NONE, locationOn = false)))
        assertEquals(RideNotice.LocationOff, RideRules.notice(input(fix = null, ageMs = OLD, locationOn = false)))
        assertEquals(RideNotice.OffRoute(off), RideRules.notice(input(live.copy(paused = true), view = off)))
        assertEquals(RideNotice.Paused, RideRules.notice(input(live.copy(paused = true, problem = RecordingProblem.STORAGE_LOW))))
        assertEquals(RideNotice.Problem(RecordingProblem.STORAGE_LOW), RideRules.notice(input(problem(RecordingProblem.STORAGE_LOW))))
    }

    /** Alle Lagen: Ein Wert, der eine Position braucht, steht nur da, solange sie höchstens 30 s alt ist. */
    @Test
    fun noOldValueLooksCurrentInAnySituation() {
        for (access in LocationAccess.entries) for (on in listOf(true, false)) for (recording in listOf(live, RecordingUi.Idle))
            for (view in listOf(null, route)) for (age in listOf(1_000L, LIMIT, LIMIT + 1, OLD)) {
                val input = input(recording, ageMs = age, view = view, access = access, locationOn = on, nowMillis = noon + age)
                val case = "$access an=$on zeichnetAuf=${recording != RecordingUi.Idle} navigiert=${view != null} Alter=$age"
                val values = shown(input)
                val fromPosition = listOf(RideField.SPEED, RideField.ALTITUDE) +
                    if (view != null) listOf(RideField.REMAINING, RideField.ARRIVAL) else emptyList()
                fromPosition.forEach { field ->
                    assertTrue("$case: $field fehlt", field in values)
                    assertEquals("$case: $field = ${values[field]}", age <= LIMIT, values[field] != null)
                }
                if (age > LIMIT) assertNotNull("$case: kein Hinweis", RideRules.notice(input))
            }
    }

    /** Der Fall aus der Prüfung: nur „ungefähr“ erlaubt, keine Aufzeichnung, letzte Position vor 14 min mit 33 km/h. */
    @Test
    fun approximateSpeedIsGoneLongBeforeTheMapDeadline() {
        val old = input(RecordingUi.Idle, fix.copy(speedMps = 33 / 3.6), ageMs = OLD, access = LocationAccess.APPROXIMATE)
        assertNull(shown(old)[RideField.SPEED])
        assertNull(shown(old)[RideField.ALTITUDE])
        assertEquals(RideNotice.ApproximateOnly, RideRules.notice(old))
    }

    /** Vor der ersten Position der Navigation ist „Rest“ nur die Länge der Route, nicht der Weg von hier. */
    @Test
    fun navigationWithoutFirstPositionHasNoRest() {
        val waiting = input(view = route.copy(waitingForFix = true))
        assertNull(shown(waiting)[RideField.REMAINING])
        assertNull(shown(waiting)[RideField.ARRIVAL])
        assertEquals(RideNotice.Searching, RideRules.notice(waiting))
    }

    /** Die Ankunft darf ohne Position nicht mit der Uhr weiterwandern. */
    @Test
    fun arrivalDoesNotDriftWhileTheClockRunsOn() {
        val arrivals = listOf(0L, 20_000L, 60_000L, OLD).map { age ->
            shown(input(view = route, ageMs = age, nowMillis = noon + age))[RideField.ARRIVAL]
        }
        assertEquals(listOf("12:35", "12:35", null, null), arrivals)
    }

    /** Die Karte hat eine Position, die Navigation aber nicht: Rest und Ankunft gehören zu einer alten Stelle. */
    @Test
    fun navigationWithoutGpsHidesRestAndArrival() {
        val lost = input(view = route, noGps = true)
        assertNull(shown(lost)[RideField.REMAINING])
        assertNull(shown(lost)[RideField.ARRIVAL])
        assertEquals("18", shown(lost)[RideField.SPEED])
        assertEquals(RideNotice.Searching, RideRules.notice(lost))
    }

    @Test
    fun approximateLocationAsksForThePreciseOne() {
        for (recording in listOf(RecordingUi.Idle, live)) for (view in listOf(null, route)) for (age in listOf(1_000L, OLD)) {
            assertEquals(RideNotice.ApproximateOnly, RideRules.notice(input(recording, ageMs = age, view = view, access = LocationAccess.APPROXIMATE)))
        }
        assertEquals(RideNotice.LocationOff, RideRules.notice(input(access = LocationAccess.APPROXIMATE, locationOn = false)))
        val problem = live.copy(problem = RecordingProblem.PERMISSION_MISSING)
        assertEquals(RideNotice.Problem(RecordingProblem.PERMISSION_MISSING), RideRules.notice(input(problem, access = LocationAccess.APPROXIMATE)))
    }

    /** Position frisch, Tempo unbekannt (WLAN statt GPS): „–“ mit Hinweis; Abseits der Route bleibt wichtiger. */
    @Test
    fun missingSpeedIsExplained() {
        val network = fix.copy(speedMps = null)
        for (recording in listOf(live, RecordingUi.Idle, live.copy(paused = true))) for (view in listOf(null, route)) {
            val input = input(recording, network, view = view)
            assertNull(shown(input)[RideField.SPEED])
            assertEquals(RideNotice.NoSpeed, RideRules.notice(input))
        }
        val off = route.copy(off = true, offsetM = 80.0)
        assertEquals(RideNotice.OffRoute(off), RideRules.notice(input(fix = network, view = off)))
        assertNull("Die 0 im Stand ist ein Tempo", RideRules.notice(input(fix = fix.copy(speedMps = 0.0))))
    }

    private companion object {
        /** So alt darf eine Position höchstens sein. */
        const val LIMIT = 30_000L
        const val OLD = 14 * 60_000L
    }
}
