package de.ctreitges.locuscraft.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.compass.Heading
import de.ctreitges.locuscraft.compass.HeadingOrigin
import de.ctreitges.locuscraft.help.HelpPlace
import de.ctreitges.locuscraft.help.HelpTopic
import de.ctreitges.locuscraft.help.page
import de.ctreitges.locuscraft.map.MapSource
import de.ctreitges.locuscraft.share.LocationFix
import de.ctreitges.locuscraft.ui.components.LocalHelp
import de.ctreitges.locuscraft.ui.components.show
import de.ctreitges.locuscraft.ui.settings.SettingsPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Jede Funktion ist über das Menü erreichbar, und jedes „?“ führt zur passenden Hilfeseite und wieder zurück. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MenuCompleteTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val app = ScreenBench()
    private val bench = app.bench

    /** Was nach dem Antippen da ist: offene Bildschirme, die Arbeit auf der Karte, sonst Ausgelöstes. */
    private fun ScreenBench.result(): List<String> = open() + called + listOfNotNull(
        "Planer".takeIf { bench.planner.active },
        "Rundtour".takeIf { bench.round.active },
        "Messen".takeIf { bench.measure.active },
        "Fadenkreuz".takeIf { bench.mapPoint.active },
    )

    /** Ohne `else`: Ein neuer Eintrag im Menü übersetzt hier erst, wenn sein Ziel dasteht. */
    private fun target(entry: MenuEntry): String = when (entry) {
        MenuEntry.SEARCH -> "Ort suchen"
        MenuEntry.NEARBY -> "In der Nähe"
        MenuEntry.COORDINATES -> "Koordinaten"
        MenuEntry.PLAN_ROUTE -> "Planer"
        MenuEntry.ROUND_TRIP -> "Rundtour"
        MenuEntry.MEASURE -> "Messen"
        MenuEntry.WEATHER -> "Wetter"
        MenuEntry.PARKING -> "Parkplatz"
        MenuEntry.BACK_TO_START -> "Zurück zum Start"
        MenuEntry.MAP_POINT -> "Fadenkreuz"
        MenuEntry.RIDE -> "Große Anzeige"
        MenuEntry.COMPASS -> "Kompass"
        MenuEntry.CHOOSE_MAP -> "Blatt MAPS"
        MenuEntry.AREA_DATA -> "Blatt AREA"
        MenuEntry.MODE -> "Blatt MODE"
        MenuEntry.SHADE -> "Blatt SHADE"
        MenuEntry.ROTATION -> "Blatt ROTATION"
        MenuEntry.LIBRARY, MenuEntry.SETTINGS -> "Bibliothek und Einstellungen"
        MenuEntry.IMPORT_FILE -> "Dateiwähler"
        MenuEntry.SHARE_LOCATION -> "Mein Standort"
        MenuEntry.HELP -> "Hilfe"
    }

    @Test
    fun everyMenuEntryOpensItsTargetAndNothingElse() = MenuEntry.entries.forEach { entry ->
        val fresh = ScreenBench()
        assertEquals("vor $entry", emptyList<String>(), fresh.result())
        entry.run(fresh.menu.actions())
        assertEquals("$entry", listOf(target(entry)), fresh.result())
        when (entry) {
            MenuEntry.LIBRARY -> assertEquals(Screen.LIBRARY, fresh.library.screen)
            MenuEntry.SETTINGS -> assertEquals(Screen.SETTINGS, fresh.library.screen)
            MenuEntry.HELP -> assertEquals("Hilfe beginnt mit der Übersicht", null, fresh.help.topic)
            else -> Unit
        }
    }

    /** Ein Ort ohne „?“ im Code wäre eine Hilfeseite, zu der niemand kommt. */
    @Test
    fun everyHelpPlaceIsLinkedFromTheCode() {
        val root = listOf("src/main/java", "app/src/main/java").map(::File).first { it.isDirectory }
        val code = root.walkTopDown().filter { it.extension == "kt" && it.name != "HelpTopic.kt" }.joinToString("\n") { it.readText() }
        val unused = HelpPlace.entries.filterNot { Regex("""HelpPlace\.${it.name}\b""").containsMatchIn(code) }
        assertEquals("Ohne „?“", emptyList<HelpPlace>(), unused)
    }

    private fun title(topic: HelpTopic) = rule.activity.getString(topic.page().title)

    private fun back() {
        rule.waitForIdle()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    /** Hilfe liegt wie in `MainScreen` zuoberst. */
    @Composable
    private fun WithHelp(content: @Composable () -> Unit) = CompositionLocalProvider(LocalHelp provides app.help) {
        content()
        if (app.help.isOpen) ScreenOverlay { HelpScreen(app.help, navigating = false) }
    }

    private val fix = LocationFix(WorkBench.HERE, 7.6f, 1_764_610_330_000L)
    private val settings = SettingsState(
        maps = emptyList(), active = MapSource.Pmtiles(File("/karten/eifel.pmtiles"), null), importing = false, statusText = null,
        routing = RoutingDataState(emptyList(), null, null), version = "TrailScout",
    )

    private fun settingsScreen(page: SettingsPage?): @Composable () -> Unit =
        { SettingsScreen(settings, SettingsActions(onBack = {}, onSelectMap = {}, onAddMap = {}, routing = RoutingDataActions({}, {}, {})), startPage = page) }

    /** Bildschirme mit „?“ im Kopf und die Stelle, deren Seite es öffnen muss. */
    private val screens: List<Triple<String, HelpPlace, @Composable () -> Unit>> = listOf(
        Triple("Suche", HelpPlace.SEARCH) { SearchScreen(bench.search, { WorkBench.HERE }, RecordedActions().actions, onNearby = {}, onEnterCoordinates = {}) },
        Triple("In der Nähe", HelpPlace.NEARBY) { NearbyScreen(bench.nearby, locationAllowed = true, RecordedActions().actions, NearbyActions({}, {})) },
        Triple("Koordinaten", HelpPlace.COORDINATES) { CoordinateEntryScreen(bench.coords) {} },
        Triple("Parkplatz", HelpPlace.PARKING) {
            ParkingScreen(bench.parking, ParkingHere(fix, block = null), ParkingActions({ _, _ -> }, {}, {}, {}, {}))
        },
        Triple("Wetter", HelpPlace.WEATHER) { WeatherScreen(app.weather, { null }, visible = true) },
        Triple("Mein Standort", HelpPlace.PROBLEM) { LocationShareScreen({ fix }, hasPermission = true, onShare = {}, onAllowLocation = {}, onClose = {}) },
        Triple("Kompass", HelpPlace.COMPASS) {
            CompassScreen(CompassUi(true, null, false, Heading(null, HeadingOrigin.NONE), true, false, null), onAllowLocation = {}, onClose = {})
        },
        Triple("Große Anzeige", HelpPlace.RIDE) { RideScreen(RideInput(0L, RecordingUi.Idle, null, null, null, null), RideActions({})) },
        Triple("Einstellungen", HelpPlace.PROBLEM, settingsScreen(null)),
        Triple("Karten und Daten", HelpPlace.MAPS_AND_DATA, settingsScreen(SettingsPage.MAPS)),
        Triple("Navigation", HelpPlace.NAVIGATION, settingsScreen(SettingsPage.NAVIGATION)),
        Triple("Aufzeichnung", HelpPlace.RECORDING_PANEL, settingsScreen(SettingsPage.RECORDING)),
        Triple("Anzeige", HelpPlace.COORDINATES, settingsScreen(SettingsPage.DISPLAY)),
        Triple("Sicherung", HelpPlace.BACKUP, settingsScreen(SettingsPage.BACKUP)),
        Triple("Über TrailScout", HelpPlace.PROBLEM, settingsScreen(SettingsPage.ABOUT)),
    )

    @Test
    fun questionMarkOnEveryScreenOpensItsPageAndBackReturns() {
        app.weather.open(null)
        bench.parking.open()
        var shown by mutableStateOf(0)
        rule.show(1f) { WithHelp { key(shown) { screens[shown].third() } } }
        screens.forEachIndexed { i, (name, place, _) ->
            rule.runOnIdle { shown = i }
            rule.onNodeWithContentDescription(HELP).assertIsDisplayed().performClick()
            rule.runOnIdle { assertEquals(name, place.topic, app.help.topic) }
            rule.onNodeWithText(title(place.topic)).assertIsDisplayed()
            back()
            assertFalse("$name: Zurück schließt die Hilfe", app.help.isOpen)
            rule.onNodeWithContentDescription(HELP).assertIsDisplayed()
        }
        assertTrue("Zurück traf nur die Hilfe, nie den Bildschirm darunter", app.weather.isOpen && bench.parking.isOpen)
    }

    @Test
    fun questionMarkInTheMapPanelsOpensTheirPage() {
        rule.show(1f) { WithHelp { bench.Screen() } }
        listOf(
            Triple("Planer", HelpPlace.PLANNER) { bench.planRoute() },
            Triple("Rundtour", HelpPlace.ROUND_TRIP) { bench.works.toRound() },
            Triple("Punkt auf der Karte", HelpPlace.POINT_ON_MAP) { bench.mapPoint.open() },
        ).forEach { (name, place, start) ->
            rule.runOnIdle { start() }
            rule.onNodeWithTag(WORK_LINE_TAG).performClick()
            rule.onNodeWithText(HELP).performScrollTo().performClick()
            rule.runOnIdle { assertEquals(name, place.topic, app.help.topic) }
            rule.onNodeWithText(title(place.topic)).assertIsDisplayed()
            back()
            assertFalse("$name: Hilfe zu", app.help.isOpen)
        }
        assertTrue("die Arbeit ist nach der Hilfe noch da", bench.mapPoint.active)
    }

    /** Sonst steht die Tastatur über der Hilfe, und Getipptes landet im verdeckten Feld. */
    @Test
    fun questionMarkTakesTheFocusFromTheTextFieldAndKeepsTheText() {
        rule.show(1f) { WithHelp { CoordinateEntryScreen(bench.coords) {} } }
        val field = rule.onNode(hasSetTextAction())
        field.assertIsFocused().performTextInput("50.35, 6.95")
        rule.onNodeWithContentDescription(HELP).performClick()
        rule.runOnIdle { assertTrue("Hilfe offen", app.help.isOpen) }
        field.assertIsNotFocused()
        back()
        field.assert(hasText("50.35, 6.95"))
    }

    /** „Koordinaten“ holt sich den Fokus beim Öffnen; neu aufgebaut unter der offenen Hilfe darf es das nicht. */
    @Test
    fun textFieldBuiltUnderTheOpenHelpDoesNotTakeTheFocus() {
        app.help.open(HelpPlace.COORDINATES)
        rule.show(1f) { WithHelp { CoordinateEntryScreen(bench.coords) {} } }
        rule.onNode(hasSetTextAction()).assertIsNotFocused()
    }

    /** Nach dem Drehen laden manche Bildschirme noch und erscheinen erst unter der schon offenen Hilfe. */
    @Test
    fun backClosesTheHelpFirstWhenTheScreenAppearsLater() {
        app.weather.open(null)
        app.help.open(HelpPlace.WEATHER)
        val saved = Bundle().also(app.help::saveState)
        app.help.close()
        app.help.restoreState(saved)
        var loaded by mutableStateOf(false)
        rule.show(1f) { WithHelp { if (loaded && app.weather.isOpen) WeatherScreen(app.weather, { null }, visible = true) } }
        rule.runOnIdle { loaded = true }
        back()
        assertFalse("Hilfe zu", app.help.isOpen)
        assertTrue("Wetter noch offen", app.weather.isOpen)
        back()
        assertFalse("zweites Zurück schließt das Wetter", app.weather.isOpen)
    }

    private companion object {
        const val HELP = "Hilfe dazu"
    }
}
