package de.ctreitges.locuscraft.ui

import android.content.Context
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.MemoryLibraryDao
import de.ctreitges.locuscraft.points.PointRules
import de.ctreitges.locuscraft.recording.RecordingProblem
import de.ctreitges.locuscraft.recording.RecordingTexts
import de.ctreitges.locuscraft.ui.components.TsMessageKind
import de.ctreitges.locuscraft.ui.library.HiddenPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.points.ParkingSpot
import de.ctreitges.locuscraft.library.PointEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** „Einblenden“ an der Meldung, dass ein Punkt in einem ausgeblendeten Ordner liegt, so wie der Nutzer es sieht und tippt. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
class HiddenPointMessageTest {
    @get:Rule
    val rule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val lib = MemoryLibraryDao()
    private val stage = UndoStage(lib)
    private val hidden = context.getString(R.string.point_saved_hidden, "Bank", "Mosel")

    private fun pass(millis: Long) {
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(millis)
        rule.waitForIdle()
    }

    private fun saveIntoHiddenFolder(visible: Boolean = true) {
        runBlocking { lib.insertFolder(FolderEntity(name = "Mosel", visible = false)) }
        rule.runOnUiThread {
            val edit = PointEdit(PointRules.newPoint(50.3, 6.9, "Bank", 9).copy(visible = visible), isNew = true)
            stage.library.savePoint(edit, PointRules.form(edit.point, "Mosel"))
        }
        rule.waitForIdle()
    }

    private fun onMap() = runBlocking { lib.observeMapPoints().first() }.map { it.name }

    private fun theButtonShowsThePoint(map: Boolean) {
        stage.show(rule, map)
        saveIntoHiddenFolder()
        rule.onNodeWithText(hidden).assertIsDisplayed()
        rule.onNodeWithText("Rückgängig").assertDoesNotExist()
        pass(1_100)
        assertEquals("nichts blendet sich von selbst ein", emptyList<String>(), onMap())

        rule.onNodeWithText("Einblenden").assertHeightIsAtLeast(48.dp).performClick()
        rule.waitForIdle()

        assertEquals(listOf("Bank"), onMap())
        rule.onNodeWithText(hidden).assertDoesNotExist()
        rule.onNodeWithText("Einblenden").assertDoesNotExist()
        rule.onNodeWithText("Ordner „Mosel“ ist eingeblendet.").assertIsDisplayed()
    }

    @Test fun theButtonShowsThePointOnTheMap() = theButtonShowsThePoint(map = true)
    @Test fun theButtonShowsThePointInTheLibrary() = theButtonShowsThePoint(map = false)

    /** „bleibt nicht auf der Karte“ las sich wie ein Verlust: Der Punkt ist gespeichert und gerade zu sehen, nur nicht auf Dauer. */
    @Test
    fun theMessageSaysThatThePointIsOnTheMapForNow() {
        stage.show(rule, map = true)
        saveIntoHiddenFolder()
        rule.onNodeWithText("Punkt gespeichert: Bank. Der Ordner „Mosel“ ist ausgeblendet, darum ist der Punkt nur vorübergehend auf der Karte.").assertIsDisplayed()
        val others = listOf(context.getString(R.string.parking_saved_hidden, "Parkplatz"), context.getString(R.string.vis_point_folder_hidden))
        for (text in others) assertTrue(text, "ausgeblendet" in text && "nur vorübergehend auf der Karte" in text && "bleib" !in text)
    }

    /** Drehen, dann tippen: Die Meldung und ihr Knopf bleiben. */
    @Test
    fun theButtonStillWorksAfterTheActivityIsRebuilt() {
        stage.show(rule, map = true)
        saveIntoHiddenFolder()
        rule.runOnUiThread { stage.recreate() }
        pass(1_100)
        rule.onNodeWithText("Einblenden").performClick()
        rule.waitForIdle()
        assertEquals(listOf("Bank"), onMap())
    }

