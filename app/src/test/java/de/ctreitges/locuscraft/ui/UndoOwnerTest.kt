package de.ctreitges.locuscraft.ui

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.io.PointPhotos
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.MemoryLibraryDao
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.points.PhotoRules
import de.ctreitges.locuscraft.points.PointRules
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

/**
 * „Rückgängig“ gehört zum Vorgang, nicht zum Text seiner Meldung: Es kostet nie einen fertigen Punkt, trifft nie einen
 * anderen Eintrag, und Gelöschtes ist erst weg, wenn der Knopf 10 Sekunden am Stück zu sehen war. P1 bis P9 sind die
 * Proben aus der Prüfung von TF-LIBRARY, Runde 2.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
class UndoOwnerTest {
    @get:Rule
    val rule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val lib = MemoryLibraryDao()
    private val stage = UndoStage(lib)
    private val library get() = stage.library

    private fun show(map: Boolean = false) = stage.show(rule, map)

    private fun file(name: String) = File(context.filesDir, "${PointPhotos.DIR}/$name")
    private fun newPhoto() = PhotoRules.newName().also { file(it).apply { parentFile!!.mkdirs() }.writeText("jpeg") }

    private fun point(name: String): PointEntity = runBlocking {
        lib.point(lib.insertPoint(PointEntity(name = name, lat = 50.3, lon = 6.9, symbol = "VIEW", createdAtMillis = 1, photo = newPhoto())))!!
    }

    private fun points() = runBlocking { lib.allPoints() }.sortedBy { it.id }

    /** Kurz echt warten: Fotos löscht ein Hintergrund-Faden. */
    private fun settle() {
        rule.waitForIdle()
        Thread.sleep(200)
        rule.waitForIdle()
    }

    private fun seconds(n: Int) {
        rule.waitForIdle() // erst zeigen, dann läuft die Frist
        rule.mainClock.advanceTimeBy(n * 1_000L)
        settle()
    }

    private fun onUi(action: () -> Unit) {
        rule.runOnUiThread(action)
        settle()
    }

    private fun delete(p: PointEntity) = onUi { library.deletePoint(PointEdit(p, isNew = false)) }
    private fun undoButtons() = rule.onAllNodesWithText(UNDO).fetchSemanticsNodes().size

    /** Der Nutzer sieht die Meldung, dann tippt er: Bis dahin nehmen ihre Knöpfe Tipps an. */
    private fun untilTappable() {
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_050)
        rule.waitForIdle()
    }

    private fun tap(text: String) {
        untilTappable()
        rule.onNodeWithText(text).performClick()
        settle()
    }

    private fun doubleTap(text: String) {
        untilTappable()
        rule.onNodeWithText(text).performTouchInput { doubleClick() }
        settle()
    }

    private fun assertDeletedButHeld(p: PointEntity) {
        assertTrue("${p.name} noch zurückholbar: ${stage.waiting}", p.name in stage.waiting)
        assertTrue("Foto noch da", file(p.photo!!).exists())
    }

    /** „Meine Punkte“ ist ausgeblendet: „Punkt hier“ landet ohne Ordner, „Speichern“ in diesem Ordner meldet, dass er fehlt. */
    private fun hiddenFolder() = runBlocking {
        lib.insertFolder(FolderEntity(name = context.getString(R.string.point_folder_default), visible = false))
        Unit
    }

    private fun save(p: PointEntity, note: String) =
        onUi { library.savePoint(PointEdit(p, isNew = false), PointRules.form(p, context.getString(R.string.point_folder_default)).copy(note = note)) }

    /** Löscht [first], tippt „Rückgängig“ und löscht [second], solange [first] noch geschrieben wird. */
    private fun deleteWhileRestoring(first: PointEntity, second: PointEntity): CompletableDeferred<Unit> {
        val slow = CompletableDeferred<Unit>()
        delete(first)
        lib.slowInsert = slow
        tap(UNDO)
        delete(second)
        lib.slowInsert = null
        assertEquals("Rückgängig für ${second.name}", 1, undoButtons())
        return slow
    }

    /** Beide stehen im Hinweis, weil der Speicher voll ist. */
    private fun twoFailed(first: PointEntity, second: PointEntity) {
        val slow = deleteWhileRestoring(first, second)
        lib.slowInsert = slow
        tap(UNDO)
        lib.writeError = IOException("database or disk is full")
        lib.slowInsert = null
        slow.complete(Unit)
        settle()
        assertEquals(setOf(first.name, second.name), stage.failed.toSet())
    }

    // --- Schnellpunkt ---

    private fun editedQuickPointHasNoUndo(map: Boolean) {
        hiddenFolder()
        show(map)
        onUi { library.quickPoints.add(50.3, 6.9) }
        assertEquals(1, undoButtons())
        val quick = points().single()
        val photo = newPhoto()

        seconds(11)
        save(quick.copy(photo = photo), note = "Schlüssel unter dem Stein")

        rule.onNodeWithText("Punkt gespeichert: ${quick.name}", substring = true).assertIsDisplayed()
        assertEquals("kein Rückgängig am fertigen Punkt", 0, undoButtons())
        assertEquals("Schlüssel unter dem Stein", points().single().note)
        assertTrue(file(photo).exists())
    }

    @Test
    fun p1_editedQuickPointHasNoUndoInTheLibrary() = editedQuickPointHasNoUndo(map = false)

    @Test
    fun p1_editedQuickPointHasNoUndoOnTheMap() = editedQuickPointHasNoUndo(map = true)

    /**
     * Befund R1 aus der Prüfung von TF-SHELL2: Bearbeiten ohne neuen Namen, solange „Rückgängig“ auf der Karte noch steht.
     * Die Meldung „Punkt gespeichert“ hat denselben Text und bekam dort den Knopf des Schnellpunkts.
     */
    @Test
    fun r1_savingAQuickPointAtOnceEndsItsUndoOnTheMap() {
        hiddenFolder()
        show(map = true)
        onUi { library.quickPoints.add(50.3, 6.9) }
        val photo = newPhoto()

        save(points().single().copy(photo = photo), note = "Bank")

        if (undoButtons() > 0) tap(UNDO) // so kostete es den Punkt
        assertEquals("der fertige Punkt bleibt", listOf("Bank"), points().map { it.note })
        assertTrue("Foto bleibt", file(photo).exists())
        rule.onNodeWithText("Punkt gespeichert", substring = true).assertIsDisplayed()
        assertEquals(0, undoButtons())
    }

    @Test
    fun p9_editingTheFirstQuickPointLeavesTheSecondAlone() {
        hiddenFolder()
        show()
        onUi { library.quickPoints.add(50.3, 6.9) }
        onUi { library.quickPoints.add(50.4, 6.8) }
        val (first, second) = points()
        seconds(11)

        save(first, note = "Bank")

        assertEquals(0, undoButtons())
        assertEquals(listOf(first.id, second.id), points().map { it.id })
    }

    /** Auf anderem Weg geändert, während „Rückgängig“ noch steht. */
    @Test
    fun changedQuickPointStaysAndTheMessageSaysSo() {
        show()
        onUi { library.quickPoints.add(50.3, 6.9) }
        val changed = points().single().copy(note = "Bank", photo = newPhoto())
        runBlocking { lib.updatePoint(changed) }

        tap(UNDO)

        assertEquals(listOf(changed), points())
        assertTrue(file(changed.photo!!).exists())
        rule.onNodeWithText("„${changed.name}“ bleibt", substring = true).assertIsDisplayed()
    }

    /** Bestand wie auf dem Handy: Es verschwindet genau der eben gesetzte Punkt. */
    @Test
    fun undoingAQuickPointTouchesNothingElseInARealisticLibrary() {
        val before = runBlocking {
            repeat(11) { n ->
                val id = lib.insertTrack(TrackEntity(name = "Tour $n", startedAtMillis = 1_000))
                lib.insertTrackPoints(List(9_100) { TrackPointEntity(trackId = id, lat = 50.0 + it * 1e-4, lon = 7.0, timeMillis = it * 1_000L, altitudeM = 300.0) })
            }
            lib.insertPoints(List(4_000) { PointEntity(name = "Punkt $it", lat = 50.3, lon = 6.9, symbol = "PIN", createdAtMillis = 1) })
            lib.data.value
        }
        show()
        onUi { library.quickPoints.add(50.3, 6.9) }
        assertEquals(4_001, points().size)

        tap(UNDO)

        assertEquals(before.points, lib.data.value.points)
        assertEquals(before.tracks, lib.data.value.tracks)
        assertEquals(before.trackPoints, lib.data.value.trackPoints)
    }

    // --- Hinweis bei vollem Speicher ---

    @Test
    fun p2_doubleTapDiscardsOnlyTheVisibleEntry() {
        val a = point("Blick")
        val b = point("Quelle")
        show()
        twoFailed(a, b)
        val visible = library.undoFailed!!.name

        doubleTap("Endgültig löschen")

        val left = listOf(a, b).single { it.name != visible }
        assertEquals(listOf(left.name), stage.failed)
        assertTrue(file(left.photo!!).exists())
        // Danach ist der nächste ganz normal zu entscheiden.
        seconds(2)
        lib.writeError = null
        tap("Noch einmal versuchen")
        assertEquals(listOf(left), points())
    }

    @Test
    fun doubleTapRetriesOnlyTheVisibleEntry() {
        val a = point("Blick")
        val b = point("Quelle")
        show()
        twoFailed(a, b)
        val visible = library.undoFailed!!.name
        lib.writeError = null

        doubleTap("Noch einmal versuchen")

        assertEquals(listOf(visible), points().map { it.name })
        assertEquals(1, stage.failed.size)
    }

    // --- Gelöschtes wartet auf sein „Rückgängig“ ---

    private fun successOfTheFirstLeavesTheSecond(map: Boolean) {
        val a = point("Blick")
        val b = point("Quelle")
        show(map)
        val slow = deleteWhileRestoring(a, b)
        seconds(8)

        slow.complete(Unit)
        settle()

        rule.onNodeWithText("Der Punkt ist wieder da.").assertIsDisplayed()
        assertDeletedButHeld(b)
        seconds(12) // die Bestätigung geht, die Meldung von „Quelle“ kommt wieder
        rule.onNodeWithText("Punkt gelöscht: Quelle").assertIsDisplayed()
        seconds(7) // zusammen wäre die Frist um, am Stück nicht
        tap(UNDO)
        assertEquals(listOf(a, b), points())
        assertTrue(file(b.photo!!).exists())
    }

    @Test
    fun p4_successOfTheFirstLeavesTheSecondInTheLibrary() = successOfTheFirstLeavesTheSecond(map = false)

    @Test
    fun p4_successOfTheFirstLeavesTheSecondOnTheMap() = successOfTheFirstLeavesTheSecond(map = true)

    private fun noticeStopsTheClock(map: Boolean) {
        val a = point("Blick")
        val b = point("Quelle")
        show(map)
        val slow = deleteWhileRestoring(a, b)
        lib.writeError = IOException("database or disk is full")
        slow.complete(Unit)
        settle()
        assertEquals(listOf("Blick"), stage.failed)

        seconds(60) // Platz schaffen dauert

        assertDeletedButHeld(b)
        lib.writeError = null
        tap("Noch einmal versuchen")
        seconds(12)
        tap(UNDO)
        assertEquals(listOf(a, b), points())
    }

    @Test
    fun p5_noticeStopsTheClockInTheLibrary() = noticeStopsTheClock(map = false)

    @Test
    fun p5_noticeStopsTheClockOnTheMap() = noticeStopsTheClock(map = true)

    @Test
    fun p6_deletingTheSameTrackTwiceKeepsItsUndo() {
        val track = runBlocking { lib.track(lib.insertTrack(TrackEntity(name = "Ahrtal", startedAtMillis = 1_000)))!! }
        show()
        onUi {
            library.deleteTrack(track)
            library.deleteTrack(track)
        }
        seconds(12)

        tap(UNDO)

        assertEquals(track, runBlocking { lib.track(track.id) })
    }

    private fun everyDeletionGetsItsTime(map: Boolean) {
        val all = listOf(point("Blick"), point("Quelle"), point("Bank"))
        show(map)
        all.forEach(::delete)
        onUi { stage.say("Karte gewechselt: Eifel") }

        all.forEach(::assertDeletedButHeld)
        seconds(12)
        for (p in all.reversed()) { // das neueste zuerst
            rule.onNodeWithText("Punkt gelöscht: ${p.name}").assertIsDisplayed()
            seconds(7)
            assertDeletedButHeld(p)
            var more = 0
            while (p.name in stage.waiting && more++ < 4) seconds(1)
            assertFalse("Frist vorbei", p.name in stage.waiting)
            seconds(1) // kurze Pause, dann die nächste
            assertFalse("Foto weg", file(p.photo!!).exists())
        }
        assertEquals(0, undoButtons())
        assertEquals(emptyList<PointEntity>(), points())
    }

    @Test
    fun everyDeletionGetsItsTimeInTheLibrary() = everyDeletionGetsItsTime(map = false)

    @Test
    fun everyDeletionGetsItsTimeOnTheMap() = everyDeletionGetsItsTime(map = true)

    @Test
    fun coveredMessageDoesNotRunOut() = hiddenTimeDoesNotCount { stage.covered = it }

    @Test
    fun menuOrOtherAppInFrontStopsTheClock() = hiddenTimeDoesNotCount { stage.focused = !it }

    private fun hiddenTimeDoesNotCount(hide: (Boolean) -> Unit) {
        val p = point("Blick")
        show()
        delete(p)
        seconds(8)
        onUi { hide(true) }
        seconds(60)
        assertDeletedButHeld(p)
        onUi { hide(false) }
        seconds(8)
        assertDeletedButHeld(p)
        seconds(3)
        assertEquals(emptyList<String>(), stage.waiting)
    }

    @Test
    fun undoComesBackAfterTheActivityIsRebuilt() {
        val (a, b) = listOf(point("Blick"), point("Quelle"))
        show(map = true)
        delete(a)
        delete(b)

        onUi { stage.recreate() }

        assertDeletedButHeld(a)
        rule.onNodeWithText("Punkt gelöscht: Quelle").assertIsDisplayed()
        tap(UNDO)
        assertEquals(listOf(b), points())
        assertDeletedButHeld(a)
    }

    private fun doubleTapOnUndoTakesBackOnlyOne(map: Boolean) {
        val (a, b) = listOf(point("Blick"), point("Quelle"))
        show(map)
        delete(a)
        delete(b)

        doubleTap(UNDO)

        assertEquals(listOf(b), points())
        assertDeletedButHeld(a)
    }

    @Test
    fun doubleTapOnUndoTakesBackOnlyOneInTheLibrary() = doubleTapOnUndoTakesBackOnlyOne(map = false)

    @Test
    fun doubleTapOnUndoTakesBackOnlyOneOnTheMap() = doubleTapOnUndoTakesBackOnlyOne(map = true)

    /** „Schließen“ gibt nur den Eintrag auf, dessen Meldung zu sehen war. */
    @Test
    fun doubleTapOnCloseGivesUpOnlyOne() {
        val (a, b) = listOf(point("Blick"), point("Quelle"))
        show(map = true)
        delete(a)
        delete(b)

        doubleTap("Schließen")

        assertEquals(listOf("Blick"), stage.waiting)
        assertDeletedButHeld(a)
        assertFalse(file(b.photo!!).exists())
        seconds(2)
        tap(UNDO)
        assertEquals(listOf(a), points())
    }

    @Test
    fun nothingWaitsAfterUndo() {
        val p = point("Blick")
        show()
        delete(p)
        assertNull(runBlocking { lib.point(p.id) })
        doubleTap(UNDO)
        assertNotNull(runBlocking { lib.point(p.id) })
        assertEquals(emptyList<String>(), stage.waiting + stage.failed)
        seconds(12)
        assertEquals(0, undoButtons())
        assertTrue(file(p.photo!!).exists())
    }

    // --- Die Meldung wechselt unter dem Finger ---

    /** Was hinter oder nach einem Hinweis steht und durch einen falschen Tipp verloren ginge. */
    private enum class Behind { QUICK_POINT, DELETED }

    /** Hinweise, die vor einem Ereignis stehen, und die, die es verdrängt. Aus der Aufzählung, damit kein neuer fehlt.
     * Alle Ereignisse hier haben „Rückgängig“, darum geht auch der Fortschritt der Übernahme hinter sie.
     * HIDDEN braucht einen Punkt im Bestand und steht darum in [HiddenPointMessageTest]. */
    private val above = MapNotice.entries.filter { it < MapNotice.EVENT } - MapNotice.IMPORTING
    private val below = MapNotice.entries - above.toSet() - MapNotice.EVENT - MapNotice.HIDDEN

    private var started = 0

    /** Ohne echtes Warten: Hier sind keine Fotos im Spiel. */
    private fun quick(action: () -> Unit) {
        rule.runOnUiThread(action)
        rule.waitForIdle()
    }

    private fun advance(millis: Long) {
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(millis)
        rule.waitForIdle()
    }

    private fun press(label: String) {
        untilTappable()
        rule.onNodeWithText(label).performClick()
        rule.waitForIdle()
    }

    private val standing get() = stage.seen.lastOrNull()

    /** Startet den Vorgang und liefert den Namen seines Eintrags. */
    private fun start(behind: Behind): String = when (behind) {
        Behind.QUICK_POINT -> {
            quick { library.quickPoints.add(50.3, 6.9) }
            points().single().name
        }
        Behind.DELETED -> "Blick ${++started}".also { name ->
            val p = runBlocking { lib.point(lib.insertPoint(PointEntity(name = name, lat = 50.3, lon = 6.9, symbol = "VIEW", createdAtMillis = 1)))!! }
            quick { library.deletePoint(PointEdit(p, isNew = false)) }
        }
    }

    /** Gleich nach dem Wechsel auf jeden Knopf tippen, der jetzt unter dem Finger liegen könnte. */
    private fun hurriedTaps() {
        advance(150)
        val own = standing?.actionLabel ?: UNDO
        for (label in listOf(own, "Schließen")) {
            if (rule.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()) rule.onNodeWithText(label).performClick()
            rule.waitForIdle()
        }
    }

    /** Die eiligen Tipps kosten nichts, und nach der Sperre wirkt „Rückgängig“ ganz normal. */
    private fun assertProtected(what: String, behind: Behind, name: String) {
        hurriedTaps()
        when (behind) {
            Behind.QUICK_POINT -> assertEquals("$what: Schnellpunkt bleibt", listOf(name), points().map { it.name })
            Behind.DELETED -> assertEquals("$what: Gelöschtes wartet", listOf(name), stage.waiting)
        }
        assertEquals("$what: Rückgängig steht da", 1, undoButtons())
        press(UNDO)
        assertEquals("$what: Rückgängig wirkt danach", if (behind == Behind.DELETED) listOf(name) else emptyList(), points().map { it.name })
        clear()
    }

    /** Wieder von vorn, ohne Meldung und ohne Punkte. */
    private fun clear() {
        quick {
            stage.lower()
            stage.say(null)
        }
        runBlocking { lib.allPoints().forEach { lib.deletePoint(it.id) } }
        rule.waitForIdle()
        assertNull("Bühne leer", standing)
    }

    /** Befund der Prüfung, Runde 1: „Schließen“ am Hinweis doppelt getippt entfernte den Schnellpunkt dahinter. */
    @Test
    fun closingAHintProtectsWhatStandsBehindIt() {
        show(map = true)
        for (notice in above) for (behind in Behind.entries) {
            quick { stage.raise(notice) }
            val name = start(behind)
            press("Schließen")
            assertProtected("$notice, $behind", behind, name)
        }
    }

    @Test
    fun theButtonOfAHintProtectsWhatStandsBehindIt() {
        show(map = true)
        for (notice in above) for (behind in Behind.entries) {
            quick { stage.raise(notice) }
            val own = standing!!.actionLabel
            if (own == null) {
                clear()
                continue
            }
            val name = start(behind)
            press(own)
            assertProtected("$notice, $behind", behind, name)
        }
        assertEquals("„Einstellungen öffnen“ hat gewirkt", 2, stage.opened)
    }

    /** Ohne Tipp: Der Finger ist schon unterwegs, da ist der Grund des Hinweises weg. */
    @Test
    fun aHintThatEndsByItselfProtectsWhatStandsBehindIt() {
        show(map = true)
        for (notice in above) for (behind in Behind.entries) {
            quick { stage.raise(notice) }
            val name = start(behind)
            untilTappable()
            quick { stage.lower() }
            assertProtected("$notice, $behind", behind, name)
        }
    }

    /** Ohne Tipp: Ein neuer Vorgang verdrängt den Hinweis, auf den der Finger zielt. */
    @Test
    fun aHintPushedAsideProtectsTheNewMessage() {
        show(map = true)
        for (notice in below) for (behind in Behind.entries) {
            quick { stage.raise(notice) }
            untilTappable()
            assertNotNull("$notice steht da", standing)
            val name = start(behind)
            assertProtected("$notice, $behind", behind, name)
        }
    }

    /** Früher stand zwischen zwei Gelöschten kurz der Hinweis dahinter, und sein „Schließen“ traf dann das nächste. */
    @Test
    fun noHintSlipsInBetweenTwoDeletions() {
        show(map = true)
        for (notice in below) {
            quick { stage.raise(notice) }
            val first = start(Behind.DELETED)
            start(Behind.DELETED)
            press("Schließen")
            advance(500)
            assertEquals("$notice: gleich das nächste Gelöschte", 1, undoButtons())
            assertProtected("$notice", Behind.DELETED, first)
        }
    }

    /** Nach dem Vorgang kommt der Hinweis: Auch seine Knöpfe trifft kein zweiter Tipp. */
    @Test
    fun closingAnEventProtectsTheHintBehindIt() {
        show(map = true)
        for (notice in below) for (front in Behind.entries) {
            quick { stage.raise(notice) }
            val text = standing!!.text
            clear()
            assertHintProtected("$notice nach $front", notice, text) {
                start(front)
                press("Schließen")
            }
        }
    }

    @Test
    fun aHintProtectsTheHintBehindIt() {
        show(map = true)
        for (front in above) for (notice in below) {
            quick { stage.raise(notice) }
            val text = standing!!.text
            clear()
            assertHintProtected("$notice nach $front", notice, text) {
                quick { stage.raise(front) }
                press("Schließen")
            }
        }
    }

    /** [notice] steht hinter dem, was [front] zeigt und schließt: Eilige Tipps bewirken nichts, nach der Sperre geht er zu. */
    private fun assertHintProtected(what: String, notice: MapNotice, text: String, front: () -> Unit) {
        quick { stage.raise(notice) }
        front()
        // Die Lücke nennt Uhrzeiten; verglichen wird nur, dass derselbe Hinweis steht.
        val hint = standing
        assertEquals("$what: Hinweis steht da", text.take(HINT_START), hint?.text?.take(HINT_START))
        val opened = stage.opened

        hurriedTaps()

        assertEquals("$what: Hinweis bleibt", hint, standing)
        assertEquals("$what: sein Knopf ruht", opened, stage.opened)
        press("Schließen")
        assertNull("$what: danach geht er zu", standing)
        clear()
    }

    private fun anEventProtectsTheDeletionBehindIt(map: Boolean, end: () -> Unit) {
        show(map)
        val name = start(Behind.DELETED)
        quick { stage.say("Karte gewechselt: Eifel") }
        end()
        hurriedTapsOnUndo()
        assertEquals("Gelöschtes wartet", listOf(name), stage.waiting)
        press(UNDO)
        assertEquals("Rückgängig wirkt danach", listOf(name), points().map { it.name })
    }

    /** Die Bibliothek hat kein „Schließen“. */
    private fun hurriedTapsOnUndo() {
        advance(150)
        assertEquals("Rückgängig steht gleich da", 1, undoButtons())
        rule.onNodeWithText(UNDO).performClick()
        rule.waitForIdle()
    }

    @Test
    fun closingAnEventProtectsTheDeletionBehindIt() = anEventProtectsTheDeletionBehindIt(map = true) { press("Schließen") }

    @Test
    fun anExpiredEventProtectsTheDeletionBehindItOnTheMap() = anEventProtectsTheDeletionBehindIt(map = true) { advance(10_050) }

    @Test
    fun anExpiredEventProtectsTheDeletionBehindItInTheLibrary() = anEventProtectsTheDeletionBehindIt(map = false) { advance(10_050) }

    private fun aNewEventProtectsItself(map: Boolean) {
        show(map)
        val gone = start(Behind.DELETED)
        untilTappable()
        val name = start(Behind.QUICK_POINT)
        hurriedTapsOnUndo()
        assertEquals("Schnellpunkt bleibt", listOf(name), points().map { it.name })
        assertEquals("Gelöschtes wartet", listOf(gone), stage.waiting)
    }

    @Test
    fun aNewEventProtectsItselfOnTheMap() = aNewEventProtectsItself(map = true)

    @Test
    fun aNewEventProtectsItselfInTheLibrary() = aNewEventProtectsItself(map = false)

    /** Die Frist zählt erst, wenn der Knopf Tipps annimmt: 10 Sekunden nach der Sperre, nicht nach dem Erscheinen. */
    private fun timeStartsWhenTheButtonWorks(map: Boolean) {
        show(map)
        val name = start(Behind.DELETED)
        advance(10_500)
        assertEquals("noch keine 10 Sekunden antippbar", listOf(name), stage.waiting)
        advance(1_000)
        assertEquals(emptyList<String>(), stage.waiting)
    }

    @Test
    fun timeStartsWhenTheButtonWorksOnTheMap() = timeStartsWhenTheButtonWorks(map = true)

    @Test
    fun timeStartsWhenTheButtonWorksInTheLibrary() = timeStartsWhenTheButtonWorks(map = false)

    /** Der Vorleser liest jede neue Meldung vor: Jede erscheint genau einmal, ohne Lücke und nicht noch einmal nach der Sperre. */
    @Test
    fun eachMessageAppearsOnceWithoutFlicker() {
        show(map = true)
        quick { stage.raise(MapNotice.RECORD_NEEDS_PRECISE) }
        val first = start(Behind.DELETED)
        val second = start(Behind.DELETED)
        press("Schließen")
        press("Schließen")
        advance(3_000)
        assertEquals(
            listOf("Für die Aufzeichnung braucht die App den genauen Standort.", "Punkt gelöscht: $second", "Punkt gelöscht: $first"),
            stage.seen.dropWhile { it == null }.map { it?.text },
        )
    }

    private companion object {
        const val UNDO = "Rückgängig"
        const val HINT_START = 15
    }
}
