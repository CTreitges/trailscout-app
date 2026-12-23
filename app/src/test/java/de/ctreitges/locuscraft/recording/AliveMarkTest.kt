package de.ctreitges.locuscraft.recording

import de.ctreitges.locuscraft.library.TrackState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Dauer nach einem Absturz (F19): Wer rastet, bekommt keine neuen Punkte. Letzter Punkt nach 12 min, der Dienst lebte
 * bis 16:30 min, also zählen 16:30 min, nicht 12.
 */
class AliveMarkTest {
    @get:Rule val dir = TemporaryFolder()

    private val minute = 60_000L
    private val t0 = 1_700_000_000_000L
    private val lastPoint = t0 + 12 * minute
    private val alive = t0 + 16 * minute + 30_000
    private val opened = t0 + 40 * minute
    private val recording = RecordingRules.start(t0, RecordingProfile.WALK, "Runde").copy(id = 7)
    private val mark = AliveMark(trackId = 7, resumedAtMillis = t0, atMillis = alive)
    private val file get() = File(dir.root, AliveMarkFile.FILE_NAME)

    // Regeln

    @Test
    fun restBeforeTheCrashCounts() {
        // Neustart 30 s nach dem Abbruch: Es fehlt nichts, die Aufzeichnung läuft im selben Abschnitt weiter.
        val restarted = alive + 30_000
        val soon = RecordingRules.reopen(recording, lastPoint, restarted, mark)
        assertEquals(17 * minute, RecordingRules.activeMillis(soon.track, restarted))
        assertNull(soon.gap)
        // Neustart viel später: Die Rast bis zum Abbruch zählt trotzdem.
        val late = RecordingRules.reopen(recording, lastPoint, opened, mark)
        assertEquals(16 * minute + 30_000, RecordingRules.activeMillis(late.track, opened))
    }

    @Test
    fun timeWithoutTheAppStaysOutAndEveryWayUsesTheSameTime() {
        val counted = alive - t0
        val reopened = RecordingRules.reopen(recording, lastPoint, opened, mark)
        assertEquals("Lücke beginnt beim Abbruch", RecordingGap(alive, opened), reopened.gap)
        assertEquals(counted + minute, RecordingRules.activeMillis(reopened.track, opened + minute))
        for (service in listOf(RecordingProblem.STANDS, RecordingProblem.INTERRUPTED)) {
            assertEquals(service.name, alive, RecordingRules.standsSince(recording, service, lastPoint, opened, mark))
        }
        for (action in listOf(RecordingService.ACTION_PAUSE, RecordingService.ACTION_STOP)) {
            val ended = RecordingRules.end(action, recording, recordingHere = false, lastPoint, opened, mark)
            assertEquals(action, counted, ended.activeMillis)
            assertEquals(action, 40 * minute, RecordingRules.end(action, recording, recordingHere = true, lastPoint, opened, mark).activeMillis)
        }
        val refused = RecordingRules.withoutForeground(RecordingService.ACTION_RESTORE, recording, lastPoint, opened, mark)
        assertEquals(alive, RecordingRules.interruptedSince(refused))
        assertEquals(counted, refused.activeMillis)
    }

    @Test
    fun aPointAfterTheMarkWins() {
        assertEquals(RecordingGap(alive + 20_000, opened), RecordingRules.reopen(recording, alive + 20_000, opened, mark).gap)
    }

    @Test
    fun foreignOldAndFutureMarksDoNotCount() {
        val wrong = mapOf(
            "andere Aufzeichnung" to mark.copy(trackId = 8),
            "früherer Abschnitt" to mark.copy(resumedAtMillis = t0 - 5 * minute),
            "Zukunft" to mark.copy(atMillis = opened + 1),
            "vor dem Start" to mark.copy(atMillis = t0 - 1),
        )
        for ((name, other) in wrong) {
            assertEquals(name, RecordingRules.reopen(recording, lastPoint, opened), RecordingRules.reopen(recording, lastPoint, opened, other))
            assertEquals(name, lastPoint, RecordingRules.standsSince(recording, RecordingProblem.STANDS, lastPoint, opened, other))
            val stopped = RecordingRules.end(RecordingService.ACTION_STOP, recording, recordingHere = false, lastPoint, opened, other)
            assertEquals(name, 12 * minute, stopped.activeMillis)
        }
    }

    @Test
    fun anOwnPauseNeverBecomesRecordingTime() {
        val paused = RecordingRules.pause(recording, lastPoint)
        assertEquals(Reopened(paused, null), RecordingRules.reopen(paused, lastPoint, opened, mark))
        // Weiter nach 30 min. Während der Pause ging die Uhr falsch: Der alte Merker liegt jetzt scheinbar danach.
        val resumed = RecordingRules.resume(paused, t0 + 30 * minute)
        val old = mark.copy(atMillis = t0 + 35 * minute)
        val stopped = RecordingRules.end(RecordingService.ACTION_STOP, resumed, recordingHere = false, lastPoint, opened, old)
        assertEquals(TrackState.STOPPED, stopped.state)
        assertEquals(12 * minute, stopped.activeMillis)
    }

    // Datei

    @Test
    fun theLastMarkIsReadBack() = runBlocking {
        val marks = AliveMarkFile(file)
        assertNull("noch kein Merker", marks.read())
        marks.write(mark)
        marks.write(mark.copy(atMillis = alive + 30_000))
        assertEquals(mark.copy(atMillis = alive + 30_000), AliveMarkFile(file).read())
        assertEquals("nur die eine Datei", listOf(AliveMarkFile.FILE_NAME), dir.root.list()!!.toList())
    }

    @Test
    fun aDamagedFileIsNoMark() = runBlocking {
        for (text in listOf("", " ", "7", "7 $t0", "7 $t0 $alive 1", "7 $t0 1,5", "7 $t0 99999999999999999999", "\u0000\u0000\u0000")) {
            file.writeText(text)
            assertNull("„$text“", AliveMarkFile(file).read())
        }
        file.delete()
        file.mkdir()
        assertNull("Ordner statt Datei", AliveMarkFile(file).read())
    }

    @Test
    fun aFailedWriteKeepsTheLastMark() = runBlocking {
        val marks = AliveMarkFile(file)
        marks.write(mark)
        val blocked = File(file.path + ".part/x").apply { mkdirs() }
        marks.write(mark.copy(atMillis = alive + 30_000))
        assertTrue(blocked.exists())
        assertEquals(mark, marks.read())
    }

    @Test
    fun theFileIsNeverTouchedOnTheCallingThread() = runBlocking {
        val threads = CopyOnWriteArraySet<Thread>()
        val watched = object : File(file.path) {
            override fun getPath(): String = super.getPath().also { threads += Thread.currentThread() }
        }
        AliveMarkFile(watched).write(mark)
        assertTrue(threads.isNotEmpty())
        assertFalse(Thread.currentThread() in threads)
    }
}
