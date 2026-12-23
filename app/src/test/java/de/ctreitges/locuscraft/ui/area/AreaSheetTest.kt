package de.ctreitges.locuscraft.ui.area

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.area.AreaSizes
import de.ctreitges.locuscraft.area.Closing
import de.ctreitges.locuscraft.area.ClosingSentence
import de.ctreitges.locuscraft.area.DataState
import de.ctreitges.locuscraft.area.LoadPart
import de.ctreitges.locuscraft.area.LoadPlan
import de.ctreitges.locuscraft.area.MapCase
import de.ctreitges.locuscraft.area.MapPart
import de.ctreitges.locuscraft.area.PartKind
import de.ctreitges.locuscraft.routing.files.DownloadProgress
import de.ctreitges.locuscraft.ui.components.show
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Das Blatt mit seinen drei Zeilen: Jeder Knopf löst genau sein Ziel aus, jede Zeile ist für TalkBack ein Satz. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AreaSheetTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val called = mutableListOf<String>()
    private val actions = AreaActions(
        onGetMap = { called += "Karte holen" },
        onShowMap = { called += "zeigen $it" },
        onBrowser = { called += "Browser" },
        onShowMaps = { called += "Karten ansehen" },
    )
    private val loadActions = AreaLoadActions(
        onLoad = { row -> called += "${row.button} ${row.parts.map { it.name }}" },
        onLoadAll = { called += "alles ${it.routing + it.elevation}" },
        onCancel = { called += "abbrechen" },
    )

    private val mapRow = AreaRow(PartKind.MAP, RowStand.OnPhone(DataState.MISSING), RowButton.GET_MAP, mapPart = MapPart.MID, mapCase = MapCase.MISSING)
    private val routes = AreaRow(
        PartKind.ROUTING, RowStand.OnPhone(DataState.MISSING), RowButton.LOAD, listOf(LoadPart(PartKind.ROUTING, "E5_N50")), AreaSizes.routing(listOf("E5_N50")),
    )
    private val heights = AreaRow(PartKind.ELEVATION, RowStand.OnPhone(DataState.PRESENT))
    private val all = AreaFooter.LoadAll(LoadPlan(emptyList(), listOf("E5_N50"), null), AllLabel.ROUTES)

    private var view by mutableStateOf<AreaView?>(null)
    private fun showSheet(fontScale: Float = 1f) = rule.show(fontScale) { AreaSheetContent(view, actions, loadActions, onClose = { called += "zu" }) }

    /** Tippt den Knopf und gibt zurück, was er ausgelöst hat. */
    private fun tap(label: String): List<String> {
        called.clear()
        rule.onNodeWithText(label).performClick()
        rule.waitForIdle()
        return called.toList()
    }

    @Test
    fun whileReadingTheSheetSaysSo() {
        showSheet()
        rule.onNodeWithText("Einen Moment …").assertIsDisplayed()
        assertEquals(listOf("zu"), tap("Schließen"))
    }

    @Test
    fun threeRowsStandInOrderAndEveryButtonDoesItsOwnThing() {
        view = AreaView(listOf(mapRow, routes, heights), all)
        showSheet()
        val tops = listOf("Zeigt Wege, Orte und Berge.", "Damit plant die App Wege ohne Internet.", "Zeigt, wo es bergauf geht.")
            .map { rule.onNodeWithText(it, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y }
        assertEquals(tops.sorted(), tops)
        assertEquals(listOf("Karte holen"), tap("Karte holen"))
        assertEquals(listOf("LOAD [E5_N50]"), tap("Laden"))
        assertEquals(listOf("alles [E5_N50]"), tap("Offline-Routen laden · etwa 183 MB"))
    }

    @Test
    fun theOtherButtonsReachTheirTargetToo() {
        fun mapButton(button: RowButton, stand: RowStand, choice: String? = null) = AreaRow(PartKind.MAP, stand, button, choice = choice)
        view = AreaView(listOf(mapButton(RowButton.SHOW_MAP, RowStand.NotChosen, "eifel.pmtiles"), routes, heights), AreaFooter.Cancel(elsewhere = false))
        showSheet()
        assertEquals(listOf("zeigen eifel.pmtiles"), tap("Diese Karte zeigen"))
        assertEquals(listOf("abbrechen"), tap("Abbrechen"))
        view = view!!.copy(rows = listOf(mapButton(RowButton.BROWSER, RowStand.Abroad), routes, heights))
        assertEquals(listOf("Browser"), tap("Karte im Browser holen"))
        listOf(RowButton.RELOAD to "Neu laden", RowButton.AGAIN to "Noch einmal", RowButton.ANYWAY to "Trotzdem laden").forEach { (button, label) ->
            view = view!!.copy(rows = listOf(mapRow, routes.copy(button = button), heights))
            assertEquals(listOf("$button [E5_N50]"), tap(label))
        }
    }

    @Test
    fun nothingLeftToLoadShowsASentenceInsteadOfTheButton() {
        view = AreaView(listOf(mapRow, routes.copy(button = null), heights), AreaFooter.Done(Closing(ClosingSentence.MAP_MISSING, true, true)))
        showSheet()
        rule.onNodeWithText("Routen und Höhen sind da. Die Karte fehlt noch. Tippe bei „Karte“ auf „Karte holen“.").performScrollTo().assertIsDisplayed()
        view = view!!.copy(footer = AreaFooter.Cancel(elsewhere = true))
        rule.onNodeWithText("Die App lädt gerade Daten für eine andere Gegend.").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Abbrechen").assertIsDisplayed()
    }

    @Test
    fun talkBackGetsOneSentencePerRowAndNeverTheRunningNumbers() {
        fun loading(received: Long) = routes.copy(stand = RowStand.Loading(DownloadProgress("E5_N50", received, 182_938_623)), button = null)
        view = AreaView(listOf(mapRow, loading(50_000_000), heights), AreaFooter.Cancel(elsewhere = false))
        showSheet()
        fun heard() = rule.onNodeWithContentDescription("Offline-Routen, lädt, 25 Prozent").fetchSemanticsNode().config
            .filter { it.key == SemanticsProperties.Text || it.key == SemanticsProperties.ContentDescription || it.key == SemanticsProperties.ProgressBarRangeInfo }
            .associate { it.key.name to "${it.value}" }
        val before = heard()
        val row = rule.onNodeWithContentDescription("Offline-Routen, lädt, 25 Prozent").fetchSemanticsNode().config
        assertEquals(listOf("Offline-Routen", "Damit plant die App Wege ohne Internet."), row.getOrNull(SemanticsProperties.Text)?.map { it.text })
        assertEquals("der Balken meldet jede Änderung", null, row.getOrNull(SemanticsProperties.ProgressBarRangeInfo))
        view = view!!.copy(rows = listOf(mapRow, loading(60_000_000), heights))
        rule.waitForIdle()
        assertEquals("zehn Megabyte weiter hört TalkBack nichts Neues", before, heard())
        rule.onNodeWithContentDescription("Höhendaten, ist da").assertHeightIsAtLeast(76.dp)
    }

    @Test
    fun atTwiceTheFontSizeTheButtonStandsBelowTheText() {
        view = AreaView(listOf(mapRow, routes, heights), all)
        showSheet(fontScale = 2f)
        val text = rule.onNodeWithText("Damit plant die App Wege ohne Internet.", useUnmergedTree = true).performScrollTo().fetchSemanticsNode()
        val button = rule.onNodeWithContentDescription("Offline-Routen laden").performScrollTo().fetchSemanticsNode()
        assertTrue("nebeneinander", button.positionInRoot.y >= text.positionInRoot.y || button.size.width > text.size.width)
        assertEquals("so breit wie die Zeile", 411 - 2 * 20, (button.size.width / rule.density.density).toInt())
        rule.onNodeWithText("Offline-Routen laden · etwa 183 MB").assertIsDisplayed()
    }
}
