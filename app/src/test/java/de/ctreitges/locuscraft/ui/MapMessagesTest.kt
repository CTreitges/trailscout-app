package de.ctreitges.locuscraft.ui

import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.location.FixState
import de.ctreitges.locuscraft.location.LocationAccess
import de.ctreitges.locuscraft.location.LocationBanner
import de.ctreitges.locuscraft.location.LocationStatus
import de.ctreitges.locuscraft.recording.LiveValues
import de.ctreitges.locuscraft.recording.RecordingGap
import de.ctreitges.locuscraft.recording.RecordingProblem
import de.ctreitges.locuscraft.ui.components.TsMessageKind
import de.ctreitges.locuscraft.ui.components.show
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Meldungen des Kartenbildschirms (map-screen.md §2.6): jede Art in Ruhe, beim Folgen und beim Aufzeichnen zu sehen und
 * richtig beendet, Vorrang, Zurück-Taste (§2.2), große Schrift, Querformat, Quellenangabe. Angeschlossen wie in MainScreen.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MapMessagesTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val resources = ApplicationProvider.getApplicationContext<android.content.Context>().resources
    private fun text(id: Int, vararg values: Any) = resources.getString(id, *values)

    private val called = mutableListOf<String>()
    private fun quickPoint(message: String) =
        QuickPoint(PointEntity(id = 1, name = "Punkt 08:20", lat = 50.3, lon = 6.9, symbol = "PIN", createdAtMillis = 1), message)

    private val messages = MapMessages(resources)
    private var conditions by mutableStateOf(NoticeConditions())
    private var follow by mutableStateOf(FollowState.OFF)
    private var fix by mutableStateOf(FixState.FRESH)
    private var access by mutableStateOf(LocationAccess.PRECISE)
    private var recording by mutableStateOf<RecordingUi>(RecordingUi.Idle)
    private var work by mutableStateOf<BarWork?>(null)
    private var back by mutableStateOf(BackState())

    private val effects = NoticeEffects(
        undo = { called += "Rückgängig" },
        allowLocation = { called += "Erlaubnis" },
        openAppSettings = { called += "App-Einstellungen" },
        openLocationSettings = { called += "Standort-Schalter" },
        dismissBanner = { conditions = conditions.copy(banner = LocationBanner.NONE) },
        clearNotStarted = { conditions = conditions.copy(notStarted = null) },
        problem = { called += it.name },
    )

    private fun showMap(fontScale: Float = 1f) = rule.show(fontScale) {
        val all = conditions.copy(follow = follow, running = recording is RecordingUi.Active)
        LaunchedEffect(follow, fix, access) { messages.onLocationChanged(follow, fix, access) }
        val notice = messages.shown(all)
        MessageTouch(notice, uncovered = true, onUndoOver = messages::leave)
        val target = backTarget(back)
        BackHandler(enabled = target != null) { closeTop(target!!) }
        MapScreen(
            mapView = remember { View(ApplicationProvider.getApplicationContext()) },
            state = MapScreenState(hasMap = true, follow = follow, message = notice?.message, recording = recording),
            actions = MapScreenActions(
                onFollow = { tapFollow() },
                onMessageClose = { notice?.let { messages.close(it, all, effects) } },
                onMessageAction = { notice?.let { messages.act(it, all, effects) } },
                onMessageTimeout = { notice?.let(messages::expire) },
            ),
            insets = PaddingValues(top = 40.dp, bottom = 24.dp),
            work = work,
            metersPerPixel = { 2.0 },
        )
    }

    private fun tapFollow() {
        val tap = followTap(allowed = access != LocationAccess.NONE, follow, fix)
        called += tap.name
        follow = when (tap) {
            FollowTap.ASK_PERMISSION -> follow
            FollowTap.STOP -> FollowState.OFF
            FollowTap.FOLLOW -> FollowState.FOLLOWING
            FollowTap.SEARCH -> FollowState.SEARCHING
        }
        messages.sayFollow(tap)
    }

    private val inMessage = hasAnyAncestor(hasTestTag(MAP_MESSAGE_TAG))
    private fun assertShown(text: String) {
        rule.onNode(hasText(text) and inMessage).assertIsDisplayed()
    }
    private fun assertNoMessage() = rule.onNodeWithTag(MAP_MESSAGE_TAG).assertDoesNotExist()

    /** Wie ein Nutzer: Meldung sehen, dann tippen. In der ersten Sekunde nimmt sie keinen Tipp an (UndoOwnerTest). */
    private fun tap(label: String) {
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_050)
        rule.onNode(hasText(label) and hasClickAction() and inMessage).performClick()
    }

    private fun close() = tap("Schließen")
    private fun waitSeconds(seconds: Int) {
        rule.waitForIdle() // erst zeigen, dann läuft die Frist
        rule.mainClock.advanceTimeBy(seconds * 1_000L)
        rule.waitForIdle()
    }

    private val activeRecording = RecordingUi.Active(LiveValues(durationMillis = 754_000, distanceM = 1_200.0), paused = false, waitingForGps = false)

    /** Dieselbe Prüfung in Ruhe, beim Folgen und beim Aufzeichnen. */
    private fun inEveryState(check: () -> Unit) {
        showMap()
        for ((name, state, active) in listOf(
            Triple("Ruhe", FollowState.OFF, false),
            Triple("Folgen", FollowState.FOLLOWING, false),
            Triple("Aufzeichnen", FollowState.OFF, true),
        )) {
            rule.runOnIdle {
                follow = state
                recording = if (active) activeRecording else RecordingUi.Idle
                called.clear()
            }
            rule.waitForIdle()
            try {
                assertNoMessage()
                check()
                assertNoMessage()
            } catch (e: AssertionError) {
                throw AssertionError("$name: ${e.message}", e)
            }
        }
    }

    private fun say(id: Int, vararg values: Any): String {
        val text = text(id, *values)
        rule.runOnIdle { messages.say(text) }
        assertShown(text)
        return text
    }

    // --- Jede Art in jedem Zustand, mit ihrem Ende ---

    @Test
    fun successDisappearsAfterTenSeconds() = inEveryState {
        rule.runOnIdle { messages.say("Track gespeichert.") }
        waitSeconds(9)
        assertShown("Track gespeichert.")
        waitSeconds(2)
    }

    @Test
    fun savedPointStaysUntilItsUndoOrClose() = inEveryState {
        rule.runOnIdle { messages.say(quickPoint("Punkt gespeichert.")) }
        waitSeconds(60)
        assertShown("Punkt gespeichert.")
        tap("Rückgängig")
        assertEquals(listOf("Rückgängig"), called)
        assertNoMessage()
        rule.runOnIdle { messages.say(quickPoint("Punkt gespeichert.")) }
        close()
        assertEquals("Schließen nimmt nichts zurück", listOf("Rückgängig"), called)
    }

    @Test
    fun hintsAndErrorsOfEventsStayUntilClosed() = inEveryState {
        for (id in listOf(R.string.quick_point_no_fix, R.string.share_failed, R.string.nav_tap_again, R.string.map_import_failed)) {
            val shown = say(id)
            waitSeconds(60)
            assertShown(shown)
            close()
            assertNoMessage()
        }
        val shown = say(R.string.maps_part_delete_failed, "Eifel")
        waitSeconds(60)
        assertShown(shown)
        close()
    }

    @Test
    fun missingPreciseLocationLeadsToTheSettings() = inEveryState {
        rule.runOnIdle { messages.say(text(R.string.quick_point_needs_precise), action = NoticeAction.APP_SETTINGS) }
        tap("Einstellungen öffnen")
        assertEquals(listOf("App-Einstellungen"), called)
    }

    /** Der Knopf kommt von dem, der meldet: Derselbe Text allein bringt keinen. */
    @Test
    fun theSameTextAloneBringsNoButton() {
        showMap()
        say(R.string.quick_point_needs_precise)
        rule.onNodeWithText("Einstellungen öffnen").assertDoesNotExist()
        assertNull(messages.latestAction)
    }

    /** Kartenwechsel baut die Activity neu: „Einstellungen öffnen“ kommt mit, „Rückgängig“ nie als bloßer Knopf. */
    @Test
    fun onlyButtonsWithoutAnUndoSurviveTheRebuild() {
        messages.say("Standort ungenau.", action = NoticeAction.APP_SETTINGS)
        assertEquals(NoticeAction.APP_SETTINGS, messages.latestAction)
        messages.say(quickPoint("Punkt gespeichert."))
        assertNull(messages.latestAction)
    }

    @Test
    fun importingStaysUntilDone() = inEveryState {
        conditions = conditions.copy(importing = true)
        waitSeconds(60)
        assertShown("Karte wird übernommen …")
        conditions = conditions.copy(importing = false)
    }

    @Test
    fun locationHintsStayUntilTheirReasonEnds() = inEveryState {
        val hints = listOf(
            Triple(LocationBanner.EXPLAIN, R.string.location_explain, "Weiter" to "Erlaubnis"),
            Triple(LocationBanner.DENIED, R.string.location_denied, "Einstellungen öffnen" to "App-Einstellungen"),
            Triple(LocationBanner.OFF, R.string.rec_location_off_banner, "Standort einschalten" to "Standort-Schalter"),
        )
        for ((banner, hint, button) in hints) {
            called.clear()
            conditions = conditions.copy(banner = banner)
            assertShown(text(hint))
            tap(button.first)
            assertEquals(listOf(button.second), called)
            assertShown(text(hint)) // erst die Erlaubnis bzw. der Schalter beendet ihn
            conditions = conditions.copy(banner = LocationBanner.NONE)
            assertNoMessage()
            conditions = conditions.copy(banner = banner)
            close()
            assertNoMessage()
        }
    }

    @Test
    fun failedStartNamesTheReasonAndOffersTheRemedy() = inEveryState {
        conditions = conditions.copy(notStarted = RecordingProblem.STORAGE_FULL)
        assertShown(text(R.string.rec_problem_storage_full))
        tap(text(R.string.rec_action_storage))
        assertEquals(listOf("STORAGE_SETTINGS"), called)
        assertNoMessage()
        conditions = conditions.copy(notStarted = RecordingProblem.WRITE_FAILED)
        assertShown(text(R.string.rec_problem_write))
        close()
    }

    @Test
    fun eachGapIsReportedOnce() = inEveryState {
        val start = System.nanoTime() / 1_000_000 // je Zustand eine andere Lücke
        for (gap in listOf(RecordingGap(start, start + 600_000), RecordingGap(start + 3_600_000, start + 4_000_000))) {
            conditions = conditions.copy(gap = gap)
            rule.onNode(hasText("Aufzeichnung läuft wieder.", substring = true) and inMessage).assertIsDisplayed()
            close()
            assertNoMessage()
        }
        conditions = conditions.copy(gap = null)
    }

    @Test
    fun approximateLocationHintEndsWithThePreciseOne() = inEveryState {
        conditions = conditions.copy(status = LocationStatus.APPROXIMATE)
        assertShown("Nur ungefährer Standort erlaubt")
        conditions = conditions.copy(status = LocationStatus.NONE)
        assertNoMessage()
        // Der Grund war weg: Beim nächsten Mal erscheint er wieder und führt in die Einstellungen.
        conditions = conditions.copy(status = LocationStatus.APPROXIMATE)
        tap("Einstellungen öffnen")
        assertEquals(listOf("App-Einstellungen"), called)
        assertNoMessage()
        conditions = conditions.copy(status = LocationStatus.NONE)
    }

    @Test
    fun closedHintReturnsOnlyAfterItsReasonWasGone() {
        showMap()
        conditions = conditions.copy(status = LocationStatus.SEARCHING)
        assertShown("Suche GPS-Signal …")
        close()
        waitSeconds(30)
        assertNoMessage()
        conditions = conditions.copy(status = LocationStatus.NONE)
        rule.waitForIdle()
        conditions = conditions.copy(status = LocationStatus.SEARCHING)
        assertShown("Suche GPS-Signal …")
    }

    // --- Aufzeichnen ohne genauen Standort ---

    /** Prüfer TF-SHELL: Der Hinweis blieb nach dem Erlauben stehen und verdeckte spätere Meldungen samt „Rückgängig“. */
    @Test
    fun recordHintEndsWithThePermissionAndUncoversUndo() {
        access = LocationAccess.APPROXIMATE
        showMap()
        rule.runOnIdle { messages.recordNeedsPrecise = true }
        assertShown("Für die Aufzeichnung braucht die App den genauen Standort.")
        access = LocationAccess.PRECISE
        assertNoMessage()
        rule.runOnIdle { messages.say(quickPoint("Punkt gespeichert.")) }
        assertShown("Punkt gespeichert.")
        tap("Rückgängig")
        assertEquals(listOf("Rückgängig"), called)
    }

    // --- Folgen (M7) ---

    @Test
    fun followTapPerState() {
        val expected = mapOf(
            (FollowState.OFF to FixState.FRESH) to FollowTap.FOLLOW,
            (FollowState.OFF to FixState.STALE) to FollowTap.SEARCH,
            (FollowState.OFF to FixState.NONE) to FollowTap.SEARCH,
            (FollowState.FOLLOWING to FixState.FRESH) to FollowTap.STOP,
            (FollowState.SEARCHING to FixState.STALE) to FollowTap.STOP,
            (FollowState.SEARCHING to FixState.NONE) to FollowTap.STOP,
        )
        expected.forEach { (given, tap) ->
            assertEquals("$given", tap, followTap(allowed = true, given.first, given.second))
            assertEquals("$given ohne Erlaubnis", FollowTap.ASK_PERMISSION, followTap(allowed = false, given.first, given.second))
        }
    }

    /** Prüfer TF-SHELL: Beim Planen, Navigieren und mit Ziel sagte ein Tipp ohne frische Position nichts. */
    @Test
    fun everyFollowTapSaysWhatItDidEvenWhilePlanning() {
        for (planning in listOf(false, true)) {
            if (!planning) showMap() else work = sampleWork("Planer")
            val button = rule.onNodeWithContentDescription("Mein Standort")
            fix = FixState.NONE
            button.performClick()
            assertShown("Suche GPS-Signal …")
            fix = FixState.FRESH // Position da: Die Meldung ist erledigt, die Karte folgt
            follow = FollowState.FOLLOWING
            assertNoMessage()
            button.performClick()
            assertShown("Folgen aus")
            button.performClick()
            assertShown("Karte folgt dir")
            follow = FollowState.OFF // Karte verschoben
            assertNoMessage()
        }
        assertEquals(listOf("SEARCH", "STOP", "FOLLOW", "SEARCH", "STOP", "FOLLOW"), called)
    }

    @Test
    fun lostGpsWhileFollowingIsReportedAlsoWhileRecording() {
        recording = activeRecording
        follow = FollowState.FOLLOWING
        showMap()
        assertNoMessage()
        fix = FixState.STALE
        follow = FollowState.SEARCHING
        conditions = conditions.copy(status = LocationStatus.SEARCHING)
        assertShown("Suche GPS-Signal …")
        fix = FixState.FRESH
        follow = FollowState.FOLLOWING
        conditions = conditions.copy(status = LocationStatus.NONE)
        assertNoMessage()
    }

    @Test
    fun followTapDoesNotTakeAwayAnUnrelatedHint() {
        conditions = conditions.copy(banner = LocationBanner.OFF)
        showMap()
        rule.onNodeWithContentDescription("Mein Standort").performClick()
        assertShown("Karte folgt dir")
        waitSeconds(11)
        assertShown(text(R.string.rec_location_off_banner))
    }

    // --- Vorrang ---

    @Test
    fun mostImportantMessageComesFirst() {
        messages.recordNeedsPrecise = true
        messages.say("Ereignis")
        val all = messages.active(
            NoticeConditions(
                importing = true, notStarted = RecordingProblem.WRITE_FAILED, gap = RecordingGap(0, 60_000),
                banner = LocationBanner.EXPLAIN, status = LocationStatus.SEARCHING,
            ),
        )
        val order = generateSequence(all) { it - messages.pick(it)!! }.takeWhile { it.isNotEmpty() }.map { messages.pick(it) }.toList()
        assertEquals(
            listOf(
                MapNotice.IMPORTING, MapNotice.RECORD_NEEDS_PRECISE, MapNotice.EVENT, MapNotice.NOT_STARTED, MapNotice.GAP,
                MapNotice.EXPLAIN, MapNotice.SEARCHING,
            ),
            order,
        )
    }

    @Test
    fun newEventReplacesTheOldOneAndUndoBelongsToItsPoint() {
        showMap()
        rule.runOnIdle { messages.say(quickPoint("Punkt gespeichert.")) }
        rule.runOnIdle { messages.say("Kopiert.") }
        assertShown("Kopiert.")
        rule.onNodeWithText("Punkt gespeichert.").assertDoesNotExist()
        rule.onNodeWithText("Rückgängig").assertDoesNotExist()
    }

    @Test
    fun kindComesFromTheText() {
        fun kind(id: Int, vararg values: Any) = MessageKinds.of(resources, text(id, *values))
        assertEquals(TsMessageKind.ERROR, kind(R.string.share_failed))
        assertEquals(TsMessageKind.ERROR, kind(R.string.maps_part_delete_failed, "Eifel"))
        assertEquals(TsMessageKind.INFO, kind(R.string.quick_point_no_fix))
        assertEquals(TsMessageKind.INFO, kind(R.string.first_notify_refused))
        assertEquals(TsMessageKind.ERROR, kind(R.string.view_style_broken))
        assertEquals(TsMessageKind.INFO, kind(R.string.view_style_no_memory))
        assertEquals(TsMessageKind.SUCCESS, MessageKinds.of(resources, "Punkt gespeichert."))
    }

    // --- Vorleser ---

    @Test
    fun screenReaderAnnouncesMessagesAndErrorsAtOnce() {
        fun spoken(mode: LiveRegionMode) = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, mode)
        showMap()
        rule.onNode(hasText(say(R.string.quick_point_no_fix)) and inMessage).assert(spoken(LiveRegionMode.Polite))
        rule.onNode(hasText(say(R.string.share_failed)) and inMessage).assert(spoken(LiveRegionMode.Assertive))
    }

    // --- Große Schrift und Querformat ---

    /** Mit festen Umbrüchen, damit die Höhe nicht von der Schriftbreite im Test abhängt. */
    private val sixLines = (1..6).joinToString("\n") { "Zeile $it der Meldung" }

    /** Prüfer TF-SHELL: Eine lange Meldung über einem hohen Feld ließ bei 200 % nur 12 dp Karte frei. */
    @Test
    fun longMessageWhilePlanningLeavesTheMapFree() {
        work = sampleWork("Planer")
        showMap(fontScale = 2f)
        rule.runOnIdle { messages.say(quickPoint(sixLines)) }
        val message = rule.onNodeWithTag(MAP_MESSAGE_TAG).getUnclippedBoundsInRoot()
        val free = message.top - 40.dp
        println("MESSWERT Planen 200 %, lange Meldung: $free Karte frei, Meldung ${message.bottom - message.top}")
        assertTrue("nur $free Karte frei", free >= 239.5.dp)
        rule.onNode(hasText("Rückgängig") and inMessage).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        tap("Rückgängig")
        assertEquals(listOf("Rückgängig"), called)
    }

    /** Auch wenn die Meldung mehr will, als frei ist, oder unter ihr ein hoher Bereich aufgeklappt ist: Dann rollt sie. */
    @Test
    fun longerMessageOverATallPanelScrollsInsteadOfCoveringTheMap() {
        work = sampleWork("Planer", details = (1..60).joinToString("\n") { "Inhalt $it" })
        showMap(fontScale = 2f)
        rule.runOnIdle { messages.say(quickPoint((1..14).joinToString("\n") { "Zeile $it der Meldung" })) }
        for (open in listOf(false, true)) {
            if (open) rule.onNodeWithTag(WORK_LINE_TAG).performClick()
            val free = rule.onNodeWithTag(MAP_MESSAGE_TAG).getUnclippedBoundsInRoot().top - 40.dp
            println("MESSWERT Planen 200 %, sehr lange Meldung, aufgeklappt $open: $free Karte frei")
            assertTrue("aufgeklappt $open: nur $free Karte frei", free >= 239.5.dp)
            rule.onNode(hasText("Schließen") and inMessage).performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun everyLocationHintCanBeClosedAtLargeFont() {
        showMap(fontScale = 2f)
        for (banner in listOf(LocationBanner.EXPLAIN, LocationBanner.DENIED, LocationBanner.OFF)) {
            conditions = conditions.copy(banner = banner)
            rule.onNode(hasText("Schließen") and inMessage).performScrollTo().assertIsDisplayed()
            close()
            assertNoMessage()
        }
    }

    private fun checkLandscape(fontScale: Float) {
        work = sampleWork("Planer")
        showMap(fontScale)
        rule.runOnIdle { messages.say(quickPoint(sixLines)) }
        val message = rule.onNodeWithTag(MAP_MESSAGE_TAG).getUnclippedBoundsInRoot()
        val bar = rule.onNodeWithTag(MAP_BAR_TAG).getUnclippedBoundsInRoot()
        println("MESSWERT quer ${(fontScale * 100).toInt()} %, lange Meldung: $message, Leiste $bar")
        assertTrue("Meldung $message unter der Statusleiste", message.top >= 39.5.dp)
        for (label in listOf("Schließen", "Rückgängig")) {
            rule.onNode(hasText(label) and inMessage).performScrollTo().assertIsDisplayed()
            val visible = with(rule.density) { rule.onNode(hasText(label) and inMessage).fetchSemanticsNode().boundsInRoot.height.toDp() }
            assertTrue("$label: nur $visible sichtbar", visible >= 47.5.dp)
        }
        tap("Rückgängig")
        assertEquals(listOf("Rückgängig"), called)
    }

    @Test
    @Config(qualifiers = "w923dp-h411dp-land")
    fun messageIsUsableInLandscape() = checkLandscape(1f)

    @Test
    @Config(qualifiers = "w923dp-h411dp-land")
    fun messageIsUsableInLandscapeAtLargeFont() = checkLandscape(2f)

    // --- Zurück-Taste ---

    private fun closeTop(target: BackTarget) {
        called += target.name
        back = when (target) {
            BackTarget.COMPASS -> back.copy(compass = false)
            BackTarget.PARKING -> back.copy(parking = false)
            BackTarget.NEARBY -> back.copy(nearby = false)
            BackTarget.SEARCH -> back.copy(search = false)
            BackTarget.COORDINATE_ENTRY -> back.copy(coordinateEntry = false)
            BackTarget.SHARING -> back.copy(sharing = false)
            BackTarget.MAP_POINT -> back.copy(mapPoint = false)
            BackTarget.TARGET -> back.copy(target = false)
            BackTarget.TRACK_IMAGE -> back.copy(trackImage = false)
            BackTarget.TRACK_FORM -> back.copy(trackForm = false)
            BackTarget.SCREEN -> back.copy(screen = false)
            BackTarget.OTHER_WORK -> back.copy(otherWork = false)
            BackTarget.PLANNER_FORM -> back.copy(plannerForm = false)
            BackTarget.PLANNER_POINT -> back.copy(plannerPoint = false)
            BackTarget.PLANNER -> back.copy(planner = false)
        }
    }

    private fun pressBack() {
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    /** Alles, was über dem Planer liegen kann, geht vor ihm zu; das Ziel vor dem gewählten Punkt. */
    @Test
    fun backClosesFromTopToBottom() {
        work = sampleWork("Planer", details = "Aufgeklappt")
        back = BackState(compass = true, search = true, target = true, planner = true, plannerPoint = true)
        showMap()
        rule.onNodeWithTag(WORK_LINE_TAG).performClick()
        rule.onNodeWithText("Aufgeklappt").assertIsDisplayed()
        pressBack()
        rule.onNodeWithText("Aufgeklappt").assertDoesNotExist()
        assertEquals("Aufgeklapptes geht vor, sonst schließt nichts", emptyList<String>(), called)
        repeat(5) { pressBack() }
        assertEquals(listOf("COMPASS", "SEARCH", "TARGET", "PLANNER_POINT", "PLANNER"), called)
        assertNull("danach schließt Android die App", backTarget(back))
    }

    /** „Richtung im Kompass“ liegt über der Parkplatz-Seite: Zurück führt erst zu ihr, dann zur Karte. */
    @Test
    fun backFromTheCompassReturnsToTheParkingPage() {
        back = BackState(compass = true, parking = true, target = true, planner = true)
        val closed = generateSequence { backTarget(back)?.also(::closeTop) }.toList()
        assertEquals(listOf(BackTarget.COMPASS, BackTarget.PARKING, BackTarget.TARGET, BackTarget.PLANNER), closed)
    }

    /** Fadenkreuz (map-screen.md §2.8): erst das Aufgeklappte, dann das Fadenkreuz, dann Ziel und Planer darunter. */
    @Test
    fun backEndsTheCrosshairAfterTheOpenPartAndBeforeTheTarget() {
        work = sampleWork("Punkt auf der Karte", details = "Aufgeklappt")
        back = BackState(search = true, mapPoint = true, target = true, planner = true)
        showMap()
        rule.onNodeWithTag(WORK_LINE_TAG).performClick()
        pressBack()
        rule.onNodeWithText("Aufgeklappt").assertDoesNotExist()
        assertEquals("Aufgeklapptes geht vor, sonst schließt nichts", emptyList<String>(), called)
        repeat(4) { pressBack() }
        assertEquals(listOf("SEARCH", "MAP_POINT", "TARGET", "PLANNER"), called)
        assertNull("das Punkt-Formular liegt über dem Fadenkreuz", backTarget(BackState(pointForm = true, mapPoint = true)))
    }

    /** Messen und Rundtour liegen wie der Planer unter Ziel und Bibliothek. */
    @Test
    fun backReachesMeasuringAfterEverythingAboveIt() {
        back = BackState(screen = true, target = true, otherWork = true)
        val closed = generateSequence { backTarget(back)?.also(::closeTop) }.toList()
        assertEquals(listOf(BackTarget.SCREEN, BackTarget.TARGET, BackTarget.OTHER_WORK), closed)
        assertNull("das Punkt-Formular fragt selbst nach", backTarget(BackState(pointForm = true, otherWork = true)))
    }

    /** Die Eingabe geht auch von der Suche aus auf, „In der Nähe“ von ihren Kacheln: Zurück führt dorthin zurück. */
    @Test
    fun backClosesWhatWasOpenedFromTheSearchBeforeTheSearch() {
        back = BackState(coordinateEntry = true, sharing = true, nearby = true, search = true, target = true)
        val closed = generateSequence { backTarget(back)?.also(::closeTop) }.toList()
        assertEquals(
            listOf(BackTarget.COORDINATE_ENTRY, BackTarget.SHARING, BackTarget.NEARBY, BackTarget.SEARCH, BackTarget.TARGET), closed,
        )
        assertNull("das Punkt-Formular liegt über der Trefferliste", backTarget(BackState(pointForm = true, nearby = true, search = true)))
    }

    @Test
    fun backClosesScreensBeforeThePlannerBelow() {
        back = BackState(screen = true, trackForm = true, trackImage = true, planner = true, target = true)
        val closed = generateSequence { backTarget(back)?.also(::closeTop) }.toList()
        assertEquals(
            listOf(BackTarget.TRACK_IMAGE, BackTarget.TRACK_FORM, BackTarget.SCREEN, BackTarget.TARGET, BackTarget.PLANNER), closed,
        )
        assertNull("das Punkt-Formular fragt selbst nach", backTarget(BackState(pointForm = true, planner = true)))
        assertEquals(BackTarget.PLANNER_FORM, backTarget(BackState(planner = true, plannerForm = true, plannerFormShown = true, target = true)))
    }

    // --- Quellenangabe (K20) ---

    @Test
    fun sourcesOpenTheirFullText() {
        showMap(fontScale = 2f)
        rule.onNode(hasText("OpenStreetMap", substring = true) and hasClickAction()).assertHeightIsAtLeast(48.dp).performClick()
        rule.onNodeWithText("Quellen der Karte").assertIsDisplayed()
        rule.onNodeWithText(text(R.string.library_attribution)).assertExists()
        rule.onNode(hasText("Schließen") and hasAnyAncestor(isDialog())).performClick()
        rule.onNodeWithText("Quellen der Karte").assertDoesNotExist()
    }
}