    /** In der Bibliothek eingeblendet oder gelöscht: „ist ausgeblendet“ stimmt nicht mehr und steht nicht weiter da. */
    @Test
    fun theMessageGoesWhenItIsNoLongerTrue() {
        val messages = MapMessages(context.resources)
        fun stands() = MapNotice.EVENT in messages.active(NoticeConditions())
        val mosel = FolderEntity(id = 7, name = "Mosel", visible = false)
        val other = FolderEntity(id = 8, name = "Ahr")

        val bank = PointRules.newPoint(50.3, 6.9, "Bank", 9).copy(id = 3, folderId = 7)
        fun changed(vararg folders: FolderEntity, point: PointEntity? = bank) = messages.onLibraryChanged(folders.toList(), listOfNotNull(point))
        fun sayHidden() {
            messages.say(HiddenPoint(7, 3, hidden))
            changed(other, mosel)
            assertTrue("noch ausgeblendet", stands())
        }

        sayHidden()
        changed(other, mosel.copy(visible = true))
        assertFalse("eingeblendet", stands())

        sayHidden()
        changed(other)
        assertFalse("Ordner gelöscht", stands())

        sayHidden()
        changed(other, mosel, point = bank.copy(folderId = 8))
        assertFalse("Punkt verschoben", stands())

        sayHidden()
        changed(other, mosel, point = null)
        assertFalse("Punkt gelöscht", stands())

        messages.say("Kopiert.")
        changed(other)
        assertTrue("andere Meldungen bleiben", stands())
    }

    /** Punkt aus der Suche: Dort steht die Meldung unter der Trefferliste, die Karte ist verdeckt. */
    @Test
    fun theButtonWorksBelowTheSearchHits() {
        stage.searching = true
        stage.show(rule, map = true)
        saveIntoHiddenFolder()
        rule.onNodeWithText(hidden).assertIsDisplayed()
        pass(1_100)
        rule.onNodeWithText("Einblenden").assertHeightIsAtLeast(48.dp).performClick()
        rule.waitForIdle()
        assertEquals(listOf("Bank"), onMap())
        rule.onNodeWithText("Ordner „Mosel“ ist eingeblendet.").assertIsDisplayed()
    }

    private fun closeInTheSearch() {
        stage.searching = true
        stage.show(rule, map = true)
        saveIntoHiddenFolder()
        pass(1_100)
        rule.onNodeWithText("Schließen").performClick()
        rule.waitForIdle()
        rule.onNodeWithText(hidden).assertDoesNotExist()
        rule.runOnUiThread { stage.searching = false }
        rule.waitForIdle()
    }

    /** Prüfer Runde 1: In der Suche geschlossen, stand die Meldung auf der Karte wieder da. */
    @Test
    fun closedInTheSearchItIsGoneOnTheMapToo() {
        closeInTheSearch()
        rule.onNodeWithText(hidden).assertDoesNotExist()
        rule.onNodeWithText("Einblenden").assertDoesNotExist()
        assertEquals("der Ordner bleibt ausgeblendet", emptyList<String>(), onMap())
    }

    /** Ein gelöschter Punkt wartet dahinter: Er meldet sich auf der Karte und kommt mit „Rückgängig“ zurück. */
    @Test
    fun closingInTheSearchKeepsTheWaitingUndo() {
        val old = PointRules.newPoint(50.4, 6.8, "Hütte", 1).let { it.copy(id = runBlocking { lib.insertPoint(it) }) }
        rule.runOnUiThread { stage.library.deletePoint(PointEdit(old, isNew = false)) }
        assertEquals(emptyList<String>(), onMap())

        closeInTheSearch()

        rule.onNodeWithText(hidden).assertDoesNotExist()
        rule.onNodeWithText(context.getString(R.string.point_deleted, "Hütte")).assertIsDisplayed()
        pass(1_100)
        rule.onNodeWithText("Rückgängig").performClick()
        rule.waitForIdle()
        assertEquals(listOf("Hütte"), onMap())
    }

    /** Speicher voll: Die Meldung sagt „versuche es noch einmal“, also steht der Knopf auch an ihr. */
    @Test
    fun afterAFailureTheButtonCanBeTappedAgain() {
        stage.show(rule, map = true)
        saveIntoHiddenFolder()
        pass(1_100)
        lib.writeError = java.io.IOException("voll")
        rule.onNodeWithText("Einblenden").performClick()
        rule.waitForIdle()
        rule.onNodeWithText(context.getString(R.string.lib_change_failed)).assertIsDisplayed()
        assertEquals("als Fehler gezeigt", TsMessageKind.ERROR, stage.seen.last()?.kind)
        assertEquals(emptyList<String>(), onMap())

        lib.writeError = null
        pass(1_100)
        rule.onNodeWithText("Einblenden").performClick()
        rule.waitForIdle()
        assertEquals(listOf("Bank"), onMap())
    }

