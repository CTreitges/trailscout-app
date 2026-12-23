package de.ctreitges.locuscraft.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.ui.components.show
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Menü: jeder Eintrag steht in seiner Gruppe, ruft genau seinen Handler, ist auch bei 200 % Schrift erreichbar. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ToolboxTest {
    @get:Rule
    val rule = createComposeRule()

    private val called = mutableListOf<String>()
    private var closed = 0
    private val actions = MenuActions(
        onSearch = { called += "Ort suchen" },
        onNearby = { called += "In der Nähe" },
        onCoordinates = { called += "Koordinaten" },
        onPlanRoute = { called += "Route planen" },
        onRoundTrip = { called += "Rundtour" },
        onMeasure = { called += "Strecke messen" },
        onWeather = { called += "Wetter" },
        onRide = { called += "Große Anzeige" },
        onParking = { called += "Parkplatz" },
        onMapPoint = { called += "Punkt auf der Karte" },
        onCompass = { called += "GPS & Kompass" },
        onChooseMap = { called += "Karte wählen" },
        onAreaData = { called += "Daten für diese Gegend" },
        onMode = { called += "Wandern oder Rad" },
        onShade = { called += "Berge schattieren" },
        onRotation = { called += "Kartendrehung" },
        onLibrary = { called += "Bibliothek" },
        onImportFile = { called += "Datei hinzufügen" },
        onShareLocation = { called += "Standort teilen" },
        onHelp = { called += "Hilfe" },
        onSettings = { called += "Einstellungen" },
        onBackToStart = { called += "Zurück zum Start" },
    )

    private val places = listOf(
        "Finden" to listOf("Ort suchen", "In der Nähe", "Koordinaten"),
        "Planen" to listOf("Route planen", "Rundtour", "Strecke messen", "Wetter"),
        "Unterwegs" to listOf("Parkplatz", "Zurück zum Start", "Punkt auf der Karte", "Große Anzeige", "GPS & Kompass"),
        "Karte" to listOf("Karte wählen", "Daten für diese Gegend", "Wandern oder Rad", "Berge schattieren", "Kartendrehung"),
        "Touren" to listOf("Bibliothek", "Datei hinzufügen"),
        "Hilfe" to listOf("Standort teilen", "Hilfe", "Einstellungen"),
    )

    private fun showContent(fontScale: Float = 1f, blocked: Map<MenuEntry, Int> = emptyMap()) =
        rule.show(fontScale) { ToolboxContent(blocked, onPick = { it.run(actions) }, onClose = { closed++ }) }

    private fun entry(text: String) = rule.onNode(hasText(text) and hasClickAction() and hasAnyAncestor(hasTestTag(MENU_ENTRIES_TAG)))

    private fun tapEverything() {
        places.forEach { (group, entries) ->
            // „Hilfe“ heißen die Gruppe und ein Eintrag darin: Nur die Gruppe lässt sich auswählen.
            rule.onNode(hasText(group) and isSelectable()).performScrollTo().performClick().assertIsSelected()
            entries.forEach { entry(it).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick() }
        }
        assertEquals(places.flatMap { it.second }, called)
        assertEquals("jeder Eintrag kommt vor", MenuEntry.entries.size, called.size)
    }

    @Test
    fun everyEntryCallsItsOwnHandler() {
        showContent()
        tapEverything()
    }

    @Test
    fun everyEntryIsReachableAtLargeFont() {
        showContent(fontScale = 2f)
        tapEverything()
    }

    /** Wunsch des Besitzers, 22.12.2026: Die App hat keine Notfall-Seite mehr. */
    private fun noGroupLeadsToAnAlarmPage(fontScale: Float) {
        showContent(fontScale)
        places.forEach { (group, entries) ->
            rule.onNode(hasText(group) and isSelectable()).performScrollTo().performClick().assertIsSelected()
            entry(entries.first()).assertIsDisplayed()
            rule.onAllNodesWithText("Notfall", substring = true, ignoreCase = true, useUnmergedTree = true).assertCountEquals(0)
        }
    }

    @Test
    fun noGroupLeadsToAnAlarmPage() = noGroupLeadsToAnAlarmPage(1f)

    @Test
    fun noGroupLeadsToAnAlarmPageAtLargeFont() = noGroupLeadsToAnAlarmPage(2f)

    /** Kopf: „Menü“ links, „Schließen“ rechts in einer Zeile, gleich darunter die Gruppen. */
    private fun headerIsOneTidyRow(fontScale: Float) {
        showContent(fontScale)
        val title = rule.onNodeWithText("Menü").assertIsDisplayed().getUnclippedBoundsInRoot()
        val button = rule.onNodeWithText("Schließen").assertIsDisplayed().assertHeightIsAtLeast(48.dp).getUnclippedBoundsInRoot()
        val root = rule.onRoot().getUnclippedBoundsInRoot()
        assertTrue("nebeneinander: $title, $button", title.right <= button.left && title.top < button.bottom && button.top < title.bottom)
        assertTrue("ganz im Bild: $button in $root", button.right <= root.right && title.left >= root.left)
        val groups = rule.onNode(hasText("Finden") and isSelectable()).getUnclippedBoundsInRoot()
        val header = maxOf(title.bottom, button.bottom)
        assertTrue("Lücke unter dem Kopf: ${groups.top - header}", groups.top - header in (-1).dp..8.dp)
        rule.onNodeWithText("Schließen").performClick()
        assertEquals(1, closed)
        assertTrue(called.isEmpty())
    }

    @Test
    fun headerIsOneTidyRow() = headerIsOneTidyRow(1f)

    @Test
    fun headerIsOneTidyRowAtLargeFont() = headerIsOneTidyRow(2f)

    @Test
    fun startsWithOnTheWayWhereThePointOnTheMapIs() {
        showContent()
        rule.onNodeWithText("Unterwegs").assertIsSelected()
        entry("Punkt auf der Karte").assertIsDisplayed()
    }

    @Test
    fun blockedEntryStaysVisibleAndNamesTheReason() {
        showContent(blocked = blockedEntries(planning = false, navigating = true, hasMap = true))
        rule.onNodeWithText("Planen").performClick()
        rule.onAllNodesWithText("Erst die Navigation beenden.", useUnmergedTree = true).assertCountEquals(2)[0].assertIsDisplayed()
        listOf("Route planen", "Rundtour").forEach { entry(it).assertIsNotEnabled().performClick() }
        assertTrue("gesperrt, aber ausgelöst: $called", called.isEmpty())
        entry("Strecke messen").performClick()
        assertEquals("Messen stört die Navigation nicht", listOf("Strecke messen"), called)
    }

    @Test
    fun openPlannerBlocksPlanningAgain() {
        assertEquals(setOf(MenuEntry.PLAN_ROUTE), blockedEntries(planning = true, navigating = false, hasMap = true).keys)
        assertTrue(blockedEntries(planning = false, navigating = false, hasMap = true).isEmpty())
    }

    @Test
    fun withoutMapPlanningNamesTheReasonAndTheRestStays() {
        val blocked = blockedEntries(planning = false, navigating = false, hasMap = false)
        val needMap = setOf(MenuEntry.PLAN_ROUTE, MenuEntry.ROUND_TRIP, MenuEntry.MEASURE, MenuEntry.MAP_POINT)
        assertEquals("nur diese brauchen eine Karte", needMap, blocked.keys)
        showContent(blocked = blocked)
        rule.onNodeWithText("Planen").performClick()
        rule.onAllNodesWithText("Erst eine Karte hinzufügen.", useUnmergedTree = true).assertCountEquals(3)[0].assertIsDisplayed()
        listOf("Route planen", "Rundtour", "Strecke messen").forEach { entry(it).assertIsNotEnabled().performClick() }
        assertTrue("gesperrt, aber ausgelöst: $called", called.isEmpty())
    }

    @Test
    fun backToStartNeedsARunningRecording() {
        showContent(blocked = blockedEntries(planning = false, navigating = false, hasMap = true, recording = false))
        rule.onNodeWithText("Das geht nur, während du aufzeichnest.", useUnmergedTree = true).assertIsDisplayed()
        entry("Zurück zum Start").assertIsNotEnabled().performClick()
        assertTrue("gesperrt, aber ausgelöst: $called", called.isEmpty())
    }

    @Test
    fun withoutAMapThePointOnTheMapNamesTheReason() {
        showContent(blocked = blockedEntries(planning = true, navigating = false, hasMap = false))
        rule.onNodeWithText("Erst eine Karte hinzufügen.", useUnmergedTree = true).assertIsDisplayed()
        entry("Punkt auf der Karte").assertIsNotEnabled().performClick()
        assertTrue("gesperrt, aber ausgelöst: $called", called.isEmpty())
    }

    @Test
    fun closeOnlyCloses() {
        showContent()
        rule.onNodeWithText("Schließen").performClick()
        assertEquals(1, closed)
        assertTrue(called.isEmpty())
    }

    @Test
    fun choiceMarksTheCurrentOptionAndClosesBeforePicking() {
        val log = mutableListOf<String>()
        rule.show(2f) {
            ChoiceContent(
                "Kartendrehung",
                listOf(
                    ChoiceOption("Norden oben", true) { log += "Norden" },
                    ChoiceOption("Blickrichtung oben", false) { log += "Blick" },
                    ChoiceOption("Karte hinzufügen …", null) { log += "Neu" },
                ),
                onClose = { log += "zu" },
            )
        }
        rule.onNodeWithText("Norden oben").assertIsSelected()
        rule.onNodeWithText("Blickrichtung oben").performClick()
        rule.onNodeWithText("Karte hinzufügen …").performClick()
        assertEquals(listOf("zu", "Blick", "zu", "Neu"), log)
    }
}
