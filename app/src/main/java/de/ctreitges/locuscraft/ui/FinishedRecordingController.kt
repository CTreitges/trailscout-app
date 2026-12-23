package de.ctreitges.locuscraft.ui

import android.content.SharedPreferences
import android.os.Bundle
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.LibraryDao
import de.ctreitges.locuscraft.library.TrackDao
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackState
import de.ctreitges.locuscraft.recording.LiveValues
import de.ctreitges.locuscraft.recording.RecordingRules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Was nach „Stopp“ nicht geklappt hat: das Speichern selbst oder danach Weiter aufzeichnen bzw. Verwerfen. */
enum class FinishProblem { NOT_SAVED, NO_PERMISSION, ACTION_FAILED }

/** Beendete Aufzeichnung für das Feld auf der Karte; [hiddenFolder] = ihr Ordner, wenn er ausgeblendet ist. */
data class FinishedRecording(
    val track: TrackEntity,
    val distanceM: Double,
    val durationMillis: Long,
    val hiddenFolder: String? = null,
    val problem: FinishProblem? = null,
) {
    /** false = Speichern ist gescheitert, sie steht noch gestoppt in der Datenbank. */
    val saved: Boolean get() = track.state == TrackState.SAVED
}

/** Datenbank-Seite von [FinishedRecordingController] (im Test ersetzbar). */
interface FinishedRecordings {
    /** Laufende, pausierte oder gestoppte, noch nicht gespeicherte Aufzeichnung. */
    val active: Flow<TrackEntity?>

    /** Gespeicherter Track; null, sobald es ihn nicht mehr gibt oder er wieder aufgezeichnet wird. */
    fun saved(trackId: Long): Flow<FinishedRecording?>

    suspend fun describe(track: TrackEntity): FinishedRecording

    suspend fun save(track: TrackEntity)

    /** Beendeten Track wieder zur pausierten Aufzeichnung machen; false = nicht möglich, nichts geändert. */
    suspend fun reopen(trackId: Long): Boolean

    suspend fun delete(track: TrackEntity)
}

/** Track, der endete, während die App nicht zu sehen war; übersteht das Prozessende. */
class UnseenFinish(private val prefs: SharedPreferences) {
    var trackId: Long?
        get() = prefs.getLong(KEY, NONE).takeIf { it != NONE }
        set(value) = prefs.edit { if (value == null) remove(KEY) else putLong(KEY, value) }

    companion object {
        const val PREFS = "finished"
        private const val KEY = "unseen"
        private const val NONE = -1L
    }
}

/**
 * „Stopp“ speichert sofort mit den Vorgaben, ohne Formular dazwischen. Danach bietet ein Feld auf der Karte Name ändern,
 * Weiter aufzeichnen und Verwerfen an; es sperrt nichts, eine Navigation bleibt bedienbar. Maßgeblich ist nur der
 * Zustand in der Datenbank: Auch eine Aufzeichnung, die aus der Benachrichtigung oder vor einem Prozessende gestoppt
 * wurde, wird so gespeichert.
 */