    @Test
    fun closingTheMessageLeavesTheFolderHidden() {
        stage.show(rule, map = true)
        saveIntoHiddenFolder()
        pass(1_100)
        rule.onNodeWithText("Einblenden").assertIsDisplayed()
        rule.onNodeWithText("Schließen").performClick()
        rule.waitForIdle()
        rule.onNodeWithText(hidden).assertDoesNotExist()
        assertEquals(emptyList<String>(), onMap())
    }

    private val movedText = context.getString(R.string.pointplace_saved_moved, "Bank")

    /** Bank steht im ausgeblendeten Ordner, wird mit Ungespeichertem im Formular verschoben und dann gespeichert. */
    private fun saveAfterMoving() {
        val id = runBlocking {
            lib.insertPoint(PointRules.newPoint(50.3, 6.9, "Bank", 9).copy(folderId = lib.insertFolder(FolderEntity(name = "Mosel", visible = false))))
        }
        rule.runOnUiThread {
            stage.library.openPoint(id)
            stage.library.mover.start(formChanged = true)
            stage.library.mover.confirm(GeoPoint(50.4, 7.0))
            val edit = stage.library.pointEdit!!
            stage.library.savePoint(edit, PointRules.form(edit.point, "Mosel").copy(note = "neu"))
        }
        pass(1_100)
    }
    private fun bank() = lib.data.value.points.single()

    /** Verschoben und der Ordner ausgeblendet: Erst steht „Rückgängig“ da, danach „Einblenden“; beide wirken. */
    private fun movingIntoAHiddenFolderKeepsBothButtons(map: Boolean) {
        stage.show(rule, map)
        saveAfterMoving()
        assertEquals("verschoben und gespeichert", listOf(50.4, "neu"), listOf(bank().lat, bank().note))
        rule.onNodeWithText(movedText).assertIsDisplayed()
        rule.onNodeWithText("Rückgängig").assertHeightIsAtLeast(48.dp).performClick()
        rule.waitForIdle()
        assertEquals("zurück geht nur die Stelle", listOf(50.3, "neu"), listOf(bank().lat, bank().note))
        rule.onNodeWithText(context.getString(R.string.pointplace_moved_back, "Bank")).assertIsDisplayed()

        pass(60_000)
        rule.onNodeWithText(hidden).assertIsDisplayed()
        assertEquals("nichts blendet sich von selbst ein", emptyList<String>(), onMap())
        rule.onNodeWithText("Einblenden").performClick()
        rule.waitForIdle()
        assertEquals(listOf("Bank"), onMap())
    }

    @Test fun movingIntoAHiddenFolderKeepsBothButtonsOnTheMap() = movingIntoAHiddenFolderKeepsBothButtons(map = true)
    @Test fun movingIntoAHiddenFolderKeepsBothButtonsInTheLibrary() = movingIntoAHiddenFolderKeepsBothButtons(map = false)

    /** Wer „Rückgängig“ nicht braucht und schließt, sieht danach „Einblenden“; der Punkt bleibt an der neuen Stelle. */
    @Test
    fun closingTheMoveLeadsToTheHiddenFolder() {
        stage.show(rule, map = true)
        saveAfterMoving()
        rule.onNodeWithText("Rückgängig").assertIsDisplayed()
        rule.onNodeWithText("Schließen").performClick()
        pass(1_100)
        rule.onNodeWithText(hidden).assertIsDisplayed()
        rule.onNodeWithText("Einblenden").performClick()
        rule.waitForIdle()
        assertEquals(listOf("Bank"), onMap())
        assertEquals("bleibt verschoben", 50.4, bank().lat, 0.0)
    }

