package de.ctreitges.locuscraft.ui

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.test.core.app.ApplicationProvider
import de.ctreitges.locuscraft.library.MemoryLibraryDao
import de.ctreitges.locuscraft.location.LocationBanner
import de.ctreitges.locuscraft.location.LocationStatus
import de.ctreitges.locuscraft.recording.RecordingGap
import de.ctreitges.locuscraft.recording.RecordingProblem
import de.ctreitges.locuscraft.ui.components.TsMessage
import de.ctreitges.locuscraft.ui.components.TsMessageBar
import de.ctreitges.locuscraft.ui.library.LibraryDialogs
import de.ctreitges.locuscraft.ui.library.UndoDelete
import de.ctreitges.locuscraft.ui.library.Undoable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/** Bibliothek oder Karte mit Meldung, Frist und Hinweisen, verdrahtet wie in MainActivity, MainScreen und MainOverlays. */
class UndoStage(val lib: MemoryLibraryDao) {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val undo = UndoDelete()
    private var activity = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val messages = MapMessages(context.resources, undo)
    private val quickUndo = QuickUndo()
    var library by mutableStateOf(newLibrary())
        private set

    /** Ein anderer Bildschirm liegt über der Meldung. */
    var covered by mutableStateOf(false)

    /** Die Suche liegt über der Karte; ihre Meldung steht unter der Trefferliste. */
    var searching by mutableStateOf(false)

    /** false = ein Menü, Dialog oder eine andere App liegt davor (Robolectric nimmt dem Fenster den Fokus nicht selbst). */
    var focused by mutableStateOf(true)

    /** Zustände, aus denen Hinweise der Karte entstehen; [raise] setzt sie. */
    private var conditions by mutableStateOf(NoticeConditions())

    /** Jede Meldung der Karte in der Reihenfolge, in der sie zu sehen war; null = dazwischen stand keine da. */
    val seen = mutableListOf<TsMessage?>()

    /** So oft hat der eigene Knopf eines Hinweises gewirkt. */
    var opened = 0
        private set

    /** Gelöschtes, das noch zurückkommen kann, und Gelöschtes im Hinweis. */
    val waiting: List<String> get() = undo.waiting.map { it.name }
    val failed: List<String> get() = undo.failed.map { it.name }

    private fun newLibrary() =
        LibraryController(context, activity, lib, undoDelete = undo, quickUndo = quickUndo, onUndoable = messages::say) { messages.say(it) }

    fun say(text: String?) = messages.say(text)

    /** Der Grund für [notice] tritt ein. Ohne `else`: Ein neuer Hinweis fällt beim Übersetzen auf. */
    fun raise(notice: MapNotice) {
        conditions = when (notice) {
            MapNotice.IMPORTING -> conditions.copy(importing = true)
            MapNotice.RECORD_NEEDS_PRECISE -> conditions.also { messages.recordNeedsPrecise = true }
            MapNotice.EVENT -> conditions.also { say("Karte gewechselt: Eifel") }
            MapNotice.NOT_STARTED -> conditions.copy(notStarted = RecordingProblem.STORAGE_FULL)
            MapNotice.GAP -> conditions.copy(gap = RecordingGap(1_000, System.nanoTime() / 1_000_000 + 600_000)) // jedes Mal eine andere
            MapNotice.EXPLAIN -> conditions.copy(banner = LocationBanner.EXPLAIN)
            MapNotice.DENIED -> conditions.copy(banner = LocationBanner.DENIED)
            MapNotice.LOCATION_OFF -> conditions.copy(banner = LocationBanner.OFF)
            MapNotice.HIDDEN -> error("entsteht nur beim Speichern in einen ausgeblendeten Ordner")
            MapNotice.SEARCHING -> conditions.copy(status = LocationStatus.SEARCHING)
            MapNotice.APPROXIMATE -> conditions.copy(status = LocationStatus.APPROXIMATE)
        }
    }

    /** Alle Gründe fallen weg; Ereignisse bleiben. */
    fun lower() {
        conditions = NoticeConditions()
        messages.recordNeedsPrecise = false
    }

    /** Neue Activity, etwa beim Drehen: Meldungen und Schnellpunkt bleiben wie in KeptMessages. */
    fun recreate() {
        activity.cancel()
        activity = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        library = newLibrary()
        library.sweepPhotos()
    }

    private fun over(done: Undoable) {
        messages.leave(done)
        library.forgetUndo(done)
    }

    fun show(rule: ComposeContentTestRule, map: Boolean) = rule.setContent {
        val window = object : WindowInfo {
            override val isWindowFocused get() = focused
        }
        val folders by remember { lib.observeFolders() }.collectAsState(null)
        val points by remember { lib.observePoints() }.collectAsState(null)
        LaunchedEffect(folders, points) { messages.onLibraryChanged(folders ?: return@LaunchedEffect, points ?: return@LaunchedEffect) }
        CompositionLocalProvider(LocalWindowInfo provides window) {
            Box {
                if (searching) Search() else if (map) Map() else Library()
                LibraryDialogs(library, onStorage = {})
            }
        }
    }

    @Composable
    private fun Library() {
        val recent = messages.recent()
        val place = rememberMessagePlace()
        MessageTouch(recent, place, uncovered = !covered && !library.showsNotice, onUndoOver = ::over)
        val actions = library.actions(
            {}, {},
            onUndo = { messages.undo(recent, library::undo) },
            onDismissStatus = { closeLibraryMessage(library, messages, recent) },
        )
        LibraryScreen(emptyList(), emptyMap(), recent?.text, actions, Modifier.messagePlace(place), ui = library.ui, undo = recent?.undo)
    }

    @Composable
    private fun Search() {
        val saved = messages.recent(aboveTheMap = true)
        FindFrame(
            saved,
            onDismiss = { closeLibraryMessage(library, messages, saved) },
            onAction = { messages.undo(saved, library::undo) },
        ) {}
    }

    @Composable
    private fun Map() {
        val conditions = conditions
        val effects = NoticeEffects(
            undo = library::undo,
            forgetUndo = library::forgetUndo,
            dismissBanner = { this.conditions = this.conditions.copy(banner = LocationBanner.NONE) },
            clearNotStarted = { this.conditions = this.conditions.copy(notStarted = null) },
            allowLocation = { opened++ },
            openAppSettings = { opened++ },
            openLocationSettings = { opened++ },
            problem = { opened++ },
        )
        val notice = messages.shown(conditions)
        SideEffect { if (seen.isEmpty() || seen.last() !== notice?.message) seen += notice?.message }
        val place = rememberMessagePlace()
        MessageTouch(notice, place, uncovered = !covered && !library.showsNotice, onUndoOver = ::over)
        TsMessageBar(
            notice?.message,
            onDismiss = { notice?.let { messages.close(it, conditions, effects) } },
            onAction = { notice?.let { messages.act(it, conditions, effects) } },
            onTimeout = { notice?.let(messages::expire) },
            modifier = Modifier.messagePlace(place),
        )
    }
}
