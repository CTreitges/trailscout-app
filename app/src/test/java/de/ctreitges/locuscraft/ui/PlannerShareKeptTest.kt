package de.ctreitges.locuscraft.ui

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.io.ExportTarget
import de.ctreitges.locuscraft.io.GeoFormat
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.components.show
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Abnahme F21: „Als welche Datei teilen?“ im Planer übersteht Drehen und Schriftwechsel und teilt dieselbe Route. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlannerShareKeptTest {
    @get:Rule
    val rule = createComposeRule()

    private val tiles = WorkBench.tileDir("E5_N50")
    private var bench by mutableStateOf(WorkBench(tileDir = tiles))
    private val title get() = rule.onNodeWithText("Als welche Datei teilen?")
    private val closeQuestion get() = rule.onNodeWithText("Geplante Route verwerfen?")
    private lateinit var back: OnBackPressedDispatcher

    private fun finish() {
        rule.runOnIdle { bench.finish() }
        rule.waitForIdle()
    }

    private fun rotate() {
        rule.runOnIdle { bench = bench.rotated() }
        rule.waitForIdle()
    }

    /** Radroute über drei Punkte, die Formatwahl steht offen; gibt ihre Linie zurück. */
    private fun chooseFormat(): List<GeoPoint> {
        rule.show(1f) {
            back = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            bench.Screen()
        }
        rule.runOnIdle { bench.planner.load(listOf(WorkBench.HERE, WorkBench.PLACE, GeoPoint(50.36, 6.99)), RoutingProfile.BIKE) }
        finish()
        rule.runOnIdle { bench.planner.sharing = true }
        title.assertExists()
        return bench.drawn.route
    }

    private fun pick(label: String) = rule.onNodeWithText(label).performClick().also { rule.waitForIdle() }

    /** Genau einmal geteilt, und zwar [route] im Format [format]. */
    private fun assertShared(route: List<GeoPoint>, format: GeoFormat) {
        val draft = bench.shared.single() as ExportTarget.Draft
        assertEquals(route, draft.points.map { GeoPoint(it.lat, it.lon) })
        assertEquals(listOf(format), bench.sharedAs)
        title.assertDoesNotExist()
    }

    @Test
    fun staysOpenAndSharesTheSameRoute() {
        val route = chooseFormat()
        rotate()
        finish()
        title.assertExists()
        assertTrue("noch nichts geteilt", bench.shared.isEmpty())
        pick("KML – für Google Earth")
        assertShared(route, GeoFormat.KML)
    }

    /** Nach dem Drehen rechnet der Planer neu: Wer schneller wählt, bekommt die Route, sobald sie steht. */
    @Test
    fun aChoiceWhileTheRouteIsCalculatedIsNotLost() {
        val route = chooseFormat()
        rotate()
        pick("KMZ – KML gepackt")
        title.assertDoesNotExist()
        assertTrue("rechnet noch", bench.shared.isEmpty())
        finish()
        assertShared(route, GeoFormat.KMZ)
    }

    /** Gewählt und gleich noch einmal gedreht: Es fragt lieber noch einmal, als nichts zu tun. */
    @Test
    fun turningAgainBeforeTheRouteIsReadyAsksAgain() {
        val route = chooseFormat()
        rotate()
        pick("KMZ – KML gepackt")
        rotate()
        finish()
        title.assertExists()
        pick("GPX – für Locus und die meisten Apps")
        assertShared(route, GeoFormat.GPX)
    }

    @Test
    fun cancelAfterTurningSharesNothingAndKeepsTheRoute() {
        val route = chooseFormat()
        rotate()
        pick("Abbrechen")
        finish()
        title.assertDoesNotExist()
        assertTrue(bench.shared.isEmpty())
        assertEquals(route, bench.drawn.route)
        rotate()
        finish()
        title.assertDoesNotExist()
    }

    /** Die Daten für die Gegend sind weg, also auch die Route: Die Formatwahl geht still zu und kommt nicht wieder. */
    @Test
    fun withoutTheRouteItClosesSilently() {
        chooseFormat()
        rotate()
        finish()
        title.assertExists()
        assertTrue(File(tiles, "E5_N50.rd5").delete())
        rotate()
        finish()
        assertTrue("Route noch da", bench.drawn.route.isEmpty())
        title.assertDoesNotExist()
        assertTrue(bench.shared.isEmpty())
        File(tiles, "E5_N50.rd5").writeText("x")
        rotate()
        finish()
        assertTrue("Route fehlt", bench.drawn.route.isNotEmpty())
        title.assertDoesNotExist()
    }

    /** Format gewählt und dann Zurück, solange die Route noch rechnet: Jetzt geht es um das Verwerfen, nicht mehr um das Teilen. */
    private fun chooseAndGoBackWhileCalculating(): List<GeoPoint> {
        val route = chooseFormat()
        rotate()
        pick("KMZ – KML gepackt")
        rule.runOnIdle { back.onBackPressed() }
        closeQuestion.assertExists()
        return route
    }

    @Test
    fun nothingIsSharedOverTheQuestionToDiscard() {
        val route = chooseAndGoBackWhileCalculating()
        finish()
        assertEquals("Route fertig", route, bench.drawn.route)
        closeQuestion.assertExists()
        assertEquals("geteilt, während die Frage offen ist", emptyList<GeoFormat>(), bench.sharedAs)
        pick("Weiter planen")
        finish()
        assertEquals("geteilt nach „Weiter planen“", emptyList<GeoFormat>(), bench.sharedAs)
        // Wer jetzt teilen will, kann es wie immer.
        rule.runOnIdle { bench.planner.sharing = true }
        pick("KML – für Google Earth")
        assertShared(route, GeoFormat.KML)
    }

    @Test
    fun onlyTheQuestionToDiscardIsThereAfterTurningAgain() {
        chooseAndGoBackWhileCalculating()
        rotate()
        closeQuestion.assertExists()
        title.assertDoesNotExist()
        finish()
        closeQuestion.assertExists()
        title.assertDoesNotExist()
        assertEquals(emptyList<GeoFormat>(), bench.sharedAs)
    }
}
