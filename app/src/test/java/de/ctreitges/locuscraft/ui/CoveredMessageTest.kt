package de.ctreitges.locuscraft.ui

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.test.onNodeWithText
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
import de.ctreitges.locuscraft.library.TrackState
import de.ctreitges.locuscraft.planner.PlanState
import de.ctreitges.locuscraft.planner.RoutePlan
import de.ctreitges.locuscraft.recording.LiveValues
import de.ctreitges.locuscraft.track.GeoPoint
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
 * und MainOverlays. Prüfung TF-UNDO, Runde 2, Proben r1 bis r3, f und t; ebenso, wenn sie ihren Platz wechselt
 * (Prüfung TF-FIXES2, Proben p3, q1, q2).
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
    private var top by mutableStateOf(40.dp)
    private var bottom by mutableStateOf(24.dp)

    private val plan = RoutePlan(listOf(GeoPoint(50.3, 6.9), GeoPoint(50.31, 6.9)))
    private var planning by mutableStateOf(false)
    private var otherRoutes = 0
    private var finished by mutableStateOf<FinishedRecording?>(null)
    private var recording by mutableStateOf<RecordingUi>(RecordingUi.Idle)

    private val planView = PlannerView(plan, PlanState.Ready(sampleRoute(plan, 3_000), emptyList()), canUndo = true)
    private val plannerActions = PlannerActions({}, {}, {}, {}, {}, {}, {}, {}, {}, onOtherRoute = { otherRoutes++ })
    private val finishedActions = FinishedRecordingActions(
        {}, {
            finished = null
            recording = RecordingUi.Active(LiveValues(durationMillis = 754_000, distanceM = 1_200.0), paused = false, waitingForGps = false)
        }, {}, {}, onClose = { finished = null }, {}, {},
    )

    private fun show() = rule.setContent {
        CompositionLocalProvider(LocalWindowInfo provides window) {
            val conditions = NoticeConditions()
            val insets = PaddingValues(top = top, bottom = bottom)
            val effects = NoticeEffects(undo = library::undo, forgetUndo = library::forgetUndo)
            val overlay = library.screen != Screen.MAP || compass || covered
            val notice = messages.shown(conditions)
            val noticePlace = rememberMessagePlace()
            MessageTouch(notice, noticePlace, uncovered = !overlay && !library.showsNotice) {
                messages.leave(it)
                library.forgetUndo(it)
            }
            MapScreen(
                mapView = remember { View(context) },
                state = MapScreenState(hasMap = true, openAndroMaps = openAndroMaps, follow = FollowState.OFF, recording = recording, message = notice?.message),
                actions = MapScreenActions(
                    onFollow = {},
                    onMessageClose = { notice?.let { messages.close(it, conditions, effects) } },
                    onMessageAction = { notice?.let { messages.act(it, conditions, effects) } },
                    onMessageTimeout = { notice?.let(messages::expire) },
                    messagePlace = Modifier.messagePlace(noticePlace),
                ),
                insets = insets,
                onTop = !overlay,
                // Schmaler, damit die Knöpfe umbrechen wie auf dem Handy: Das Werkzeug misst Texte zu schmal.
                finishedPanel = finished?.let { { Box(Modifier.padding(end = 180.dp)) { FinishedRecordingPanel(it, finishedActions) } } },
                work = if (planning) plannerWork(planView, plannerActions) else null,
            )
            val recent = messages.recent()
            if (library.screen == Screen.LIBRARY) {
                val tracks by remember { lib.observeSavedTracks() }.collectAsState(initial = emptyList())
                val points by remember { lib.observePoints() }.collectAsState(initial = emptyList())
                val recentPlace = rememberMessagePlace()
                MessageTouch(recent, recentPlace, uncovered = !compass && !covered && !library.showsNotice) {
                    messages.leave(it)
                    library.forgetUndo(it)
                }
                ScreenOverlay {
                    LibraryScreen(
                        Library.groups(emptyList(), tracks, points), emptyMap(), recent?.text,
                        library.actions(onShowTrack = {}, onImportFile = {}, onUndo = { messages.undo(recent, library::undo) }),
                        Modifier.padding(insets).messagePlace(recentPlace), ui = library.ui, undo = recent?.undo,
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
        // Das Höhenprofil lädt auf einem eigenen Thread, den die Testuhr nicht kennt; so lange ist der Dialog höher.
        val loading = hasText(context.getString(R.string.elevation_loading))
        rule.waitUntil(10_000) { rule.onAllNodes(loading).fetchSemanticsNodes().isEmpty() }
        rule.onNode(hasText(context.getString(R.string.elevation_none))).assertExists()
        advance(1_500)
        val button = rule.onNode(hasText("Auf der Karte zeigen") and hasClickAction())
        button.performClick()
        advance(150)
        val undoAt = rect(inMessage(UNDO), dialog = false)
        // Seit der Track-Seite liegt der Knopf höher als im alten Dialog; die Sperre darf nicht an der Lage hängen.
        val y = (undoAt[1] + undoAt[3]) / 2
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

    private fun touch(x: Float, y: Float) {
        val density = rule.density.density
        rule.onNode(isRoot()).performTouchInput { click(Offset(x * density, y * density)) }
        rule.waitForIdle()
    }

    /**
     * Doppeltipp auf [button], das die Leiste zuklappt: Die sichtbare Meldung rutscht unter den Finger. Gerechnet wird mit
     * der Höhe; waagrecht liegt der zweite Tipp auf „Rückgängig“, weil das Werkzeug Texte schmaler misst als das Handy.
     */
    private fun doubleTapWhileTheMessageSlides(button: SemanticsNodeInteraction, first: () -> Unit) {
        val from = rect(button, dialog = false)
        val y = (from[1] + from[3]) / 2
        touch((from[0] + from[2]) / 2, y)
        first()
        advance(150)
        val undoAt = rect(inMessage(UNDO), dialog = false)
        assertTrue("der zweite Tipp trifft „Rückgängig“: $y in $undoAt", y > undoAt[1] && y < undoAt[3])
        touch((undoAt[0] + undoAt[2]) / 2, y)
        assertEquals("Schnellpunkt bleibt", 1, points())
        advance(1_050)
        tap(inMessage(UNDO))
        assertEquals("nach der Sekunde wirkt „Rückgängig“", 0, points())
    }

    @Test
    fun p3_doubleTapOnOtherRouteKeepsTheQuickPoint() {
        openAndroMaps = true
        planning = true
        show()
        quickPoint()
        rule.onNode(hasTestTag(WORK_LINE_TAG)).performClick()
        advance(3_000)
        doubleTapWhileTheMessageSlides(inLibrary("Andere Strecke")) { assertEquals(1, otherRoutes) }
    }

    private fun doubleTapOnRecordOn(oam: Boolean) {
        openAndroMaps = oam
        show()
        quickPoint()
        onUi(3_000) { finished = FinishedRecording(track("Ahrtal").copy(state = TrackState.SAVED), 1_200.0, 754_000, null) }
        doubleTapWhileTheMessageSlides(inLibrary("Weiter aufzeichnen")) { assertNull(finished) }
    }

    @Test
    fun q1_doubleTapOnRecordOnKeepsTheQuickPoint() = doubleTapOnRecordOn(oam = true)

    @Test
    fun q2_doubleTapOnRecordOnKeepsTheQuickPointWithMapLibre() = doubleTapOnRecordOn(oam = false)

    /** Unter 8 dp trifft der Finger noch denselben Knopf; die Bedienung soll davon nicht zäh werden. */
    @Test
    fun aSmallShiftDoesNotLockTheButtons() {
        show()
        quickPoint()
        onUi(150) { bottom += 7.dp }
        tap(inMessage(UNDO))
        assertEquals("„Rückgängig“ wirkt sofort", 0, points())
    }

    @Test
    fun aShiftOfEightDpLocksTheButtonsAlsoInSmallSteps() {
        show()
        for (steps in listOf(listOf(8.dp), listOf((-4).dp, (-4).dp))) {
            quickPoint()
            for (step in steps) onUi(150) { bottom += step }
            tap(inMessage(UNDO))
            assertEquals("$steps: Schnellpunkt bleibt", 1, points())
            advance(1_050)
            tap(inMessage(UNDO))
            assertEquals("$steps: danach wirkt der Knopf", 0, points())
        }
    }

    @Test
    fun aShiftStartsTheTenSecondsAgainOnTheMapAndInTheLibrary() {
        for (name in listOf("Karte", "Bibliothek")) track(name)
        show()
        for ((name, screen) in listOf("Karte" to Screen.MAP, "Bibliothek" to Screen.LIBRARY)) {
            onUi(1_000) { library.screen = screen }
            onUi(8_000) { library.deleteTrack(runBlocking { lib.allSavedTracks() }.first { it.name == name }) }
            onUi(150) {
                top += 16.dp
                bottom += 16.dp
            }
            tap(if (screen == Screen.MAP) inMessage(UNDO) else inLibrary(UNDO))
            assertEquals("$name: der Knopf ruht", listOf(name), waiting())
            advance(10_000)
            assertEquals("$name: 10 Sekunden ab dem freien Knopf", listOf(name), waiting())
            advance(1_000)
            assertEquals("$name: danach vorbei", emptyList<String>(), waiting())
        }
    }

    /** Eine Bestätigung ohne Knopf darf nicht stehen bleiben, nur weil sie beim Ablauf verdeckt war. */
    @Test
    fun aConfirmationStillEndsWhileCovered() {
        show()
        onUi(500) { messages.say("Karte gewechselt: Eifel") }
        onUi(10_000) { covered = true }
        onUi(150) { covered = false }
        rule.onNodeWithText("Karte gewechselt: Eifel").assertDoesNotExist()
    }

    /** Tippt [times]-mal alle 300 ms auf dieselbe Stelle, also länger, als die Knöpfe ruhen. */
    private fun hammer(x: Float, y: Float, times: Int) = repeat(times) {
        touch(x, y)
        advance(300)
    }

    private fun hammer(node: SemanticsNodeInteraction, times: Int = 8) =
        rect(node, dialog = false).let { hammer((it[0] + it[2]) / 2, (it[1] + it[3]) / 2, times) }

    /** Nach dem letzten abgewiesenen Tipp genügt eine Sekunde Ruhe; 300 ms davon sind in [hammer] schon um. */
    private fun undoWorksAfterASecond(button: SemanticsNodeInteraction) {
        assertEquals("Schnellpunkt bleibt", 1, points())
        advance(750)
        tap(button)
        assertEquals("nach einer Sekunde Ruhe wirkt „Rückgängig“", 0, points())
    }

    /** Prüfung TF-FIXES2, Runde 2, Probe h1: Der fünfte Tipp kam nach 1,2 s und löschte den Schnellpunkt. */
    @Test
    fun h1_hammeringOnOtherRouteKeepsTheQuickPoint() {
        openAndroMaps = true
        planning = true
        show()
        quickPoint()
        rule.onNode(hasTestTag(WORK_LINE_TAG)).performClick()
        advance(3_000)
        val button = rect(inLibrary("Andere Strecke"), dialog = false)
        val undoAt = rect(inMessage(UNDO), dialog = false)
        hammer((undoAt[0] + undoAt[2]) / 2, (button[1] + button[3]) / 2, times = 5)
        undoWorksAfterASecond(inMessage(UNDO))
    }

    /** Probe h2: Hinter dem geschlossenen Fehler wartet Gelöschtes; weitere Tipps an derselben Stelle holen es nicht zurück. */
    @Test
    fun h2_hammeringOnCloseKeepsWhatIsBehindIt() {
        val gone = track("Eifelsteig")
        show()
        onUi(500) { library.deleteTrack(gone) }
        onUi(500) { messages.say(context.getString(R.string.share_failed)) }
        hammer(inMessage("Schließen"))
        assertEquals("Gelöschtes wartet weiter", listOf("Eifelsteig"), waiting())
        // Der Fehler ruhte selbst noch und steht deshalb noch da; nach einer Sekunde Ruhe geht er mit dem ersten Tipp zu.
        advance(750)
        hammer(inMessage("Schließen"))
        rule.onNodeWithText(context.getString(R.string.share_failed)).assertDoesNotExist()
        assertEquals("Gelöschtes wartet auch danach", listOf("Eifelsteig"), waiting())
        advance(750)
        tap(inMessage(UNDO))
        assertEquals("danach wirkt „Rückgängig“", listOf("Eifelsteig"), runBlocking { lib.allSavedTracks() }.map { it.name })
    }

    @Test
    fun hammeringOnRecordOnKeepsTheQuickPoint() {
        openAndroMaps = true
        show()
        quickPoint()
        onUi(3_000) { finished = FinishedRecording(track("Ahrtal").copy(state = TrackState.SAVED), 1_200.0, 754_000, null) }
        val button = rect(inLibrary("Weiter aufzeichnen"), dialog = false)
        touch((button[0] + button[2]) / 2, (button[1] + button[3]) / 2)
        assertNull(finished)
        advance(150)
        hammer(inMessage(UNDO))
        undoWorksAfterASecond(inMessage(UNDO))
    }

    @Test
    fun hammeringOnTheMapAndInTheLibraryKeepsTheQuickPoint() {
        show()
        for ((name, cover) in covers) {
            quickPoint()
            onUi(5_000) { cover(true) }
            onUi(150) { cover(false) }
            hammer(inMessage(UNDO))
            assertEquals("$name: Schnellpunkt bleibt", 1, points())
            hammer(inMessage("Schließen"))
            undoWorksAfterASecond(inMessage(UNDO))
        }
        quickPoint()
        onUi(150) { library.screen = Screen.LIBRARY }
        hammer(inLibrary(UNDO))
        undoWorksAfterASecond(inLibrary(UNDO))
    }

    /** Abgewiesene Tipps verkürzen die Frist nicht: Sie zählt ab dem freien Knopf und läuft dann ganz ab. */
    @Test
    fun refusedTapsNeverShortenTheUndo() {
        for (name in listOf("Karte", "Bibliothek")) track(name)
        show()
        for ((name, screen) in listOf("Karte" to Screen.MAP, "Bibliothek" to Screen.LIBRARY)) {
            onUi(1_000) { library.screen = screen }
            onUi(150) { library.deleteTrack(runBlocking { lib.allSavedTracks() }.first { it.name == name }) }
            hammer(if (screen == Screen.MAP) inMessage(UNDO) else inLibrary(UNDO), times = 20)
            assertEquals("$name: 6 s getippt", listOf(name), waiting())
            advance(10_600)
            assertEquals("$name: 10 Sekunden ab dem freien Knopf", listOf(name), waiting())
            advance(300)
            assertEquals("$name: danach vorbei", emptyList<String>(), waiting())
        }
    }

    /** Eine Bestätigung ohne Knopf geht nach 10 Sekunden, auch wenn jemand so lange auf ihr ruhendes „Schließen“ tippt. */
    @Test
    fun aConfirmationEndsOnTimeDespiteRefusedTaps() {
        show()
        onUi(100) { messages.say("Karte gewechselt: Eifel") }
        hammer(inMessage("Schließen"), times = 25)
        rule.onNodeWithText("Karte gewechselt: Eifel").assertIsDisplayed()
        advance(2_500)
        rule.onNodeWithText("Karte gewechselt: Eifel").assertDoesNotExist()
    }

    private val UNDO = context.getString(R.string.quick_point_undo)
}