    private fun staysUntilClosed(map: Boolean, search: Boolean = false) {
        stage.searching = search
        stage.show(rule, map)
        saveIntoHiddenFolder()
        pass(60_000)
        rule.onNodeWithText(hidden).assertIsDisplayed()
        rule.onNodeWithText("Einblenden").assertIsDisplayed()

        rule.runOnUiThread { stage.say("Kopiert.") }
        rule.waitForIdle()
        rule.onNodeWithText(hidden).assertDoesNotExist()
        pass(60_000)
        rule.onNodeWithText("Kopiert.").assertDoesNotExist() // andere Meldungen behalten ihre Zeit
        rule.onNodeWithText(hidden).assertIsDisplayed()
        assertEquals("nichts blendet sich von selbst ein", emptyList<String>(), onMap())

        pass(1_100)
        rule.onNodeWithText("Schließen").performClick()
        pass(60_000)
        rule.onNodeWithText(hidden).assertDoesNotExist()
        assertEquals(emptyList<String>(), onMap())
    }

    @Test fun theMessageStaysOnTheMap() = staysUntilClosed(map = true)
    @Test fun theMessageStaysInTheLibrary() = staysUntilClosed(map = false)
    @Test fun theMessageStaysInTheSearch() = staysUntilClosed(map = true, search = true)

    /** Parkplatz: dieselbe Meldung mit „Einblenden“, der Ordner bleibt bis dahin ausgeblendet. */
    @Test
    fun theParkingMessageHasTheButtonAndStays() {
        val folder = context.getString(R.string.parking_folder)
        runBlocking { lib.insertFolder(FolderEntity(name = folder, visible = false)) }
        val text = context.getString(R.string.parking_saved_hidden, folder)
        val scope = CoroutineScope(Dispatchers.Unconfined + Job())
        ParkingSpot(context).forget()
        val parking = ParkingController(context.resources, scope, ParkingSpot(context), RoomParkingPoints(lib), onHidden = stage.messages::say)
        stage.searching = true // Die Parkplatz-Seite liegt in demselben Rahmen wie die Suche
        stage.show(rule, map = true)
        rule.runOnUiThread { parking.start() }
        rule.waitUntil { parking.ready }
        rule.runOnUiThread { parking.park(GeoPoint(50.3, 6.9)) }
        rule.waitUntil { parking.car != null }
        pass(60_000)
        rule.onNodeWithText(text).assertIsDisplayed()
        assertEquals("nichts blendet sich von selbst ein", emptyList<String>(), onMap())

        rule.onNodeWithText("Einblenden").performClick()
        rule.waitForIdle()
        assertEquals(listOf(parking.car!!.name), onMap())
        rule.onNodeWithText(text).assertDoesNotExist()
        scope.cancel()
    }

    /** „Punkt hier“, während der Ordner gerade ausgeblendet wird: Der Punkt steht auf der Karte, der Ordner bleibt aus, „Rückgängig“ geht. */
    @Test
    fun aQuickPointIsNeverHiddenAndCanBeTakenBack() {
        val racing = object : MemoryLibraryDao() {
            override suspend fun folderFor(name: String) = super.folderFor(name)?.also { setFolderVisible(it, false) }
        }
        runBlocking { racing.insertFolder(FolderEntity(name = context.getString(R.string.point_folder_default))) }
        val stage = UndoStage(racing)
        fun shown() = runBlocking { racing.observeMapPoints().first() }.size
        stage.show(rule, map = true)
        rule.runOnUiThread { stage.library.quickPoints.add(50.3, 6.9) }
        pass(1_100)
        assertEquals(1, shown())
        assertFalse("nichts blendet sich von selbst ein", racing.data.value.folders.single().visible)
        rule.onNodeWithText("Rückgängig").performClick()
        rule.waitForIdle()
        assertEquals(emptyList<PointEntity>(), racing.data.value.points)
    }

    // --- Vorrang: Die stehende Meldung verdeckt nichts Wichtigeres und kommt wieder ---

    private fun delete() {
        val id = runBlocking { lib.insertPoint(PointEntity(name = "Alt", lat = 50.0, lon = 6.0, symbol = "VIEW", createdAtMillis = 1)) }
        val point = runBlocking { lib.point(id)!! }
        rule.runOnUiThread { stage.library.deletePoint(PointEdit(point, isNew = false)) }
        rule.waitForIdle()
    }

