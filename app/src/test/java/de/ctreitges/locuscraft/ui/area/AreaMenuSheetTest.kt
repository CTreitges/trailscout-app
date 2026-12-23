package de.ctreitges.locuscraft.ui.area

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.area.AreaData
import de.ctreitges.locuscraft.area.AreaQueueBench
import de.ctreitges.locuscraft.area.PhoneMaps
import de.ctreitges.locuscraft.map.MapPosition
import de.ctreitges.locuscraft.map.VisibleBox
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.theme.TrailScoutTheme
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.pow

/** Das Blatt aus dem Menü mit echten Dateien (hier: keinen): feste Gegend, „Näher heran“ und die Wahl ohne Karte und Standort. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AreaMenuSheetTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val disk = TemporaryFolder()
    private val restoring = StateRestorationTester(rule)

    private var hasMap = true
    private var view = MapPosition(GeoPoint(50.4, 6.5), 12.0)
    private var here: GeoPoint? = null
    private var open by mutableStateOf(true)
    private val bench by lazy { AreaQueueBench(TestScope(), disk.newFolder("schlange")) }

    private val finder = AreaFinder(
        { hasMap }, { true }, { view.center?.takeIf { hasMap }?.let { VisibleBox.of(it, 1080, 1900, view.bearing, 256 * 2.0.pow(view.zoom)) } },
        { view }, { view = it }, { here },
    )

    private fun source(): AreaSource {
        val empty = disk.root
        return AreaSource(bench.queue, flowOf(0), flowOf(emptyMap()), read = { region, unavailable ->
            AreaData.read(region, PhoneMaps.read(empty, empty, null), empty, empty, emptySet(), unavailable, nowMs = 0)
        })
    }

    private fun showSheet() = restoring.setContent {
        TrailScoutTheme {
            Text("Karte dahinter")
            if (open) AreaMenuSheet(finder, { source() }, AreaActions({}, {}, {}, {}, {}, {}), onClose = { open = false })
        }
    }

    /** Gelesen wird nebenher: warten, bis [text] dasteht. */
    private fun awaitText(text: String) {
        rule.waitUntil(10_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(text).assertIsDisplayed()
    }

    private fun count(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().size

    @Test
    fun theAreaStaysWhenTheMapMovesOnAndWhenThePhoneIsTurned() {
        showSheet()
        awaitText(MID)
        view = MapPosition(GeoPoint(48.0, 11.0), 12.0)
        rule.waitForIdle()
        assertEquals("die Karte läuft weiter, das Blatt nicht", 1, count(MID))
        restoring.emulateSavedInstanceStateRestore()
        awaitText(MID)
        assertEquals(0, count(SOUTH))
        assertEquals("Öffnen lädt nichts", emptyList<String>(), bench.started)
    }

    @Test
    fun aVeryLargeAreaOffersOnlyToZoomInAndThenFillsTheSheet() {
        view = view.copy(zoom = 7.0)
        showSheet()
        awaitText("Du siehst gerade ein sehr großes Gebiet.")
        assertEquals("keine Lade-Knöpfe", 0, count("Laden") + count("Karte holen"))
        restoring.emulateSavedInstanceStateRestore()
        awaitText("Näher heran")
        rule.onNodeWithText("Näher heran").performClick()
        awaitText(MID)
        assertEquals(2, count("Laden"))
        assertEquals(0, count("Näher heran"))
        assertEquals(GeoPoint(50.4, 6.5), view.center)
        assertEquals("Näher heran lädt nichts", emptyList<String>(), bench.started)
    }

    @Test
    fun withoutAMapTheSheetShowsTheAreaAroundTheOwnLocation() {
        hasMap = false
        here = GeoPoint(48.0, 11.0)
        showSheet()
        awaitText(SOUTH)
        assertEquals(2, count("Laden"))
    }

    @Test
    fun withoutMapAndLocationTheUserPicksAPartOfGermany() {
        hasMap = false
        val parts = listOf("Im Norden" to NORTH, "In der Mitte" to MID, "Im Süden" to SOUTH)
        showSheet()
        for ((button, needed) in parts) {
            awaitText("Wo in Deutschland willst du wandern?")
            assertEquals(parts.map { 1 }, parts.map { count(it.first) })
            rule.onNodeWithText(button).performClick()
            awaitText(needed)
            restoring.emulateSavedInstanceStateRestore()
            awaitText(needed)
            open = false
            rule.waitForIdle()
            open = true
        }
        awaitText("Wo in Deutschland willst du wandern?") // eine alte Wahl gilt beim nächsten Öffnen nicht mehr
    }

    private companion object {
        const val NORTH = "Du brauchst den Teil Nord (Germany-North)."
        const val MID = "Du brauchst den Teil Mitte (Germany-Mid)."
        const val SOUTH = "Du brauchst den Teil Süd (Germany-South)."
    }
}