class FinishedRecordingController(
    private val scope: CoroutineScope,
    private val store: FinishedRecordings,
    /** Dienst anstoßen, nachdem die Aufzeichnung wieder offen ist. */
    private val onContinue: () -> Unit,
    private val onSaved: (TrackEntity) -> Unit = {},
    /** Genauer Standort erlaubt? Ohne ihn könnte der Dienst nicht weiter aufzeichnen. */
    private val canRecord: () -> Boolean = { true },
    private val unseen: UnseenFinish? = null,
    /** Ist die App gerade zu sehen? Sonst merkt sich [unseen] den Track bis [onSeen]. */
    private val visible: () -> Boolean = { true },
) {
    /** Feld auf der Karte; null = keins. */
    var shown by mutableStateOf<FinishedRecording?>(null)
        private set

    private var watching: Job? = null

    fun start() {
        scope.launch {
            store.active.distinctUntilChanged().collect { track ->
                when (track?.state) {
                    TrackState.STOPPED -> finish(track)
                    TrackState.RECORDING, TrackState.PAUSED -> dismiss()
                    TrackState.SAVED, null -> Unit
                }
            }
        }
    }

    private suspend fun finish(track: TrackEntity) {
        try {
            store.save(track)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) { // Speicher voll: Der Track bleibt gestoppt in der Datenbank, nichts geht verloren.
            Log.e(TAG, "Aufzeichnung nicht gespeichert", e)
            shown = unsaved(track)
            return
        }
        if (!visible()) unseen?.trackId = track.id
        watch(track.id)
        onSaved(track)
    }

    private suspend fun unsaved(track: TrackEntity): FinishedRecording {
        val described = try {
            store.describe(track)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Strecke nicht lesbar", e)
            FinishedRecording(track, distanceM = 0.0, durationMillis = track.activeMillis)
        }
        return described.copy(problem = FinishProblem.NOT_SAVED)
    }

    /** Name und Ordner können sich ändern (Name ändern, Bibliothek): Das Feld zeigt immer den Stand der Datenbank. */
    private fun watch(trackId: Long) {
        watching?.cancel()
        watching = scope.launch { store.saved(trackId).collect { shown = it } }
    }

    /** Die App ist zu sehen und damit das Feld; ab hier sichert es [saveState]. */
    fun onSeen() {
        unseen?.trackId = null
    }

    fun dismiss() {
        watching?.cancel()
        watching = null
        shown = null
    }

    /** Noch einmal speichern, nachdem es gescheitert ist. */
    fun retry() {
        val current = shown?.takeIf { !it.saved } ?: return
        scope.launch { finish(current.track) }
    }

    /**
     * Erst die Erlaubnis prüfen, dann die Datenbank ändern: Scheitert eines davon, sagt es das Feld, und die
     * Aufzeichnung bleibt, wie sie war. Danach steht sie auf „Pausiert“; was der Dienst meldet, zeigt das
     * Aufzeichnungsfeld.
     */
    fun continueRecording() = act { current ->
        if (!canRecord()) {
            shown = current.copy(problem = FinishProblem.NO_PERMISSION)
        } else {
            check(store.reopen(current.track.id)) { "Aufzeichnung lässt sich nicht wieder öffnen" }
            onContinue()
        }
    }

    fun discard() = act { current ->
        store.delete(current.track)
        dismiss()
    }

    private fun act(block: suspend (FinishedRecording) -> Unit) {
        val current = shown ?: return
        scope.launch {
            try {
                block(current)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Aufzeichnung nicht geändert", e)
                if (shown?.track?.id == current.track.id) shown = current.copy(problem = FinishProblem.ACTION_FAILED)
            }
        }
    }

    /** Das Feld übersteht Drehen und Prozessende; eine noch gestoppte Aufzeichnung findet [start] von selbst. */
    fun saveState(out: Bundle) {
        shown?.takeIf { it.saved }?.let { out.putLong(KEY_TRACK, it.track.id) }
    }

    fun restoreState(state: Bundle?) {
        // [unseen] geht vor: Der gesicherte Zustand ist dann älter als „Stopp“.
        val id = unseen?.trackId ?: state?.takeIf { it.containsKey(KEY_TRACK) }?.getLong(KEY_TRACK)
        if (id != null) watch(id)
    }

    private companion object {
        const val TAG = "TrailScoutFinished"
        const val KEY_TRACK = "finished.track"
    }
}

/**
 * Ordner beim Speichern nach „Stopp“: Hatte die Aufzeichnung schon einen (nach „Weiter aufzeichnen“), bleibt er; sonst
 * die übliche Vorgabe ([RecordingRules.defaultFolder]).
 */
internal fun finishFolder(track: TrackEntity, folders: List<FolderEntity>, lastRecorded: TrackEntity?, fallback: String): String =
    folders.firstOrNull { it.id == track.folderId }?.name ?: RecordingRules.defaultFolder(folders, lastRecorded, fallback)

/**
 * Beendeten Track wieder zur Aufzeichnung machen: pausiert statt gestoppt (gestoppt würde sofort wieder gespeichert)
 * und ohne Endzeit. Alle Angaben, auch ein geänderter Name, bleiben.
 */
internal fun reopened(track: TrackEntity): TrackEntity =
    track.copy(state = TrackState.PAUSED, endedAtMillis = null, resumedAtMillis = null)

/** [FinishedRecordings] auf der App-Datenbank. */
class RoomFinishedRecordings(
    private val dao: TrackDao,
    private val lib: LibraryDao,
    private val fallbackFolder: String,
) : FinishedRecordings {
    override val active: Flow<TrackEntity?> get() = dao.observeActiveTrack()

    override fun saved(trackId: Long): Flow<FinishedRecording?> =
        lib.observeSavedTracks().map { tracks -> tracks.firstOrNull { it.id == trackId } }
            .distinctUntilChanged()
            .map { track -> track?.let { describe(it) } }

    override suspend fun describe(track: TrackEntity): FinishedRecording {
        val points = lib.trackPoints(track.id)
        val folder = track.folderId?.let { lib.folder(it) }
        val values = withContext(Dispatchers.Default) { LiveValues.of(track, points, track.endedAtMillis ?: track.startedAtMillis) }
        return FinishedRecording(track, values.distanceM, values.durationMillis, folder?.takeIf { !it.visible }?.name)
    }

    override suspend fun save(track: TrackEntity) {
        val folder = finishFolder(track, lib.observeFolders().first(), lib.observeLastRecordedTrack().first(), fallbackFolder)
        dao.updateTrack(RecordingRules.save(track, RecordingRules.saveForm(track, folder), lib.folderFor(folder)))
    }

    override suspend fun reopen(trackId: Long): Boolean {
        // Läuft schon die nächste Aufzeichnung, darf es keine zweite offene geben.
        val active = dao.activeTrack()
        if (active != null && active.id != trackId) return false
        val track = lib.track(trackId)?.takeIf { it.state == TrackState.SAVED || it.state == TrackState.STOPPED } ?: return false
        dao.updateTrack(reopened(track))
        return true
    }

    override suspend fun delete(track: TrackEntity) =
        if (track.state == TrackState.SAVED) lib.deleteSavedTrack(track.id) else dao.deleteTrack(track.id)
}
