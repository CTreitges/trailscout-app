package de.ctreitges.locuscraft.ui

import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.io.ExportTarget
import de.ctreitges.locuscraft.io.GeoExporter
import de.ctreitges.locuscraft.io.GeoFormat
import de.ctreitges.locuscraft.io.PointPhotos
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.FolderRename
import de.ctreitges.locuscraft.library.LibraryDao
import de.ctreitges.locuscraft.library.LibraryQuery
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.library.TrackActivity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackSort
import de.ctreitges.locuscraft.library.TrackSummary
import de.ctreitges.locuscraft.planner.plannerPointsOf
import de.ctreitges.locuscraft.points.PointForm
import de.ctreitges.locuscraft.points.PointRules
import de.ctreitges.locuscraft.points.SelectedPoint
import de.ctreitges.locuscraft.recording.LiveFormat
import de.ctreitges.locuscraft.recording.SaveForm
import de.ctreitges.locuscraft.track.ElevationProfile
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.ProfilePoint
import de.ctreitges.locuscraft.ui.library.DeletedItem
import de.ctreitges.locuscraft.ui.library.HiddenPoint
import de.ctreitges.locuscraft.ui.library.LibraryUiState
import de.ctreitges.locuscraft.ui.library.ShowOnMap
import de.ctreitges.locuscraft.ui.library.TrackValues
import de.ctreitges.locuscraft.ui.library.UndoDelete
import de.ctreitges.locuscraft.ui.library.Undoable
import de.ctreitges.locuscraft.io.TrackImageFile
import de.ctreitges.locuscraft.map.MapImage
import de.ctreitges.locuscraft.share.GeoBox
import de.ctreitges.locuscraft.io.TrackImageMaker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Punkte und Bibliothek: welcher Bildschirm offen ist, welcher Punkt bearbeitet wird, und die Datenbank-Aktionen dazu.
 * Rückmeldungen („Punkt gespeichert: …“) gehen an [onMessage], solche mit Knopf („Rückgängig“, „Einblenden“) samt ihrem Vorgang an [onUndoable].
 */
