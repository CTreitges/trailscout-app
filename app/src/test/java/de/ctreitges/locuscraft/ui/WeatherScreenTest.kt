package de.ctreitges.locuscraft.ui

import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.ui.components.show
import de.ctreitges.locuscraft.weather.Alerts
import de.ctreitges.locuscraft.weather.ApproxPlace
import de.ctreitges.locuscraft.weather.Fetched
import de.ctreitges.locuscraft.weather.Forecast
import de.ctreitges.locuscraft.weather.ForecastHour
import de.ctreitges.locuscraft.weather.Severity
import de.ctreitges.locuscraft.weather.WeatherError
import de.ctreitges.locuscraft.weather.WeatherReport
import de.ctreitges.locuscraft.weather.WeatherUpdate
import de.ctreitges.locuscraft.weather.WeatherWarning
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration
import java.time.Instant
import kotlin.coroutines.CoroutineContext

/** Wetterseite: was der Nutzer vor und nach „Wetter holen“ liest, und dass nie zu Unrecht „keine Warnung“ dasteht (W5). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WeatherScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val home = ApproxPlace(504, 69)
    private val away = ApproxPlace(520, 100)
    private var here: WeatherSpot? = located(home)
    private var now = Instant.parse("2026-12-22T13:05:00Z") // 14:05 in Deutschland
    private var stored: WeatherReport? = null
    private var online = true
    private var visible by mutableStateOf(true)
    private val asked = mutableListOf<ApproxPlace>()
    private var answer: (ApproxPlace) -> WeatherUpdate = { error("kein Abruf erwartet") }
    private val attemptsFile = File.createTempFile("attempts", ".txt").apply { deleteOnExit() }
    private val weather = controller()

    private fun controller(io: CoroutineDispatcher = Dispatchers.Unconfined) = WeatherController(
        CoroutineScope(Dispatchers.Unconfined),
        last = { stored },
        refresh = { place ->
            asked += place
            answer(place)
        },
        online = { online },
        attempts = WeatherAttempts(attemptsFile) { now },
        io = io,
        now = { now },
    )

    private val storm = WeatherWarning(
        "Amtliche WARNUNG vor STURMBÖEN", "Es treten Sturmböen auf.", "Im Wald auf Äste achten.", Severity.MODERATE,
        onset = Instant.parse("2026-12-22T15:00:00Z"), expires = Instant.parse("2026-12-23T05:00:00Z"),
    )

    /** Jede Stunde bis übermorgen 3 °C, 0,1 mm, 35 %, Böen 45 km/h; ab morgen trocken. */
    private val forecast = Forecast(
        (0L..72L).map { h ->
            val time = Instant.parse("2026-12-21T23:00:00Z") + Duration.ofHours(h)
            val wet = h <= 24
            ForecastHour(time, if (h % 2 == 0L) 3.0 else 5.0, if (wet) 0.1 else 0.0, if (wet) 35 else 0, 45.0)
        },
    )

    private fun report(vararg warnings: WeatherWarning, place: ApproxPlace = home, name: String = "Reifferscheid") = WeatherReport(
        place, Fetched(forecast, now), Fetched(Alerts(warnings.toList(), name, "Ahrweiler"), now),
    )

    private fun ok(vararg warnings: WeatherWarning) {
        answer = { WeatherUpdate(it, report(*warnings, place = it), null, null) }
    }

    private fun failBoth(error: WeatherError) {
        answer = { WeatherUpdate(it, stored, error, error) }
    }

    private fun open(shown: WeatherController = weather, fontScale: Float = 1f) {
        shown.open(here)
        rule.show(fontScale) { if (shown.isOpen) WeatherScreen(shown, here = { here }, visible = visible, clock = { now }) }
    }

    /** So lange, dass die offene Seite Uhrzeit und Gegend neu gelesen hat. */
    private fun tick() {
        rule.mainClock.advanceTimeBy(31_000)
        rule.waitForIdle()
    }

    private fun get() = rule.onNodeWithText("Wetter holen").performClick()
    private fun see(text: String) = rule.onNodeWithText(text, substring = true).performScrollTo().assertIsDisplayed()
    private fun absent(text: String) = rule.onAllNodesWithText(text, substring = true).assertCountEquals(0)

    @Test
    fun beforeTheFirstFetchThePageSaysWhatIsSentAndSendsNothing() {
        open()
        see("schickt die ungefähre Gegend an api.brightsky.dev, nicht deinen genauen Standort")
        see("für die Gegend um deinen Standort")
        see("Die App warnt nicht von allein.")
        absent("keine Warnung")
        assertTrue("Öffnen darf nichts abrufen", asked.isEmpty())
        ok()
        get()
        assertEquals(listOf(home), asked)
        see("Bright Sky meldet keine Warnung, Stand 14:05")
        see("Gemeinde: Reifferscheid, Kreis: Ahrweiler")
        see("api.brightsky.dev") // bleibt auch danach lesbar
    }

    @Test
    fun withoutNetworkThePageSaysSoAndKnowsNothing() {
        online = false
        failBoth(WeatherError.NoConnection("x"))
        open()
        get()
        see("Keine Internetverbindung.")
        absent("keine Warnung")
        absent("Stand 1")
        rule.onNodeWithText("Wetter holen").assertIsEnabled()
    }

    @Test
    fun withoutNetworkTheStoredAnswerStaysReadable() {
        stored = report(storm)
        now += Duration.ofHours(20) // 10:05 am nächsten Tag, nach dem Ende der Warnung um 6 Uhr
        online = false
        failBoth(WeatherError.Timeout("x"))
        open()
        get()
        see("Keine Internetverbindung.")
        see("Letzte Antwort: Stand gestern 14:05")
        see("Heute, 23.12.")
        absent("STURMBÖEN")
        absent("keine Warnung")
    }

    @Test
    fun warningStandsAboveTheForecastWithItsOwnWords() {
        ok(storm)
        open()
        get()
        see("Markantes Wetter, Stufe 2 von 4")
        see("Gilt von 16:00 bis morgen 06:00")
        absent("keine Warnung")
        absent("Im Wald auf Äste achten.")
        rule.onNodeWithText("Ganze Warnung lesen").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        see("Es treten Sturmböen auf.")
        see("Im Wald auf Äste achten.")
        val warning = rule.onNodeWithText("Amtliche WARNUNG vor STURMBÖEN", substring = true).getUnclippedBoundsInRoot()
        val blocks = rule.onNodeWithText("Vorhersage").getUnclippedBoundsInRoot()
        assertTrue("Warnung steht über der Vorhersage", warning.bottom <= blocks.top)
    }

    @Test
    fun blocksShowTemperatureRainAndGusts() {
        ok()
        open()
        get()
        see("Heute, 22.12.")
        see("Morgen, 23.12.")
        see("Donnerstag, 24.12.")
        // 14:05: Der Nachmittag hat noch vier Stunden (15 bis 18 Uhr), der Vormittag ist vorbei.
        see("Niederschlag 0,4 mm, Wahrscheinlichkeit bis 35 %")
        rule.onAllNodesWithText("Vormittag, 6 bis 12 Uhr", substring = true).assertCountEquals(2)
        rule.onAllNodesWithText("3 bis 5 °C", substring = true).assertCountEquals(8)
        rule.onAllNodesWithText("Böen bis 45 km/h", substring = true).assertCountEquals(8)
        rule.onAllNodesWithText("Kein Niederschlag vorhergesagt", substring = true).assertCountEquals(6)
        see("Quelle: Deutscher Wetterdienst")
    }

    @Test
    fun noWarningDisappearsWhenTheAnswerGetsOldWhileThePageIsOpen() {
        stored = report()
        now += Duration.ofMinutes(59)
        open()
        see("Bright Sky meldet keine Warnung, Stand 14:05")
        now += Duration.ofMinutes(2)
        rule.mainClock.advanceTimeBy(31_000)
        see("Ob es hier Warnungen gibt, ist gerade nicht bekannt.")
        see("Letzte Antwort: Stand 14:05")
        absent("keine Warnung")
    }

    @Test
    fun noWarningDisappearsAsSoonAsTheAppIsBack() {
        stored = report()
        open()
        see("keine Warnung")
        visible = false
        rule.waitForIdle()
        now += Duration.ofHours(3)
        visible = true
        rule.waitForIdle()
        absent("keine Warnung")
    }

    @Test
    fun failedFetchForAnotherPlaceNeverShowsTheOldNoWarning() {
        stored = report()
        here = located(away)
        failBoth(WeatherError.ServerError(503))
        open()
        see("Diese Angaben gelten für eine andere Gegend: Reifferscheid.")
        absent("keine Warnung")
        get()
        assertEquals(listOf(away), asked)
        absent("keine Warnung")
        see("Ob es hier Warnungen gibt, ist gerade nicht bekannt.")
        see("Die Warnungen ließen sich gerade nicht holen.")
    }

    @Test
    fun unreadableWarningsAreNamedNextToTheOlderNoWarning() {
        stored = report()
        val before = now
        now += Duration.ofMinutes(20)
        answer = { WeatherUpdate(it, WeatherReport(it, Fetched(forecast, now), stored!!.alerts), null, WeatherError.BadResponse("x")) }
        open()
        get()
        assertEquals(before, weather.report?.alerts?.at)
        see("Bright Sky meldet keine Warnung, Stand 14:05")
        see("Die Warnungen ließen sich gerade nicht holen.")
        see("Stand 14:25")
        absent("Die Vorhersage ließ sich gerade nicht holen.")
    }

    @Test
    fun abroadTheForecastIsThereButWarningsAreUnknown() {
        answer = { WeatherUpdate(it, WeatherReport(it, Fetched(forecast, now), null), null, WeatherError.NotCovered) }
        open()
        get()
        see("Ob es hier Warnungen gibt, ist gerade nicht bekannt.")
        see("außerhalb von Deutschland")
        see("Heute, 22.12.")
        absent("keine Warnung")
    }

    @Test
    fun withoutPlaceNothingIsSent() {
        here = null
        open()
        get()
        see("Standort und Karte fehlen.")
        assertTrue(asked.isEmpty())
    }

    @Test
    fun mapCenterIsNamedWhenTheLocationIsUnknown() {
        here = mapCenter(home)
        open()
        see("Geholt wird das Wetter für die Mitte der Karte.")
    }

    @Test
    fun runningFetchLocksTheButtonAndSurvivesClosing() {
        val waiting = ArrayDeque<Runnable>()
        val slow = controller(object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                waiting += block
            }
        })
        ok(storm)
        open(slow)
        waiting.removeFirst().run() // gespeicherte Antwort lesen
        get()
        rule.onNodeWithText("Wetter wird geholt …").assertIsDisplayed().assertIsNotEnabled()
        rule.onNodeWithContentDescription("Zurück").performClick()
        assertFalse(slow.isOpen)
        waiting.removeFirst().run()
        slow.open(here)
        see("STURMBÖEN")
        assertEquals(1, asked.size)
    }

    @Test
    fun unsavedWarningStaysWhenTheNextWarningFetchFails() {
        ok(storm)
        open()
        get()
        answer = { WeatherUpdate(it, WeatherReport(it, Fetched(forecast, now), null), null, WeatherError.Timeout("x")) }
        get()
        see("STURMBÖEN")
        see("Der Wetterdienst antwortet nicht.")
    }

    @Test
    fun afterProcessDeathTheErrorStillStandsNextToTheAnswer() {
        stored = report()
        failBoth(WeatherError.BadResponse("x"))
        weather.open(here)
        weather.fetch()
        val bundle = Bundle().also(weather::saveState)
        val restored = controller()
        restored.restoreState(bundle)
        assertTrue(restored.isOpen)
        rule.show(1f) { WeatherScreen(restored, here = { here }, visible = visible, clock = { now }) }
        see("Bright Sky meldet keine Warnung, Stand 14:05")
        see("Die Warnungen ließen sich gerade nicht holen.")
    }

    // --- Die Gegend der Seite ist veraltet oder unbekannt (Nacharbeit Runde 1) ---

    /** Prüfbericht TF-WEATHERUI, Probe e: Der Fehler für A ging verloren, sobald auch B scheiterte. */
    @Test
    fun errorStaysWithItsPlaceAfterAnotherFailedFetchElsewhere() {
        stored = report()
        failBoth(WeatherError.ServerError(503))
        weather.open(here)
        weather.fetch()
        weather.look(located(away))
        weather.fetch()
        open()
        see("Bright Sky meldet keine Warnung, Stand 14:05")
        see("Die Warnungen ließen sich gerade nicht holen.")
    }

    /** Probe f: App weggewischt und neu gestartet, ohne gespeicherten Zustand. */
    @Test
    fun errorIsStillThereAfterAFreshStart() {
        stored = report()
        failBoth(WeatherError.ServerError(503))
        weather.open(here)
        weather.fetch()
        val fresh = controller()
        fresh.restoreState(null)
        open(fresh)
        see("Bright Sky meldet keine Warnung, Stand 14:05")
        see("Die Warnungen ließen sich gerade nicht holen.")
    }

    @Test
    fun errorGoesAwayWithTheNextGoodAnswerAlsoAfterAFreshStart() {
        stored = report()
        failBoth(WeatherError.ServerError(503))
        weather.open(here)
        weather.fetch()
        ok()
        weather.fetch()
        open(controller())
        see("Bright Sky meldet keine Warnung, Stand 14:05")
        absent("ließen sich gerade nicht holen")
    }

    /** „Keine Internetverbindung“ von gestern stimmt heute nicht mehr; „keine Warnung“ steht dann auch nicht mehr da. */
    @Test
    fun yesterdaysErrorIsNotShownToday() {
        stored = report()
        online = false
        failBoth(WeatherError.NoConnection("x"))
        weather.open(here)
        weather.fetch()
        now += Duration.ofHours(20)
        open(controller())
        absent("Keine Internetverbindung.")
        absent("keine Warnung")
        assertEquals("der Ort bleibt nicht auf der Platte", "", attemptsFile.readText())
    }

    /** Ohne Netz zurück in einer Gegend, für die noch eine Warnung gespeichert ist, während die Seite die andere zeigt. */
    @Test
    fun storedWarningOfThisPlaceReplacesTheAnswerFromElsewhereWithoutNetwork() {
        stored = report(place = away, name = "Anderswo")
        answer = { WeatherUpdate(it, report(storm, place = it), WeatherError.NoConnection("x"), WeatherError.NoConnection("x")) }
        open()
        absent("STURMBÖEN")
        get()
        see("STURMBÖEN")
        absent("Diese Angaben gelten für eine andere Gegend")
    }

    @Test
    fun damagedAttemptsFileIsIgnored() {
        attemptsFile.writeText("504 69 kaputt")
        stored = report()
        open(controller())
        see("Bright Sky meldet keine Warnung, Stand 14:05")
    }

    @Test
    fun newPositionWhileThePageIsOpenEndsNoWarning() {
        stored = report()
        open()
        see("keine Warnung")
        here = located(away)
        tick()
        absent("keine Warnung")
        see("Diese Angaben gelten für eine andere Gegend: Reifferscheid.")
        here = located(home)
        tick()
        see("Bright Sky meldet keine Warnung, Stand 14:05")
    }

    @Test
    fun returnWithTheOldPositionIsNotHere() {
        stored = report()
        open()
        visible = false
        rule.waitForIdle()
        now += Duration.ofMinutes(40)
        here = lastSeen(home)
        visible = true
        rule.waitForIdle()
        absent("keine Warnung")
        see("nicht bekannt. Dein Standort ist nicht aktuell.")
        see("Gemeinde: Reifferscheid")
        see("Letzte Antwort: Stand 14:05")
        absent("um deinen Standort")
        here = located(away)
        tick()
        absent("keine Warnung")
        absent("nicht aktuell")
    }

    @Test
    fun coldStartWithTheMapCenterIsNotHere() {
        stored = report()
        here = mapCenter(home)
        open()
        absent("keine Warnung")
        see("nicht bekannt. Dein Standort ist nicht bekannt.")
        absent("um deinen Standort")
        here = located(away)
        tick()
        absent("keine Warnung")
    }

    @Test
    fun coldStartWithAPositionRememberedByAndroidIsNotHere() {
        stored = report()
        here = lastSeen(home)
        open()
        absent("keine Warnung")
        see("für die Gegend, in der du zuletzt warst")
        absent("um deinen Standort")
    }

    @Test
    fun fetchRightAfterTheReturnDoesNotClaimToBeHere() {
        here = lastSeen(home)
        ok()
        open()
        get()
        assertEquals(listOf(home), asked)
        absent("keine Warnung")
        see("nicht bekannt. Dein Standort ist nicht aktuell.")
        here = located(home)
        tick()
        see("Bright Sky meldet keine Warnung, Stand 14:05")
    }

    @Test
    fun movingDuringAFetchLeavesTheAnswerWithItsOwnPlace() {
        val waiting = ArrayDeque<Runnable>()
        val slow = controller(object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                waiting += block
            }
        })
        ok()
        open(slow)
        waiting.removeFirst().run() // gespeicherte Antwort lesen
        get()
        here = located(away)
        tick()
        waiting.removeFirst().run()
        rule.waitForIdle()
        assertEquals(listOf(home), asked)
        absent("keine Warnung")
        see("Diese Angaben gelten für eine andere Gegend: Reifferscheid.")
    }

    @Test
    fun withoutAnyPlaceNothingIsSaidAboutHere() {
        stored = report()
        here = null
        open()
        absent("keine Warnung")
        see("nicht bekannt. Dein Standort ist nicht bekannt.")
    }

    @Test
    fun losingThePlaceWhileThePageIsOpenEndsNoWarning() {
        stored = report()
        open()
        see("keine Warnung")
        here = null
        tick()
        absent("keine Warnung")
    }

    @Test
    fun thePlaceOnThePageIsThePlaceThatIsSent() {
        ok()
        weather.open(here)
        here = mapCenter(away)
        rule.show(1f) { WeatherScreen(weather, here = { here }, visible = visible, clock = { now }) }
        see("für die Mitte der Karte")
        absent("um deinen Standort")
        here = located(home) // noch nicht auf der Seite
        get()
        assertEquals(listOf(away), asked)
    }

    @Test
    fun warningsStayVisibleWhenThePlaceIsOld() {
        stored = report(storm)
        here = lastSeen(home)
        open()
        see("STURMBÖEN")
        see("Gemeinde: Reifferscheid")
        see("nicht bekannt. Dein Standort ist nicht aktuell.")
        rule.onAllNodesWithText("Stand 14:05").assertCountEquals(2) // Warnungen und Vorhersage
    }

    @Test
    fun freshStartShowsTheMap() {
        weather.open(here)
        weather.restoreState(null)
        assertFalse(weather.isOpen)
    }

    @Test
    fun everythingIsReachableAtLargeFont() {
        ok(storm)
        open(fontScale = 2f)
        see("schickt die ungefähre Gegend an api.brightsky.dev")
        rule.onNodeWithText("Wetter holen").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        see("Amtliche WARNUNG vor STURMBÖEN")
        rule.onNodeWithText("Ganze Warnung lesen").performScrollTo().assertIsDisplayed().performClick()
        see("Im Wald auf Äste achten.")
        see("Donnerstag, 24.12.")
        see("TrailScout fasst die Stunden zu Tagesblöcken zusammen.")
        rule.onNodeWithText("Wetter holen").assertIsDisplayed()
    }
}

private fun located(place: ApproxPlace) = WeatherSpot(place, SpotSource.LOCATION)
private fun lastSeen(place: ApproxPlace) = WeatherSpot(place, SpotSource.OLD_LOCATION)
private fun mapCenter(place: ApproxPlace) = WeatherSpot(place, SpotSource.MAP)
