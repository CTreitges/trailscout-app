package de.ctreitges.locuscraft.ui.area

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.area.DataState
import de.ctreitges.locuscraft.area.LoadFailure
import de.ctreitges.locuscraft.area.LoadPart
import de.ctreitges.locuscraft.area.LoadPlan
import de.ctreitges.locuscraft.area.LoadSize
import de.ctreitges.locuscraft.area.MapCase
import de.ctreitges.locuscraft.area.MapPart
import de.ctreitges.locuscraft.area.PartKind
import de.ctreitges.locuscraft.routing.files.DownloadOwner
import de.ctreitges.locuscraft.routing.files.DownloadProgress
import de.ctreitges.locuscraft.ui.MenuSheet
import de.ctreitges.locuscraft.ui.components.firstLine
import de.ctreitges.locuscraft.ui.components.needlesslySplitWords
import de.ctreitges.locuscraft.ui.theme.TrailScoutTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Jeder Stand des Blatts ist ganz zu lesen und jeder Knopf zu treffen: hochkant und quer, 100 % und 200 % Schrift, mit der Dichte
 * des Pixel 9 (420 dpi, größte Anzeigegröße 540 dpi). Die Höhe einer Zeile ist gemessen, nie gerechnet.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AreaSheetFitTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val size = LoadSize(182_938_623)
    private val part = listOf(LoadPart(PartKind.ROUTING, "E5_N50"))
    private fun map(stand: RowStand, button: RowButton?, case: MapCase = MapCase.MISSING) =
        AreaRow(PartKind.MAP, stand, button, mapPart = MapPart.MID, mapCase = case, choice = "eifel.pmtiles")
    private fun routes(stand: RowStand, button: RowButton? = null) = AreaRow(PartKind.ROUTING, stand, button, part, size)
    private fun heights(stand: RowStand, button: RowButton? = null) = AreaRow(PartKind.ELEVATION, stand, button, size = LoadSize(20_000_000, 40_000_000))
    private fun onPhone(state: DataState) = RowStand.OnPhone(state, sinceMs = 1_700_000_000_000)
    private fun all(label: AllLabel) = AreaFooter.LoadAll(LoadPlan(listOf("N50E006"), listOf("E5_N50"), null), label)

    /** Zusammen jeder Stand und jeder Knopf mindestens einmal. */
    private val views = listOf(
        AreaView(
            listOf(map(onPhone(DataState.MISSING), RowButton.GET_MAP), routes(onPhone(DataState.MISSING), RowButton.LOAD), heights(onPhone(DataState.PARTIAL), RowButton.LOAD)),
            all(AllLabel.ROUTES_AND_ELEVATION),
        ),
        AreaView(
            listOf(map(RowStand.NotChosen, RowButton.SHOW_MAP, MapCase.NOT_CHOSEN), routes(onPhone(DataState.BROKEN), RowButton.RELOAD), heights(onPhone(DataState.UNAVAILABLE))),
            all(AllLabel.ROUTES),
        ),
        AreaView(
            listOf(map(RowStand.Abroad, RowButton.BROWSER, MapCase.ABROAD), routes(RowStand.WaitsForWifi, RowButton.ANYWAY), heights(RowStand.WaitsForInternet)),
            AreaFooter.Cancel(elsewhere = true),
        ),
        AreaView(
            listOf(
                map(onPhone(DataState.OLD), RowButton.GET_MAP, MapCase.SHOWN), routes(RowStand.Loading(DownloadProgress("E5_N50", 45_000_000, 182_938_623))),
                heights(RowStand.Next),
            ),
            AreaFooter.Cancel(elsewhere = false), isLoading = true,
        ),
        AreaView(
            listOf(
                map(onPhone(DataState.PRESENT), null, MapCase.SHOWN), routes(RowStand.Failed(LoadFailure.NoSpace(4_610_000_000, 2_190_000_000)), RowButton.AGAIN),
                heights(RowStand.Loading(null, DownloadOwner.SETTINGS)),
            ),
            all(AllLabel.ELEVATION),
        ),
    )

    private var view by mutableStateOf(views.first())
    private val texts by lazy { AreaTexts(rule.activity.resources) }

    private fun showSheet() = rule.setContent {
        TrailScoutTheme {
            MenuSheet({}, maxWidth = AREA_SHEET_WIDTH) {
                AreaSheetContent(view, AreaActions({}, {}, {}, {}), AreaLoadActions({}, {}, {}), onClose = {}, online = true, refused = true)
            }
        }
    }

    private fun shown(text: String) = rule.onNodeWithText(text, useUnmergedTree = true)
    private fun button(text: String) = rule.onNode(hasText(text) and hasClickAction())
    private fun bounds(node: SemanticsNodeInteraction): Rect = node.fetchSemanticsNode().boundsInRoot

    /** Ganz im Bild (nach dem Rollen), nichts gekürzt, kein Wort ohne Not getrennt. */
    private fun assertReadable(text: String, scroll: Boolean = true) {
        val node = shown(text)
        if (scroll) node.performScrollTo()
        val results = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        val layout = results.single()
        assertFalse("„$text“ läuft über", layout.didOverflowHeight)
        assertFalse("„$text“ gekürzt", (0 until layout.lineCount).any(layout::isLineEllipsized))
        assertEquals("„$text“ ohne Not getrennt", emptyList<String>(), layout.needlesslySplitWords())
        assertTrue("„$text“ ist nicht zu sehen", node.firstLine().isWhole)
    }

    private fun footerButton(view: AreaView) = when (val footer = view.footer) {
        is AreaFooter.LoadAll -> texts.loadAll(footer)
        is AreaFooter.Cancel -> "Abbrechen"
        is AreaFooter.Done, AreaFooter.None -> null
    }

    private fun assertEverythingReadable() {
        showSheet()
        for (shownView in views) {
            view = shownView
            rule.waitForIdle()
            shownView.rows.forEach { shownRow ->
                val row = texts.row(shownRow)
                // Die laufende Zahl steht nicht in der Semantik, damit TalkBack sie nicht vorliest. An derselben Stelle prüfen die
                // anderen Stände längere Sätze.
                val status = row.status.takeIf { shownRow.stand !is RowStand.Loading }
                (listOfNotNull(row.name, row.use, status) + row.details).forEach { assertReadable(it) }
                row.button?.takeIf { label -> shownView.rows.count { texts.row(it).button == label } == 1 }?.let { label ->
                    assertReadable(label)
                    assertBigEnough(label)
                }
            }
            if (shownView.offersLoading) assertReadable(text(R.string.areasheet_no_internet))
            if (shownView.isLoading) assertReadable(text(R.string.areasheet_keep_open))
            footerButton(shownView)?.let {
                assertReadable(it, scroll = false) // steht, ohne zu rollen
                assertBigEnough(it)
            }
        }
    }

    private fun text(id: Int) = rule.activity.getString(id)

    private fun assertBigEnough(label: String) {
        val height = button(label).fetchSemanticsNode().size.height
        assertTrue("„$label“ ist nur $height hoch", height >= with(rule.density) { 56.dp.roundToPx() } - 1)
    }

    @Test
    @Config(qualifiers = UPRIGHT, fontScale = 1f)
    fun upright() = assertEverythingReadable()

    @Test
    @Config(qualifiers = UPRIGHT, fontScale = 2f)
    fun uprightAt200Percent() = assertEverythingReadable()

    @Test
    @Config(qualifiers = UPRIGHT_LARGE, fontScale = 2f)
    fun uprightWithTheLargestDisplaySizeAt200Percent() = assertEverythingReadable()

    @Test
    @Config(qualifiers = ACROSS, fontScale = 1f)
    fun across() = assertEverythingReadable()

    @Test
    @Config(qualifiers = ACROSS, fontScale = 2f)
    fun acrossAt200Percent() = assertEverythingReadable()

    @Test
    @Config(qualifiers = ACROSS_LARGE, fontScale = 2f)
    fun acrossWithTheLargestDisplaySizeAt200Percent() = assertEverythingReadable()

    @Test
    @Config(qualifiers = ACROSS)
    fun acrossTheButtonStandsBesideTheRowsAndTheSheetStaysNarrow() {
        showSheet()
        val load = bounds(button(footerButton(view)!!))
        val row = bounds(shown("Zeigt Wege, Orte und Berge."))
        assertTrue("„Alles laden“ steht nicht rechts: $load neben $row", load.left >= row.right && load.top < row.bottom)
        // Von der linken Kante des Titels bis zur rechten von „Schließen“, plus die Ränder (20 und 8 dp).
        val width = with(rule.density) { (bounds(button("Schließen")).right - bounds(shown("Daten für diese Gegend")).left).toDp() } + 28.dp
        assertTrue("$width breit", width in 555.dp..561.dp)
    }

    @Test
    @Config(qualifiers = UPRIGHT)
    fun uprightTheButtonStandsBelowTheRows() {
        showSheet()
        val load = bounds(button(footerButton(view)!!))
        val row = bounds(shown("Zeigt, wo es bergauf geht."))
        assertTrue("„Alles laden“ steht nicht unten: $load unter $row", load.top >= row.bottom)
        assertEquals("so breit wie das Blatt", 371f, with(rule.density) { load.width.toDp() }.value, 1f)
    }

    private companion object {
        const val UPRIGHT = "w411dp-h923dp-420dpi"
        const val UPRIGHT_LARGE = "w320dp-h718dp-540dpi"
        const val ACROSS = "w923dp-h411dp-land-420dpi"
        const val ACROSS_LARGE = "w718dp-h320dp-land-540dpi"
    }
}
