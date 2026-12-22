package de.ctreitges.locuscraft.ui

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.compass.Heading
import de.ctreitges.locuscraft.compass.HeadingOrigin
import de.ctreitges.locuscraft.library.Library
import de.ctreitges.locuscraft.library.MemoryLibraryDao
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.ui.library.UndoDelete
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Eine Meldung wird wieder sichtbar, weil etwas darüber zugeht: Ihre Knöpfe ruhen dann von vorn. Gebaut wie MainScreen
 * und MainOverlays. Prüfung TF-UNDO, Runde 2, Proben r1 bis r3, f und t.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
class CoveredMessageTest {
    @get:Rule
    val rule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val lib = MemoryLibraryDao()
    private val undo = UndoDelete()
    private val messages = MapMessages(context.resources, undo)
    private val library = LibraryController(
        context, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), lib, undoDelete = undo, onUndoable = messages::say,
    ) { messages.say(it) }

    private var compass by mutableStateOf(false)
    private var openAndroMaps by mutableStateOf(false)

    /** Suche, Wetter, Hilfe, Einstellungen, Formulare: für die Meldung alle gleich, sie verdecken die Karte. */
    private var covered by mutableStateOf(false)

    /** false = Menü, Dialog oder eine andere App liegt davor. */
    private var focused by mutableStateOf(true)
    private val window = object : WindowInfo {
        override val isWindowFocused get() = focused
    }
    private val insets = PaddingValues(top = 40.dp, bottom = 24.dp)

    private fun show() = rule.setContent {
        CompositionLocalProvider(LocalWindowInfo provides window) {
            val conditions = NoticeConditions()
            val effects = NoticeEffects(undo = library::undo, forgetUndo = library::forgetUndo)
            val overlay = library.screen != Screen.MAP || compass || covered
            val notice = messages.shown(conditions)
            MessageTouch(notice, uncovered = !overlay && !library.showsNotice) {
                messages.leave(it)
                library.forgetUndo(it)
            }
            MapScreen(
                mapView = remember { View(context) },
                state = MapScreenState(hasMap = true, openAndroMaps = openAndroMaps, follow = FollowState.OFF, message = notice?.message),
                actions = MapScreenActions(
                    onFollow = {},
                    onMessageClose = { notice?.let { messages.close(it, conditions, effects) } },
                    onMessageAction = { notice?.let { messages.act(it, conditions, effects) } },
                    onMessageTimeout = { notice?.let(messages::expire) },
                ),
                insets = insets,
                onTop = !overlay,
            )
            val recent = messages.recent()
            if (library.screen == Screen.LIBRARY) {
                val tracks by remember { lib.observeSavedTracks() }.collectAsState(initial = emptyList())
                val points by remember { lib.observePoints() }.collectAsState(initial = emptyList())
                MessageTouch(recent, uncovered = !compass && !covered && !library.showsNotice) {
                    messages.leave(it)
                    library.forgetUndo(it)
                }
                ScreenOverlay {
                    LibraryScreen(
                        Library.groups(emptyList(), tracks, points), emptyMap(), recent?.text,
                        library.actions(onShowTrack = {}, onImportFile = {}, onUndo = { messages.undo(recent, library::undo) }),
                        Modifier.padding(insets), ui = library.ui, undo = recent?.undo,
                    )
                }
            }
            if (compass) {
                ScreenOverlay {
                    CompassScreen(
                        CompassUi(true, null, false, Heading(120.0, HeadingOrigin.SENSOR), true, false, null),
                        {}, onClose = { compass = false }, modifier = Modifier.padding(insets),
                    )
                }
            }
        }
    }

    private fun advance(ms: Long) {
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(ms)
        rule.waitForIdle()
    }

    private fun onUi(ms: Long, action: () -> Unit) {
        rule.runOnUiThread(action)
        advance(ms)
    }

    private fun track(name: String): TrackEntity = runBlocking {
        val id = lib.insertTrack(TrackEntity(name = name, startedAtMillis = 1_700_000_000_000, endedAtMillis = 1_700_003_600_000))
        lib.insertTrackPoints((0 until 200).map { TrackPointEntity(trackId = id, lat = 50.3 + it / 5000.0, lon = 6.9, timeMillis = 1_700_000_000_000 + it * 10_000, altitudeM = null) })
        lib.track(id)!!
    }

    private fun inMessage(text: String) = rule.onNode(hasText(text) and hasClickAction() and hasAnyAncestor(hasTestTag(MAP_MESSAGE_TAG)))
    private fun inLibrary(text: String) = rule.onNode(hasText(text) and hasClickAction() and !hasAnyAncestor(hasTestTag(MAP_MESSAGE_TAG)))
    private fun points() = runBlocking { lib.allPoints() }.size
    private fun waiting() = undo.waiting.map { it.name }
    private fun tap(button: SemanticsNodeInteraction) {
        button.performClick()
        rule.waitForIdle()
    }

    private fun quickPoint() = onUi(3_000) { library.quickPoints.add(50.3, 6.9) }

    /** Lage eines Knopfs auf dem Bildschirm in dp: links, oben, rechts, unten. Ein Dialog sitzt mittig zwischen den Systemleisten. */
    private fun rect(node: SemanticsNodeInteraction, dialog: Boolean): List<Float> {
        val b = node.getUnclippedBoundsInRoot()
        if (!dialog) return listOf(b.left.value, b.top.value, b.right.value, b.bottom.value)
        val root = rule.onNode(isRoot() and hasAnyDescendant(isDialog())).fetchSemanticsNode().size
        val density = rule.density.density
        val screen = context.resources.configuration
        val space = screen.screenHeightDp - 64f
        val tall = minOf(root.height / density, space)
        val x = (screen.screenWidthDp - root.width / density) / 2
        val bottom = 40 + (space + tall) / 2 - (root.height / density - b.bottom.value)
        return listOf(b.left.value + x, bottom - (b.bottom.value - b.top.value), b.right.value + x, bottom)
    }

    /** Doppeltipp auf „Auf der Karte zeigen“: Der zweite Tipp landet auf der Meldung, die darunter zum Vorschein kommt. */
    private fun doubleTapOnShowTrack(oam: Boolean) {
        openAndroMaps = oam
        track("Ahrtal")
        show()
        quickPoint()
        onUi(4_000) { library.screen = Screen.LIBRARY }
        rule.onNode(hasText("Ahrtal")).performClick()
        advance(1_500)
        val button = rule.onNode(hasText("Auf der Karte zeigen") and hasClickAction())
        val from = rect(button, dialog = true)
        button.performClick()
        advance(150)
        val undoAt = rect(inMessage(UNDO), dialog = false)
        val y = (from[1] + from[3]) / 2
        assertTrue("der zweite Tipp trifft „Rückgängig“", y > undoAt[1] && y < undoAt[3])
        val density = rule.density.density
        rule.onNode(isRoot()).performTouchInput { click(Offset((undoAt[0] + undoAt[2]) / 2 * density, y * density)) }
        rule.waitForIdle()
        assertEquals("Schnellpunkt bleibt", 1, points())
        advance(1_050)
        tap(inMessage(UNDO))
        assertEquals("nach der Sekunde wirkt „Rückgängig“", 0, points())
    }

    @Test
    fun r1_doubleTapOnShowTrackKeepsTheQuickPoint() = doubleTapOnShowTrack(oam = true)

    @Test
    fun r2_doubleTapOnShowTrackKeepsTheQuickPointWithMapLibre() = doubleTapOnShowTrack(oam = false)

    @Test
    @Config(qualifiers = "w411dp-h923dp")
    fun r3_doubleTapOnShowTrackKeepsTheQuickPointOnATallerScreen() = doubleTapOnShowTrack(oam = true)

    /** Alles, was über der Karte zugehen kann. */
    private val covers = listOf<Pair<String, (Boolean) -> Unit>>(
        "Kompass" to { compass = it },
        "Suche, Wetter, Hilfe, Formular" to { covered = it },
        "Einstellungen" to { library.screen = if (it) Screen.SETTINGS else Screen.MAP },
        "Bibliothek" to { library.screen = if (it) Screen.LIBRARY else Screen.MAP },
        "Menü, Dialog, andere App" to { focused = !it },
    )

    @Test
    fun everythingThatClosesOverTheMapLetsTheButtonsRest() {
        show()
        for ((name, cover) in covers) {
            quickPoint()
            onUi(5_000) { cover(true) }
            onUi(150) { cover(false) }
            tap(inMessage(UNDO))
            assertEquals("$name: Schnellpunkt bleibt", 1, points())
            tap(inMessage("Schließen"))
            inMessage(UNDO).assertIsDisplayed()
            advance(1_050)
            tap(inMessage(UNDO))
            assertEquals("$name: danach wirkt der Knopf", 0, points())
        }
    }

    @Test
    fun f_openingTheLibraryLetsUndoRest() {
        show()
        quickPoint()
        onUi(150) { library.screen = Screen.LIBRARY }
        tap(inLibrary(UNDO))
        assertEquals("Schnellpunkt bleibt", 1, points())
        advance(1_050)
        tap(inLibrary(UNDO))
        assertEquals(0, points())
    }

    @Test
    fun whatClosesOverTheLibraryLetsUndoRest() {
        for (name in listOf("A", "B", "C")) track(name)
        show()
        onUi(1_000) { library.screen = Screen.LIBRARY }
        val ways = listOf<Pair<String, (Boolean) -> Unit>>("A" to { compass = it }, "B" to { covered = it }, "C" to { focused = !it })
        for ((name, cover) in ways) {
            onUi(3_000) { library.deleteTrack(runBlocking { lib.allSavedTracks() }.first { it.name == name }) }
            onUi(5_000) { cover(true) }
            onUi(150) { cover(false) }
            tap(inLibrary(UNDO))
            assertEquals("$name wartet noch", listOf(name), waiting())
            advance(10_000)
            assertEquals("$name: 10 sichtbare Sekunden", listOf(name), waiting())
            advance(1_000)
            assertEquals("$name: danach vorbei", emptyList<String>(), waiting())
        }
    }

    @Test
    fun t_closingRightAfterTheReturnKeepsTheUndo() {
        val gone = track("Eifelsteig")
        show()
        onUi(1_000) { library.screen = Screen.LIBRARY }
        onUi(3_000) { library.deleteTrack(gone) }
        onUi(150) { library.screen = Screen.MAP }
        tap(inMessage("Schließen"))
        assertEquals(listOf("Eifelsteig"), waiting())
        advance(9_900)
        assertEquals("die 10 Sekunden zählen ab dem freien Knopf", listOf("Eifelsteig"), waiting())
        advance(1_100)
        assertEquals(emptyList<String>(), waiting())
    }

    /** Eine Bestätigung ohne Knopf darf nicht stehen bleiben, nur weil sie beim Ablauf verdeckt war. */
    @Test
    fun aConfirmationStillEndsWhileCovered() {
        show()
        onUi(500) { messages.say("Karte gewechselt: Eifel") }
        onUi(10_000) { covered = true }
        onUi(150) { covered = false }
        assertNull(messages.latest)
    }

    private val UNDO = context.getString(R.string.quick_point_undo)
}