    /** Die Meldung steht seit einer Minute; dann tritt [notice] ein, geht vor, und nach „Schließen“ ist sie wieder da. */
    private fun givesWayTo(notice: MapNotice, text: String, before: () -> Unit = {}) {
        stage.show(rule, map = true)
        saveIntoHiddenFolder()
        pass(60_000)
        rule.onNodeWithText(hidden).assertIsDisplayed()
        rule.runOnUiThread { before(); stage.raise(notice) }
        pass(1_100)
        rule.onNodeWithText(text, substring = true).assertIsDisplayed()
        rule.onNodeWithText(hidden).assertDoesNotExist()

        rule.onNodeWithText("Schließen").performClick()
        pass(1_100)
        rule.onNodeWithText(hidden).assertIsDisplayed()
        rule.onNodeWithText("Einblenden").performClick()
        rule.waitForIdle()
        assertEquals(listOf("Bank"), onMap())
    }

    /** „Aufzeichnen“ räumt erst die letzte Meldung weg (MainScreen.onRecord), dann scheitert der Start. */
    @Test
    fun aFailedRecordingStartGoesFirst() =
        givesWayTo(MapNotice.NOT_STARTED, context.getString(RecordingTexts.problem(RecordingProblem.STORAGE_FULL))) { stage.say(null) }

    @Test fun aRecordingGapGoesFirst() = givesWayTo(MapNotice.GAP, context.getString(R.string.rec_gap).substringBefore("%1"))
    @Test fun theLocationQuestionGoesFirst() = givesWayTo(MapNotice.EXPLAIN, context.getString(R.string.location_explain))
    @Test fun aDeniedLocationGoesFirst() = givesWayTo(MapNotice.DENIED, context.getString(R.string.location_denied))
    @Test fun locationOffGoesFirst() = givesWayTo(MapNotice.LOCATION_OFF, context.getString(R.string.rec_location_off_banner))

    /** Prüfer Runde 1: Nach einer weiteren Meldung wird der Standort ausgeschaltet. */
    @Test
    fun locationOffGoesFirstAfterAnotherMessage() =
        givesWayTo(MapNotice.LOCATION_OFF, context.getString(R.string.rec_location_off_banner)) { stage.say("Kopiert."); stage.say(null) }

    /** Der Fortschritt einer Übernahme steht nach den 10 Sekunden da; ist sie fertig, kommt die Meldung wieder. */
    @Test
    fun theImportIsCoveredOnlyWhileTheMessageIsNew() {
        stage.show(rule, map = true)
        rule.runOnUiThread { stage.raise(MapNotice.IMPORTING) }
        saveIntoHiddenFolder()
        rule.onNodeWithText(hidden).assertIsDisplayed()
        pass(11_000)
        rule.onNodeWithText(context.getString(R.string.map_importing)).assertIsDisplayed()
        rule.runOnUiThread { stage.lower() }
        rule.waitForIdle()
        rule.onNodeWithText(hidden).assertIsDisplayed()
    }

    /** „Suche GPS“ und „ungefährer Standort“ stehen dahinter. */
    @Test
    fun theMessageStaysBeforeMinorHints() {
        stage.show(rule, map = true)
        saveIntoHiddenFolder()
        pass(60_000)
        for (minor in listOf(MapNotice.SEARCHING, MapNotice.APPROXIMATE)) {
            rule.runOnUiThread { stage.raise(minor) }
            pass(1_000)
            rule.onNodeWithText(hidden).assertIsDisplayed()
        }
    }

    /** Frisch gespeichert sieht man sie auch vor einem Hinweis, der schon dasteht; nach 10 Sekunden steht er wieder da. */
    @Test
    fun aNewMessageIsSeenBeforeAStandingHint() {
        val off = context.getString(R.string.rec_location_off_banner)
        stage.show(rule, map = true)
        rule.runOnUiThread { stage.raise(MapNotice.LOCATION_OFF) }
        rule.waitForIdle()
        rule.onNodeWithText(off).assertIsDisplayed()
        saveIntoHiddenFolder()
        rule.onNodeWithText(hidden).assertIsDisplayed()
        pass(9_000)
        rule.onNodeWithText(hidden).assertIsDisplayed()
        pass(2_000)
        rule.onNodeWithText(off).assertIsDisplayed()
        rule.onNodeWithText(hidden).assertDoesNotExist()
    }

