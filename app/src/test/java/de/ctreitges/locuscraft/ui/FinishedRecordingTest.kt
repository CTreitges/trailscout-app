package de.ctreitges.locuscraft.ui

import android.content.Context
import android.os.Bundle
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackState
import de.ctreitges.locuscraft.recording.RecordingRules
import de.ctreitges.locuscraft.recording.RecordingService
import de.ctreitges.locuscraft.ui.components.assertFullyReadable
import de.ctreitges.locuscraft.ui.components.show
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.IOException

/**
 * Nach „Stopp“ (M6): sofort gespeichert, danach benennen, fortsetzen, verwerfen; jeder Fehler steht mit Abhilfe im Feld.
 * Die Datenbank ist hier ein Ersatz im Speicher, die echte prüft [FinishedRecordingDbTest].
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FinishedRecordingTest {
    @get:Rule
    val rule = createComposeRule()

    private class FakeStore(vararg tracks: TrackEntity) : FinishedRecordings {
        val tracks = MutableStateFlow(tracks.toList())
        var full = false
        override val active: Flow<TrackEntity?> = this.tracks.map { all -> all.lastOrNull { it.state != TrackState.SAVED } }
        override fun saved(trackId: Long): Flow<FinishedRecording?> =
            tracks.map { all -> all.firstOrNull { it.id == trackId && it.state == TrackState.SAVED }?.let { describe(it) } }
        override suspend fun describe(track: TrackEntity) = FinishedRecording(track, distanceM = 4_200.0, durationMillis = 3_600_000)
        override suspend fun save(track: TrackEntity) = put(track.copy(state = TrackState.SAVED))
        override suspend fun reopen(trackId: Long): Boolean {
            put(reopened(tracks.value.first { it.id == trackId }))
            return true
        }
        override suspend fun delete(track: TrackEntity) = write { all -> all.filter { it.id != track.id } }
        fun put(track: TrackEntity) = write { all -> all.filter { it.id != track.id } + track }
        private fun write(change: (List<TrackEntity>) -> List<TrackEntity>) {
            if (full) throw IOException("database or disk is full")
            tracks.value = change(tracks.value)
        }
        fun state(id: Long) = tracks.value.firstOrNull { it.id == id }?.state
    }

    private val old = TrackEntity(id = 1, name = "Alte Runde", startedAtMillis = 0, activeMillis = 5)
    private val running = TrackEntity(id = 2, name = "Aufzeichnung 22.12.", startedAtMillis = 10, state = TrackState.RECORDING, resumedAtMillis = 10)
    private val store = FakeStore(old, running)
    private var allowed = true
    private var continued = 0
    private var saved = 0

    private fun controller() = FinishedRecordingController(
        CoroutineScope(Dispatchers.Unconfined), store, onContinue = { continued++ }, onSaved = { saved++ }, canRecord = { allowed },
    ).apply { start() }

    private fun stop() = store.put(RecordingRules.stop(running, nowMillis = 1_000))

    @Test
    fun stopSavesAtOnceAndOffersTheField() {
        val finished = controller()
        assertNull(finished.shown)
        stop()
        assertEquals(TrackState.SAVED, store.state(2))
        assertEquals("Aufzeichnung 22.12.", finished.shown?.track?.name)
        assertNull(finished.shown?.problem)
        assertEquals(1, saved)
        assertEquals("vorhandener Track unverändert", old, store.tracks.value.first { it.id == 1L })
    }

    @Test
    fun recordingStoppedBeforeTheAppWasOpenedIsSavedToo() {
        stop()
        assertEquals(TrackState.STOPPED, store.state(2))
        controller()
        assertEquals(TrackState.SAVED, store.state(2))
    }

    @Test
    fun fieldShowsTheNewNameAndSurvivesRotation() {
        val finished = controller()
        stop()
        store.put(finished.shown!!.track.copy(name = "Zum Laacher See"))
        assertEquals("Zum Laacher See", finished.shown?.track?.name)
        val state = Bundle().also(finished::saveState)
        val rotated = controller().apply { restoreState(state) }
        assertEquals("Zum Laacher See", rotated.shown?.track?.name)
    }

    @Test
    fun continueReopensPausedWithNameAndTimeAndTellsTheService() {
        val finished = controller()
        stop()
        store.put(finished.shown!!.track.copy(name = "Neu"))
        finished.continueRecording()
        val track = store.tracks.value.first { it.id == 2L }
        assertEquals(TrackState.PAUSED, track.state)
        assertNull("sonst gälte sie als unterbrochen", track.endedAtMillis)
        assertEquals("Neu", track.name)
        assertEquals(990, track.activeMillis)
        assertEquals(1, continued)
        assertNull(finished.shown)
        assertEquals("nächster Stopp behält den Namen", "Neu", RecordingRules.resume(track, 2_000).name)
    }

    // Befund Prüfer TF-REC: „Weiter aufzeichnen“ scheiterte ohne Meldung.
    @Test
    fun continueWithoutPreciseLocationSaysSoAndChangesNothing() {
        val finished = controller()
        stop()
        allowed = false
        finished.continueRecording()
        assertEquals(FinishProblem.NO_PERMISSION, finished.shown?.problem)
        assertEquals(TrackState.SAVED, store.state(2))
        assertEquals(0, continued)
        allowed = true
        finished.continueRecording()
        assertEquals(1, continued)
    }

    @Test
    fun continueWithFullStorageSaysSoAndChangesNothing() {
        val finished = controller()
        stop()
        store.full = true
        finished.continueRecording()
        assertEquals(FinishProblem.ACTION_FAILED, finished.shown?.problem)
        assertEquals(TrackState.SAVED, store.state(2))
        assertEquals(0, continued)
    }

    @Test
    fun fullStorageKeepsTheRecordingAndRetrySavesIt() {
        val finished = controller()
        val stopped = RecordingRules.stop(running, nowMillis = 1_000)
        store.tracks.value.let { store.full = true; store.tracks.value = it.filter { t -> t.id != 2L } + stopped }
        assertEquals(FinishProblem.NOT_SAVED, finished.shown?.problem)
        assertFalse(finished.shown!!.saved)
        assertEquals("nichts verloren", stopped, store.tracks.value.first { it.id == 2L })
        assertEquals(0, saved)
        store.full = false
        finished.retry()
        assertEquals(TrackState.SAVED, store.state(2))
        assertTrue(finished.shown!!.saved)
        assertNull(finished.shown?.problem)
    }

    @Test
    fun discardRemovesOnlyThisRecording() {
        val finished = controller()
        stop()
        finished.discard()
        assertEquals(listOf(old), store.tracks.value)
        assertNull(finished.shown)
    }

    @Test
    fun nextRecordingClosesTheField() {
        val finished = controller()
        stop()
        store.put(running.copy(id = 3))
        assertNull(finished.shown)
        assertEquals(TrackState.SAVED, store.state(2))
    }

    @Test
    fun folderStaysAfterContinueOtherwiseTheUsualDefault() {
        val folders = listOf(FolderEntity(id = 7, name = "Eifel"), FolderEntity(id = 8, name = "Meine Tracks"))
        assertEquals("Eifel", finishFolder(running.copy(folderId = 7), folders, old.copy(folderId = 8), "Meine Tracks"))
        assertEquals("Meine Tracks", finishFolder(running, folders, null, "Meine Tracks"))
    }

    // --- Feld auf der Karte ---

    /** „Stopp“ in der Benachrichtigung bei geschlossener App: beim nächsten Öffnen dasselbe Feld wie nach Stopp in der App. */
    @Test
    fun stoppedFromTheNotificationShowsTheSameFieldOnTheNextOpening() {
        store.put(RecordingRules.end(RecordingService.ACTION_STOP, running, recordingHere = true, lastPointMillis = null, nowMillis = 1_000))
        val finished = controller()
        panel(finished.shown!!)
        rule.onNodeWithText("Aufzeichnung gespeichert", substring = true).assertIsDisplayed()
        listOf("Name ändern", "Weiter aufzeichnen", "Verwerfen").forEach { rule.onNodeWithText(it).performScrollTo().assertIsDisplayed() }
    }

    /** In der Benachrichtigung gestoppt, danach beendet Android die App: Der gesicherte Zustand ist älter als „Stopp“. */
    @Test
    fun stoppedUnseenShowsTheFieldAfterTheProcessEnded() {
        val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("test-finished", Context.MODE_PRIVATE)
        var visible = true
        fun opened(state: Bundle?) = FinishedRecordingController(
            CoroutineScope(Dispatchers.Unconfined), store, onContinue = {}, unseen = UnseenFinish(prefs), visible = { visible },
        ).apply {
            restoreState(state)
            start()
        }
        val first = opened(null)
        val beforeStop = Bundle().also(first::saveState)
        visible = false
        stop()
        val second = opened(beforeStop)
        assertEquals("Aufzeichnung 22.12.", second.shown?.track?.name)
        second.onSeen()
        assertNull("einmal gesehen, kommt es nach einem Neustart nicht wieder", opened(null).shown)
    }

    @Test
    fun stoppedInTheVisibleAppIsNotRemembered() {
        val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("test-finished", Context.MODE_PRIVATE)
        val memory = UnseenFinish(prefs)
        FinishedRecordingController(CoroutineScope(Dispatchers.Unconfined), store, onContinue = {}, unseen = memory).start()
        stop()
        assertNull(memory.trackId)
    }

    private val taps = mutableListOf<String>()

    private fun panel(finished: FinishedRecording, fontScale: Float = 1f) = rule.show(fontScale) {
        FinishedRecordingPanel(
            finished,
            FinishedRecordingActions(
                { taps += "rename" }, { taps += "continue" }, { taps += "discard" }, { taps += "retry" }, { taps += "close" },
                { taps += "allow" }, { taps += "storage" },
            ),
        )
    }

    private val savedTrack = running.copy(state = TrackState.SAVED)

    @Test
    fun panelNamesTheRecordingAndDiscardAsksFirst() {
        panel(FinishedRecording(savedTrack, 4_200.0, 3_600_000))
        rule.onNodeWithText("Aufzeichnung gespeichert", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Name ändern").performClick()
        rule.onNodeWithText("Verwerfen").performClick()
        assertEquals(listOf("rename"), taps)
        rule.onNodeWithText("Aufzeichnung wirklich verwerfen? Alle Punkte werden gelöscht.").assertIsDisplayed()
        rule.onNodeWithText("Abbrechen").performClick()
        assertEquals(listOf("rename"), taps)
    }

    @Test
    fun panelOffersTheRemedyForEachProblem() {
        panel(FinishedRecording(savedTrack, 0.0, 0, problem = FinishProblem.NO_PERMISSION))
        rule.onNodeWithText("genauen Standort", substring = true).assertExists()
        rule.onNodeWithText("Erlauben").performScrollTo().performClick()
        assertEquals(listOf("allow"), taps)
    }

    @Test
    fun panelKeepsTheFullStorageMessage() {
        panel(FinishedRecording(running.copy(state = TrackState.STOPPED), 0.0, 0, problem = FinishProblem.NOT_SAVED))
        rule.onNodeWithText("Nicht gespeichert", substring = true).assertExists()
        rule.onNodeWithText("Deine Aufzeichnung ist noch da. Schaffe Platz auf dem Handy", substring = true).assertExists()
        rule.onNodeWithText("Speicher ansehen").performScrollTo().performClick()
        rule.onNodeWithText("Noch einmal versuchen").performScrollTo().performClick()
        assertEquals(listOf("storage", "retry"), taps)
        rule.onNodeWithText("Schließen").assertDoesNotExist()
    }

    @Test
    fun panelIsReadableAtDoubleFontSize() {
        panel(FinishedRecording(savedTrack, 4_200.0, 3_600_000), fontScale = 2f)
        listOf("Name ändern", "Weiter aufzeichnen", "Verwerfen", "Schließen").forEach {
            rule.onNodeWithText(it, useUnmergedTree = true).performScrollTo().assertIsDisplayed().assertFullyReadable()
        }
    }
}