class LibraryController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val lib: LibraryDao,
    /** Kartenbild der aktiven Offline-Karte für das Bild beim Teilen (null = ohne Kartenbild). */
    mapImage: suspend (GeoBox) -> MapImage? = { null },
    private val undoDelete: UndoDelete = UndoDelete.app,
    quickUndo: QuickUndo = QuickUndo(),
    /** null = Meldung ohne Knopf, nur ihr Text an [onMessage]. */
    private val onUndoable: ((Undoable) -> Unit)? = null,
    /** Karte an der Stelle eines Punkts zeigen. */
    private val onShowPoint: (GeoPoint) -> Unit = {},
    /** „Verschieben“: Fadenkreuz an diese Stelle, und es wieder wegnehmen ([PointMover]). */
    onMovePoint: (GeoPoint) -> Unit = {},
    onMoveEnd: () -> Unit = {},
    private val onMessage: (String) -> Unit,
) {
    var screen by mutableStateOf(Screen.MAP)
    var pointEdit by mutableStateOf<PointEdit?>(null)

    /** Punkt, dessen Formular zu sehen ist; beim „Verschieben“ bleibt [pointEdit] offen, das Formular aber weg. */
    val pointForm: PointEdit? get() = pointEdit.takeIf { mover.move == null }

    /** Sortieren, Filtern, Suchen der Bibliothek; übersteht Drehen und Prozessende (Bundle). */
    var query by mutableStateOf(LibraryQuery())
        private set

    /** Track im Bearbeiten-Bildschirm (null = keiner offen). */
    var trackEdit by mutableStateOf<TrackEntity?>(null)

    /** Zeitpunkt der letzten Abfrage-Änderung, bis die Liste danach gezeichnet ist (Messung „Sortieren ≤ 300 ms“). */
    private var queryChangedAt: Long? = null

    /** Zugeklappte Ordner, offene Track-Seite, Stelle in der Liste. */
    val ui = LibraryUiState()

    /** Punkt oder Track ließ sich nicht speichern (Speicher voll): Das Formular bleibt offen, ein Hinweis steht davor. */
    var saveFailed by mutableStateOf(false)
        private set

    /** Formular wird gerade in die Datenbank geschrieben: kein zweites Speichern, kein Verwerfen, kein Verschieben. */
    var storing = false
        private set

    private val values = TrackValues(lib)
    private val exporter = GeoExporter(context, lib)
    private val imageMaker = TrackImageMaker(context, lib, mapImage)

    /** „Als Bild teilen“ (F35): Vorschau-Bildschirm offen (null = zu). */
    var trackImage by mutableStateOf<TrackImageState?>(null)
        private set
    private var imageJob: Job? = null

    /** Foto im offenen Punkt-Bildschirm (F25), eigener Baustein. */
    val photo = PointPhotoEditor(context, scope, PointPhotos(context), edit = { pointEdit }, update = { pointEdit = it })
    val photos: PointPhotos get() = photo.photos

    /** Punkt, den die Karte in jedem Fall zeigt, eigener Baustein. */
    val selected = SelectedPoint()

    /** „Punkt hier“ mit Rückgängig (F25), eigener Baustein. */
    val quickPoints =
        QuickPointController(context, scope, lib, onUndoable = ::announce, undo = quickUndo, onSaved = selected::select, onMessage = onMessage)

    /** „Auf der Karte zeigen“ am Punkt und die Rückfrage „Einblenden?“, eigener Baustein. */
    val showOnMap = ShowOnMap(
        scope, lib,
        onGo = { id, spot ->
            mover.leave()
            selected.select(id)
            cancelPointEdit()
            onShowPoint(spot)
        },
        onFailed = { onMessage(context.getString(R.string.lib_change_failed)) },
    )

    /** „Verschieben“ im Punkt-Formular, eigener Baustein. */
    val mover = PointMover(context, scope, lib, this, onStart = onMovePoint, onEnd = onMoveEnd, onUndoable = ::announce, onMessage = onMessage)

    /** „Liegt richtig“ am Fadenkreuz: neue Stelle für den Punkt, der gerade verschoben wird, sonst ein neuer Punkt. */
    fun onPlaced(spot: GeoPoint) = if (mover.move != null) mover.confirm(spot) else startNewPoint(spot.lat, spot.lon)

    /**
     * Vor jedem anderen Punkt-Formular: beendet ein laufendes „Verschieben“. false = Dabei kam das Formular mit
     * Ungespeichertem zurück (oder es ist schon eines offen); es geht vor, sonst wäre das Getippte weg.
     */
    private fun makeRoomForForm(): Boolean {
        mover.leave()
        return pointEdit == null
    }

    fun startNewPoint(lat: Double, lon: Double, name: String? = null) {
        if (!makeRoomForForm()) return
        val now = System.currentTimeMillis()
        val title = name ?: context.getString(R.string.point_default_name, LiveFormat.dateTime(now))
        pointEdit = PointEdit(PointRules.newPoint(lat, lon, title, now), isNew = true)
    }

    /** Punkt-Bildschirm schließen ohne Speichern: ein noch nicht gespeichertes Foto wird gelöscht. */
    fun cancelPointEdit() {
        if (storing) return
        pointEdit?.pendingPhoto?.let(::dropPhoto)
        pointEdit = null
        mover.formClosed()
        photo.hint = null
    }

    private fun dropPhoto(name: String) = photo.drop(name)

    /**
     * Beim Start: Fotos löschen, die kein Punkt (und kein wiederhergestellter offener Punkt) mehr nennt. Liest die
     * Datenbank zuerst, damit ein Foto nie vor seinem Punkt verschwindet.
     */
    fun sweepPhotos() {
        val edit = pointEdit
        val held = undoDelete.heldPhotos // vor der Abfrage: Danach kann der Punkt schon zurück sein
        scope.launch {
            val keep = lib.allPhotos().toSet() + listOfNotNull(edit?.point?.photo, edit?.savedPhoto) + held + undoDelete.heldPhotos
            val removed = withContext(Dispatchers.IO) { photos.keepOnly(keep) }
            if (removed > 0) Log.i(TAG, "Verwaiste Fotos gelöscht: $removed")
        }
    }

    /** Kurzes Tippen auf die Karte, wenn sie keiner anderen Arbeit gehört: Den Punkt darunter wählen und öffnen. Neben allen Punkten ist danach keiner gewählt. */
    fun tapMap(pointId: Long?): Boolean {
        if (pointId == null) selected.clear() else openPoint(pointId)
        return pointId != null
    }

    fun openPoint(pointId: Long) {
        scope.launch {
            val point = lib.point(pointId) ?: return@launch
            // Inzwischen schon ein anderer Punkt offen (z. B. langes Tippen direkt danach): den nicht verdrängen.
            if (pointEdit != null) return@launch
            pointEdit = PointEdit(point, isNew = false)
            selected.select(pointId)
        }
    }

    /**
     * „Zur Karte“ von außen (nach einem Import): Kartenbildschirm zeigen. Ein offenes Punkt-Formular bleibt — ein neuer
     * Punkt steht noch nicht in der Datenbank und ginge sonst verloren.
     */
    fun showMap() {
        screen = Screen.MAP
        // Review PR #26: sonst öffnete „Bibliothek“ später wieder das alte Bearbeiten-Formular statt der Liste.
        trackEdit = null
        ui.openTrack = null
    }

    fun folderNameFor(edit: PointEdit, folders: List<FolderEntity>, points: List<PointEntity>): String =
        PointRules.defaultFolder(
            point = edit.point,
            isNew = edit.isNew,
            lastPoint = PointRules.lastOwnPoint(points, folders, context.getString(R.string.parking_folder)),
            folders = folders,
            fallback = context.getString(R.string.point_folder_default),
        )

    /** Offener Bildschirm und Punkt im Punkt-Bildschirm überstehen Drehen, Dunkelmodus-Wechsel und Prozessende. */
    fun saveState(out: Bundle) {
        out.putString(KEY_SCREEN, screen.name)
        pointEdit?.let { out.putBundle(KEY_POINT_EDIT, it.toBundle()) }
        out.putString(KEY_SORT, query.sort.name)
        out.putString(KEY_ACTIVITY, query.activity?.name)
        out.putBoolean(KEY_ONLY_VISIBLE, query.onlyVisible)
        out.putString(KEY_TEXT, query.text)
        trackEdit?.let { out.putLong(KEY_TRACK_EDIT, it.id) }
        ui.save(out)
        mover.saveState(out)
        quickPoints.saveState(out)
        showOnMap.saveState(out)
        selected.id.value?.let { out.putLong(KEY_SELECTED, it) }
    }

    fun restoreState(state: Bundle?) {
        if (state == null) return
        screen = Screen.entries.firstOrNull { it.name == state.getString(KEY_SCREEN) } ?: Screen.MAP
        pointEdit = state.getBundle(KEY_POINT_EDIT)?.let(PointEdit::fromBundle)
        mover.restoreState(state)
        query = LibraryQuery(
            sort = TrackSort.entries.firstOrNull { it.name == state.getString(KEY_SORT) } ?: TrackSort.DATE,
            activity = TrackActivity.entries.firstOrNull { it.name == state.getString(KEY_ACTIVITY) },
            onlyVisible = state.getBoolean(KEY_ONLY_VISIBLE),
            text = state.getString(KEY_TEXT).orEmpty(),
        )
        ui.restore(state)
        quickPoints.restoreState(state)
        showOnMap.restoreState(state)
        if (state.containsKey(KEY_SELECTED)) selected.select(state.getLong(KEY_SELECTED))
        // Eingaben im Formular stellt rememberSaveable wieder her; hier nur, welcher Track offen war.
        if (state.containsKey(KEY_TRACK_EDIT)) {
            val id = state.getLong(KEY_TRACK_EDIT)
            scope.launch { trackEdit = lib.track(id) }
        }
    }

    fun updateQuery(q: LibraryQuery) {
        if (q == query) return
        queryChangedAt = SystemClock.elapsedRealtimeNanos()
        query = q
    }

    /** Liste nach einer Abfrage-Änderung gezeichnet: Dauer ins Log (Messung mit dem echten Bestand). */
    fun onListShown(trackCount: Int) {
        val since = queryChangedAt ?: return
        queryChangedAt = null
        val ms = (SystemClock.elapsedRealtimeNanos() - since) / 1_000_000.0
        Log.i(TAG, "Liste nach Sortieren/Filtern in ${"%.1f".format(java.util.Locale.ROOT, ms)} ms: $trackCount Tracks, $query")
    }

    /**
     * Bearbeiten speichern: nur Name, Beschreibung, Aktivität und Ordner dieses Tracks (LibraryDao.editTrack). Das
     * Formular schließt erst danach, damit bei vollem Speicher keine Eingabe verloren geht.
     */
    fun saveTrackEdit(track: TrackEntity, form: SaveForm) = store {
        val ok = lib.editTrack(track.id, form.name, form.description, form.activity, form.folder)
        val saved = if (ok) lib.track(track.id) else null
        trackEdit = null
        onMessage(if (saved != null) context.getString(R.string.track_saved, saved.name) else context.getString(R.string.track_gone))
    }

    /** Aus einem Formular speichern; ein Fehler lässt es offen ([saveFailed]). */
    private fun store(block: suspend () -> Unit) {
        if (storing) return
        storing = true
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // Speicher voll, Datenbank
                Log.w(TAG, "Nicht gespeichert", e)
                saveFailed = true
            } finally {
                storing = false
            }
        }
    }

    fun dismissSaveFailed() {
        saveFailed = false
    }

    /** Änderung ohne Formular (löschen, kopieren, ein-/ausblenden): Bei einem Fehler sagt eine Meldung ([onFailed]), dass nichts geschah. */
    private fun change(onFailed: (String) -> Unit = { onMessage(it) }, block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // Speicher voll, Datenbank
                Log.w(TAG, "Nicht geändert", e)
                onFailed(context.getString(R.string.lib_change_failed))
            }
        }
    }

    /** „<Name> (Kopie)“ mit allen Trackpunkten anlegen; das Original bleibt unverändert. */
    fun copyTrack(track: TrackEntity) = change {
        val name = context.getString(R.string.track_copy_name, track.name)
        val copyId = lib.copyTrack(track.id, name)
        onMessage(if (copyId != null) context.getString(R.string.track_copied, name) else context.getString(R.string.track_gone))
    }

    /** Zuletzt angelegter Punkt: Ein zweiter Tipp auf „Speichern“, während das Formular schon schließt, legt ihn nicht noch einmal an. */
    private var lastCreated: PointEdit? = null

    /** Mit [show] danach „Auf der Karte zeigen“. [onSaved] läuft nur, wenn der Punkt in der Datenbank steht. */
    fun savePoint(edit: PointEdit, form: PointForm, show: Boolean = false, onSaved: () -> Unit = {}) = store {
        if (edit === lastCreated) return@store
        val folderId = lib.folderFor(form.folder)
        val point = PointRules.apply(edit.point, form, folderId)
        val id = if (edit.isNew) lib.insertPoint(point) else point.id.also { lib.updatePoint(point) }
        if (edit.isNew) lastCreated = edit
        selected.select(id)
        quickPoints.onEdited(point.id)
        pointEdit = null
        photo.hint = null
        onSaved()
        val moved = mover.formClosed(saved = point)
        // Foto ersetzt oder entfernt: das alte erst nach dem Speichern löschen.
        edit.savedPhoto?.takeIf { it != point.photo }?.let(::dropPhoto)
        val folder = folderId?.let { lib.folder(it) }
        val hidden = folder?.takeUnless { it.visible }
        // Beides hat einen Knopf: „ausgeblendet“ wartet hinter dem Verschieben und steht wieder da, sobald dessen Meldung weg ist (MapMessages).
        if (hidden != null) announce(HiddenPoint(hidden.id, id, context.getString(R.string.point_saved_hidden, point.name, hidden.name)))
        if (moved != null) announce(moved)
        if (hidden == null && moved == null) onMessage(context.getString(R.string.point_saved, point.name))
        if (show) showOnMap.goToPoint(id)
    }

    /** Punkt löschen, mit „Rückgängig“; sein gespeichertes Foto bleibt so lange liegen, ein gerade neu gewähltes geht sofort. */
    fun deletePoint(edit: PointEdit) {
        if (storing) return
        pointEdit = null
        mover.formClosed()
        photo.hint = null
        edit.pendingPhoto?.let(::dropPhoto)
        change {
            undoDelete.delete(edit.savedPhoto) {
                lib.takePoint(edit.point.id)?.let { DeletedItem.Point(it, context.getString(R.string.point_deleted, it.name)) }
            }?.let(::announce)
        }
    }

    /** Track löschen, mit „Rückgängig“. */
    fun deleteTrack(track: TrackEntity) {
        ui.openTrack = null
        change {
            val gone = undoDelete.delete(photo = null) {
                lib.takeTrack(track.id)?.let { DeletedItem.Track(it, context.getString(R.string.track_deleted, it.track.name)) }
            }
            if (gone != null) announce(gone) else onMessage(context.getString(R.string.track_gone))
        }
    }

    private fun announce(done: Undoable) = onUndoable?.invoke(done) ?: onMessage(done.message)

    /** Lässt sich [done] noch zurücknehmen? */
    fun canUndo(done: Undoable): Boolean = when (done) {
        is DeletedItem -> done in undoDelete.waiting
        is HiddenPoint, is MovedPoint -> true
        else -> done === quickPoints.last
    }

    /** Knopf an der Meldung zu [done], also „Rückgängig“ oder „Einblenden“; ist der Vorgang inzwischen erledigt oder abgelaufen, passiert nichts. */
    fun undo(done: Undoable) {
        when (done) {
            is DeletedItem -> if (undoDelete.take(done)) putBack(done)
            is QuickPoint -> quickPoints.undo(done)
            is HiddenPoint -> showFolder(done)
            is MovedPoint -> mover.undo(done)
        }
    }

    /** Nur auf Wunsch des Nutzers: Die App blendet einen Ordner nie von selbst ein. Scheitert es, steht „Einblenden“ auch an der Fehlermeldung. */
    private fun showFolder(of: HiddenPoint) = change(onFailed = { announce(HiddenPoint(of.folderId, of.pointId, it)) }) {
        val point = lib.point(of.pointId)
        lib.showPoint(of.pointId)
        lib.folder(of.folderId)?.let {
            onMessage(
                if (point?.visible == false) context.getString(R.string.vis_shown_both, point.name, it.name)
                else context.getString(R.string.show_folder_done, it.name),
            )
        }
    }

    /** „Rückgängig“ für [done] ist vorbei (lange genug gezeigt oder geschlossen): Gelöschtes ist endgültig weg, ein Schnellpunkt bleibt. */
    fun forgetUndo(done: Undoable) {
        when (done) {
            is DeletedItem -> undoDelete.forget(done)?.let(::dropPhoto)
            is QuickPoint -> quickPoints.forget(done)
        }
    }

    /** Gelöschtes, das „Rückgängig“ nicht zurückholen konnte (Speicher voll): steht im Hinweis, bis der Nutzer entscheidet. */
    val undoFailed: DeletedItem? get() = undoDelete.failed.firstOrNull()

    /** Ein Hinweis aus LibraryDialogs liegt über der Meldung. */
    val showsNotice: Boolean get() = saveFailed || undoFailed != null || quickPoints.failed != null || showOnMap.question != null

    /** Die eine Angabe, ob die Meldung in der Bibliothek zu sehen ist: Die Seite zeigt sie, und kein Hinweis liegt davor. */
    val messageStands: Boolean get() = ui.messageShown && !showsNotice

    fun retryUndo(item: DeletedItem) {
        if (undoDelete.retake(item)) putBack(item)
    }

    fun discardUndo(item: DeletedItem) {
        undoDelete.discard(item)?.let(::dropPhoto)
    }

    private fun putBack(item: DeletedItem) {
        // Drehen bricht das Zurückschreiben nicht ab, sonst wäre offen, ob der Eintrag wieder da ist.
        scope.launch {
            withContext(NonCancellable) {
                try {
                    undoDelete.putBack(item, lib)
                    onMessage(context.getString(if (item is DeletedItem.Point) R.string.lib_point_back else R.string.lib_track_back))
                } catch (e: Exception) { // Speicher voll, Datenbank: den Hinweis zeigt undoFailed
                    Log.w(TAG, "Nicht wiederhergestellt", e)
                }
            }
        }
    }

    fun deleteFolder(folder: FolderEntity) = change {
        val folderPhotos = lib.photosIn(folder.id)
        lib.deleteFolder(folder.id)
        folderPhotos.forEach(::dropPhoto)
        onMessage(context.getString(R.string.folder_deleted, folder.name))
    }

    /** Ordner umbenennen; null = nicht gespeichert (Speicher voll). Das Ergebnis zeigt der Dialog. */
    suspend fun renameFolder(folder: FolderEntity, name: String): FolderRename? = try {
        lib.renameFolder(folder.id, name).also {
            if (it == FolderRename.DONE) onMessage(context.getString(R.string.lib_folder_renamed, name.trim()))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) { // Speicher voll, Datenbank
        Log.w(TAG, "Ordner nicht umbenannt", e)
        null
    }

    /** Punkte für „Im Planer öffnen“ laden und an [open] geben, sonst sagen, warum nicht. */
    fun loadPlannerPoints(track: TrackEntity, open: (List<GeoPoint>) -> Unit) = change {
        val line = lib.trackPoints(track.id).map { GeoPoint(it.lat, it.lon) }
        val points = withContext(Dispatchers.Default) { plannerPointsOf(line, track.kind) }
        if (points == null) onMessage(context.getString(R.string.nav_track_too_short)) else open(points)
    }

    suspend fun summaries(tracks: List<TrackEntity>): Map<Long, TrackSummary> = values.summaries(tracks)

    suspend fun elevation(track: TrackEntity): ElevationProfile? = values.elevation(track)

    /** Datei schreiben und „Teilen mit …“ öffnen; Fehler (Speicher voll) als Meldung. */
    fun share(target: ExportTarget, format: GeoFormat) {
        scope.launch {
            try {
                val file = exporter.export(target, format) ?: return@launch
                context.startActivity(exporter.shareIntent(file, format, context.getString(R.string.share_chooser)))
            } catch (e: IOException) { // Speicher voll
                onMessage(context.getString(R.string.share_failed))
            } catch (e: RuntimeException) { // Datenbank, FileProvider, keine App zum Teilen
                onMessage(context.getString(R.string.share_failed))
            }
        }
    }

    /** Bild des Tracks erzeugen und als Vorschau zeigen; ein noch laufendes Bild wird abgebrochen. */
    fun shareImage(trackId: Long) {
        imageJob?.cancel()
        trackImage = TrackImageState.Busy
        imageJob = scope.launch {
            trackImage = try {
                val started = SystemClock.elapsedRealtime()
                val image = imageMaker.make(trackId, ::elevation)
                image?.let { Log.i(TAG, "Bild ${it.file.name}: ${it.file.length() / 1024} KB in ${SystemClock.elapsedRealtime() - started} ms") }
                if (image == null) onMessage(context.getString(R.string.track_gone))
                image?.let(TrackImageState::Ready)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) { // Speicher voll
                TrackImageState.Failed
            } catch (e: RuntimeException) { // Datenbank, FileProvider
                Log.w(TAG, "Bild fehlgeschlagen", e)
                TrackImageState.Failed
            } catch (e: OutOfMemoryError) { // Review PR #32: Bild (≈ 7 MB) passt nicht mehr in den Speicher
                Log.w(TAG, "Bild: zu wenig Speicher", e)
                TrackImageState.Failed
            }
        }
    }

    fun closeImage() {
        imageJob?.cancel()
        imageJob = null
        trackImage = null
    }

    /** Fertiges Bild an „Teilen mit …“ geben (nur lesend, nur diese Datei). */
    fun sendImage(image: TrackImageFile) {
        try {
            context.startActivity(exporter.imageShareIntent(image.file, context.getString(R.string.share_chooser)))
        } catch (e: RuntimeException) { // FileProvider, keine App zum Teilen
            onMessage(context.getString(R.string.share_failed))
        }
    }

    fun actions(
        onShowTrack: (TrackEntity) -> Unit,
        onImportFile: () -> Unit,
        onFollowTrack: (TrackEntity, Boolean) -> Unit = { _, _ -> },
        onShowSpot: (TrackEntity, ProfilePoint) -> Unit = { _, _ -> },
        onOpenInPlanner: (TrackEntity) -> Unit = {},
        onUndo: (Undoable) -> Unit = ::undo,
        onDismissStatus: () -> Unit = {},
    ) = LibraryActions(
        onBack = { screen = Screen.MAP },
        onFolderVisible = { f, v -> change { if (v) lib.setFolderVisible(f.id, true) else hideFolder(f.id) } },
        onTrackVisible = { t, v -> if (v) showOnMap.showTrack(t.id) else change { lib.setTrackVisible(t.id, false) } },
        onPointVisible = { p, v -> if (v) showOnMap.showPoint(p.id) else change { hidePoint(p.id) } },
        onShowTrack = { t ->
            showMap()
            onShowTrack(t)
        },
        onFollowTrack = { t, reversed ->
            showMap()
            onFollowTrack(t, reversed)
        },
        onOpenInPlanner = onOpenInPlanner,
        onEditPoint = { if (makeRoomForForm()) pointEdit = PointEdit(it, isNew = false) },
        onDeleteTrack = ::deleteTrack,
        onDeleteFolder = { deleteFolder(it) },
        onRenameFolder = ::renameFolder,
        onUndo = onUndo,
        onDismissStatus = onDismissStatus,
        onShare = ::share,
        onShareImage = ::shareImage,
        photoFile = photos::file,
        onImportFile = onImportFile,
        onQuery = ::updateQuery,
        onEditTrack = { trackEdit = it },
        onCopyTrack = {
            ui.openTrack = null // zur Liste, dort steht die Kopie
            copyTrack(it)
        },
        onListShown = ::onListShown,
        loadElevation = ::elevation,
        onShowSpot = { t, spot ->
            showMap()
            onShowSpot(t, spot)
        },
    )

    /** Wer einen Punkt oder seinen Ordner ausblendet, will ihn nicht mehr sehen, auch wenn er gewählt ist. */
    private suspend fun hidePoint(pointId: Long) {
        lib.setPointVisible(pointId, false)
        if (selected.id.value == pointId) selected.clear()
    }

    private suspend fun hideFolder(folderId: Long) {
        lib.setFolderVisible(folderId, false)
        val chosen = selected.id.value ?: return
        // Auch gerade gelöscht: Sonst stünde er nach „Rückgängig“ trotz des ausgeblendeten Ordners auf der Karte.
        val point = undoDelete.point(chosen) ?: lib.point(chosen)
        if (point?.folderId == folderId) selected.clear()
    }

    private companion object {
        const val TAG = "TrailScoutLibrary"
        const val KEY_SCREEN = "library.screen"
        const val KEY_POINT_EDIT = "library.pointEdit"
        const val KEY_SORT = "library.sort"
        const val KEY_ACTIVITY = "library.activity"
        const val KEY_ONLY_VISIBLE = "library.onlyVisible"
        const val KEY_TEXT = "library.text"
        const val KEY_TRACK_EDIT = "library.trackEdit"
        const val KEY_SELECTED = "library.selectedPoint"
    }
}

/** Vorschau „Als Bild teilen“: wird erstellt, fertig oder fehlgeschlagen. */
sealed interface TrackImageState {
    data object Busy : TrackImageState
    data class Ready(val image: TrackImageFile) : TrackImageState
    data object Failed : TrackImageState
}
