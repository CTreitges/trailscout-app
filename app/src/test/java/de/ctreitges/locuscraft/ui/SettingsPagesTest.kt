package de.ctreitges.locuscraft.ui

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.map.ImportProgress
import de.ctreitges.locuscraft.map.MapInfo
import de.ctreitges.locuscraft.map.MapSource
import de.ctreitges.locuscraft.routing.files.RoutingTiles
import de.ctreitges.locuscraft.settings.AppSettings
import de.ctreitges.locuscraft.ui.components.show
import de.ctreitges.locuscraft.ui.settings.AppNotice
import de.ctreitges.locuscraft.ui.settings.SettingsPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Einstellungen in sechs Unterseiten (Audit S12): jede bisherige Einstellung ist erreichbar, Zurück führt zur Übersicht;
 * dazu Karten-Import mit Prozent und Abbrechen (S10), Löschen jeder Karte (S11) und Gebietsnamen (V22).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsPagesTest {
    @get:Rule
    val rule = createComposeRule()

    private val eifel = MapInfo(File("/karten/eifel.pmtiles"), 312_000_000, null)
    private val mid = MapInfo(File("/oam/Germany-Mid.map"), 2_000_000_000, null)
    private val calls = mutableListOf<String>()
    private lateinit var back: OnBackPressedDispatcher

    private val base = SettingsState(
        maps = listOf(eifel),
        active = MapSource.Pmtiles(eifel.file, null),
        importing = false,
        statusText = null,
        routing = RoutingDataState(RoutingTiles.entries(mapOf("E5_N50" to 180_000_000L), listOf("E5_N50", "E10_N50")), null, null),
        version = "TrailScout 0.1.0",
        oamParts = listOf(mid),
        notice = File("src/main/assets/licenses/NOTICE.txt").readText(),
    )

    private fun actions(onSettings: (AppSettings) -> Unit = {}) = SettingsActions(
        onBack = { calls += "zur Karte" },
        onSelectMap = { calls += "wählen ${it.title}" },
        onAddMap = { calls += "hinzufügen" },
        routing = RoutingDataActions({ calls += "laden $it" }, {}, { calls += "Gebiet löschen $it" }),
        onSettings = onSettings,
        onDeletePart = { calls += "Teil löschen ${it.title}" },
        onDeleteMap = { calls += "Karte löschen ${it.title}" },
        onCancelImport = { calls += "abbrechen" },
    )

    private fun open(state: SettingsState = base, page: SettingsPage? = null, fontScale: Float = 1f) = rule.show(fontScale) {
        back = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
        SettingsScreen(state, actions(), startPage = page)
    }

    private fun scrolledTo(text: String): SemanticsNodeInteraction {
        rule.onNode(hasScrollAction()).performScrollToNode(hasText(text))
        return rule.onNodeWithText(text)
    }

    private fun scrolledToLabel(label: String): SemanticsNodeInteraction {
        rule.onNode(hasScrollAction()).performScrollToNode(hasContentDescription(label))
        return rule.onNodeWithContentDescription(label)
    }

    @Test
    fun overviewShowsSixPagesWithWhatIsSet() {
        open(base.copy(app = AppSettings(voice = false)))
        listOf(
            "Karten und Daten" to "Karte: eifel",
            "Navigation" to "Ansagen aus · Bildschirm bleibt an",
            "Aufzeichnung" to "Bildschirm geht wie gewohnt aus",
            "Anzeige" to "Koordinaten: Dezimal",
            "Sicherung" to "Anlegen und einspielen",
            "Über TrailScout" to "Version, Quellen und Lizenzen",
        ).forEach { (title, value) ->
            rule.onNode(hasText(title) and hasText(value)).assertIsDisplayed().assertHeightIsAtLeast(56.dp)
        }
    }

    /** Die Liste steht für alles, was vorher auf der einen langen Seite stand. */
    @Test
    fun everyFormerSettingIsReachableFromTheOverview() {
        open()
        val former = mapOf(
            "Karten und Daten" to listOf("eifel", "OpenAndroMaps", "Germany-Mid", "Karte hinzufügen", "Karten holen (openandromaps.org)", "Offline-Routen"),
            "Navigation" to listOf("Ansagen bei der Navigation", "Test-Ansage abspielen", "Bildschirm an während Navigation"),
            "Aufzeichnung" to listOf("Bildschirm an während der Aufzeichnung"),
            "Anzeige" to listOf("Dezimal", "Grad und Minuten", "Grad, Minuten, Sekunden"),
            "Sicherung" to listOf("Sicherung anlegen", "Sicherung auswählen"),
            "Über TrailScout" to listOf("TrailScout 0.1.0"),
        )
        former.forEach { (page, texts) ->
            scrolledTo(page).performClick()
            texts.forEach { scrolledTo(it).assertIsDisplayed() }
            rule.onNodeWithContentDescription("Zurück").performClick()
        }
        assertEquals("Der Pfeil führt erst zur Übersicht, nicht zur Karte", emptyList<String>(), calls)
        rule.onNodeWithContentDescription("Zurück").performClick()
        assertEquals(listOf("zur Karte"), calls)
    }

    @Test
    fun backKeyLeadsFromThePageToTheOverview() {
        open()
        scrolledTo("Anzeige").performClick()
        scrolledTo("Grad und Minuten").assertIsDisplayed()
        rule.runOnIdle { back.onBackPressed() }
        rule.onNodeWithText("Einstellungen").assertIsDisplayed()
        rule.onNodeWithText("Grad und Minuten").assertDoesNotExist()
        // Auf der Übersicht greift die Zurück-Taste des Hauptbildschirms, nicht diese.
        rule.runOnIdle { assertEquals(false, back.hasEnabledCallbacks()) }
    }

    /** Offline-Routen stehen nach Orten in der Liste, nicht nach Kachelnamen (Audit S19). */
    @Test
    fun routingAreasAreNamedByPlaces() {
        open(page = SettingsPage.MAPS)
        scrolledTo("Nordwesten: Eifel, Köln, Frankfurt, Hamburg").assertIsDisplayed()
        scrolledTo("Geladen · 180 MB").assertIsDisplayed()
        rule.onNodeWithText("E5_N50", substring = true).assertDoesNotExist()
        scrolledTo("Osten: Harz, Thüringen, Dresden, Berlin").assertIsDisplayed()
        scrolledTo("Nicht geladen").assertIsDisplayed()
        rule.onNodeWithText("E10_N50", substring = true).assertDoesNotExist()
    }

    @Test
    fun openPageSurvivesRotation() {
        val tester = StateRestorationTester(rule)
        tester.setContent { SettingsScreen(base, actions()) }
        scrolledTo("Aufzeichnung").performClick()
        tester.emulateSavedInstanceStateRestore()
        rule.onNodeWithText("Bildschirm an während der Aufzeichnung").assertIsDisplayed()
    }

    @Test
    fun allRowsStayReachableWithLargeFont() {
        open(fontScale = 2f)
        listOf("Karten und Daten", "Navigation", "Aufzeichnung", "Anzeige", "Sicherung", "Über TrailScout").forEach { scrolledTo(it).assertExists() }
        scrolledTo("Karten und Daten").performClick()
        scrolledToLabel("Karte eifel löschen").assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun recordingSwitchChangesOnlyItsOwnValue() {
        var app by mutableStateOf(AppSettings())
        rule.setContent { SettingsScreen(base.copy(app = app), actions { app = it }, startPage = SettingsPage.RECORDING) }
        val label = "Bildschirm an während der Aufzeichnung"
        rule.onNodeWithText(label).assertIsOff().performClick()
        assertEquals(AppSettings(keepScreenOnRecording = true), app)
        rule.onNodeWithText(label).assertIsOn()
    }

    @Test
    fun importShowsPercentAndCanBeCancelled() {
        open(base.copy(importing = true, importProgress = ImportProgress(310_000_000, 720_000_000)), SettingsPage.MAPS)
        scrolledTo("Karte wird hinzugefügt: 310 MB von 720 MB (43 %)").assertIsDisplayed()
        rule.onNodeWithText("Karte hinzufügen").assertDoesNotExist()
        scrolledTo("Abbrechen").performClick()
        assertEquals(listOf("abbrechen"), calls)
        scrolledToLabel("Karte eifel löschen").assertIsNotEnabled()
    }

    @Test
    fun importWithoutKnownSizeShowsNoPercent() {
        open(base.copy(importing = true, importProgress = ImportProgress(310_000_000, null)), SettingsPage.MAPS)
        scrolledTo("Karte wird hinzugefügt: 310 MB gelesen").assertIsDisplayed()
        rule.onNodeWithText("%", substring = true).assertDoesNotExist()
    }

    @Test
    fun cancellingIsSaidAndCannotBeTappedAgain() {
        open(base.copy(importing = true, importProgress = ImportProgress(5, 10, cancelling = true)), SettingsPage.MAPS)
        scrolledTo("Wird abgebrochen …").assertIsDisplayed()
        scrolledTo("Abbrechen").assertIsNotEnabled()
    }

    @Test
    fun pmtilesMapIsDeletedOnlyAfterTheQuestion() {
        open(page = SettingsPage.MAPS)
        scrolledToLabel("Karte eifel löschen").performClick()
        val question = "Karte „eifel“ (312 MB) löschen? Um sie wieder zu nutzen, musst du sie neu hinzufügen."
        rule.onNodeWithText(question).assertIsDisplayed()
        rule.onNodeWithText("Abbrechen").performClick()
        rule.onNodeWithText(question).assertDoesNotExist()
        assertEquals(emptyList<String>(), calls)

        scrolledToLabel("Karte eifel löschen").performClick()
        rule.onNode(hasText("Löschen") and !hasContentDescription("löschen", substring = true)).performClick()
        assertEquals(listOf("Karte löschen eifel"), calls)
    }

    @Test
    fun partOfOpenAndroMapsIsStillDeletedAsAPart() {
        open(page = SettingsPage.MAPS)
        scrolledToLabel("Teilkarte Germany-Mid löschen").performClick()
        rule.onNodeWithText("Teilkarte „Germany-Mid“ (2,0 GB) löschen? Sie muss danach neu geladen werden.").assertIsDisplayed()
        rule.onNode(hasText("Löschen") and !hasContentDescription("löschen", substring = true)).performClick()
        assertEquals(listOf("Teil löschen Germany-Mid"), calls)
    }

    @Test
    fun routingAreasAreNamedByKnownPlaces() {
        open(page = SettingsPage.MAPS)
        scrolledTo("Nordwesten: Eifel, Köln, Frankfurt, Hamburg").assertIsDisplayed()
        scrolledTo("Osten: Harz, Thüringen, Dresden, Berlin").assertIsDisplayed()
        rule.onNodeWithText("° Nord", substring = true).assertDoesNotExist()
    }

    @Test
    fun aboutPageShowsVersionAndSources() {
        open(page = SettingsPage.ABOUT)
        rule.onNodeWithText("TrailScout 0.1.0").assertIsDisplayed()
        rule.onNodeWithText("Quellen und Lizenzen").assertIsDisplayed()
        val paragraphs = AppNotice.paragraphs(base.notice)
        listOf("MapLibre Native", "OpenStreetMap", "BRouter", "Mapsforge").forEach { name ->
            assertTrue(name, paragraphs.any { name in it })
        }
        rule.onNode(hasScrollAction()).performScrollToNode(hasText(paragraphs.last()))
        rule.onNodeWithText(paragraphs.last()).assertIsDisplayed()
    }

    @Test
    fun noticeLinesOfOnePartBecomeOneParagraph() {
        assertEquals(listOf("Titel", "Karte: A, B", "Schrift: C"), AppNotice.paragraphs("Titel\n\nKarte: A,\n  B\nSchrift: C\n"))
        assertEquals(emptyList<String>(), AppNotice.paragraphs(""))
    }
}