    private fun anEarlierDeletionComesBack(map: Boolean) {
        stage.show(rule, map)
        delete()
        saveIntoHiddenFolder()
        rule.onNodeWithText(hidden).assertIsDisplayed()
        pass(11_500)
        rule.onNodeWithText("Rückgängig").assertIsDisplayed().performClick()
        pass(11_000) // „Punkt ist wieder da“ hat seine Zeit
        assertEquals(listOf("Alt"), onMap())
        rule.onNodeWithText(hidden).assertIsDisplayed()
    }

    @Test fun anEarlierDeletionComesBackOnTheMap() = anEarlierDeletionComesBack(map = true)
    @Test fun anEarlierDeletionComesBackInTheLibrary() = anEarlierDeletionComesBack(map = false)

    /** Gleich geschlossen: „Rückgängig“ zum vorher Gelöschten steht sofort da und wirkt. */
    @Test
    fun anEarlierDeletionComesBackAfterClosing() {
        stage.show(rule, map = false)
        delete()
        saveIntoHiddenFolder()
        pass(1_100)
        rule.onNodeWithText("Schließen").performClick()
        pass(1_100)
        rule.onNodeWithText("Rückgängig").assertIsDisplayed().performClick()
        rule.waitForIdle()
        assertEquals(listOf("Alt"), onMap())
    }

    private fun aLaterDeletionGoesFirst(map: Boolean) {
        stage.show(rule, map)
        saveIntoHiddenFolder()
        pass(60_000)
        delete()
        rule.onNodeWithText("Rückgängig").assertIsDisplayed()
        rule.onNodeWithText(hidden).assertDoesNotExist()
        pass(12_000)
        assertEquals("die Frist läuft normal ab", emptyList<String>(), stage.waiting)
        rule.onNodeWithText(hidden).assertIsDisplayed()
    }

    @Test fun aLaterDeletionGoesFirstOnTheMap() = aLaterDeletionGoesFirst(map = true)
    @Test fun aLaterDeletionGoesFirstInTheLibrary() = aLaterDeletionGoesFirst(map = false)

    /** Doppelt auf „Schließen“ am Gelöschten: Der zweite Tipp trifft die Meldung dahinter nicht. */
    @Test
    fun closingADeletionProtectsTheMessageBehindIt() {
        stage.show(rule, map = true)
        saveIntoHiddenFolder()
        pass(60_000)
        delete()
        pass(1_100)
        rule.onNodeWithText("Schließen").performClick()
        pass(150)
        rule.onNodeWithText(hidden).assertIsDisplayed()
        rule.onNodeWithText("Schließen").performClick()
        pass(1_100)
        rule.onNodeWithText(hidden).assertIsDisplayed()
    }

    /** In der Suche wird Gelöschtes nicht gezeigt; dort steht die Meldung, und das Gelöschte wartet auf die Bibliothek. */
    @Test
    fun theMessageStaysInTheSearchWhileADeletionWaits() {
        stage.show(rule, map = false)
        saveIntoHiddenFolder()
        delete()
        rule.runOnUiThread { stage.searching = true }
        pass(60_000)
        rule.onNodeWithText(hidden).assertIsDisplayed()
        rule.onNodeWithText("Rückgängig").assertDoesNotExist()
        rule.runOnUiThread { stage.searching = false }
        rule.waitForIdle()
        rule.onNodeWithText("Rückgängig").assertIsDisplayed()
    }

    /** Punkt und Ordner ausgeblendet: „Einblenden“ zeigt den Punkt wirklich und nennt beides; Nachbarn behalten ihr Auge. */
    @Test
    fun aPointHiddenTwiceAppearsAndBothAreNamed() {
        stage.show(rule, map = true)
        saveIntoHiddenFolder(visible = false)
        val folder = runBlocking { lib.observeFolders().first() }.single().id
        runBlocking { lib.insertPoint(PointEntity(name = "Nachbar", lat = 50.0, lon = 6.0, symbol = "VIEW", createdAtMillis = 1, folderId = folder, visible = false)) }
        pass(1_100)
        rule.onNodeWithText("Einblenden").performClick()
        rule.waitForIdle()
        assertEquals(listOf("Bank"), onMap())
        rule.onNodeWithText("„Bank“ und der Ordner „Mosel“ sind eingeblendet.").assertIsDisplayed()
    }
}
