package de.ctreitges.locuscraft.ui

import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.library.LibraryDao
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.library.Undoable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** „Verschieben“ läuft. [formChanged] = im Formular steht Ungespeichertes, [cameFrom] = der Bildschirm unter dem Formular. */
data class PointMove(val formChanged: Boolean, val cameFrom: Screen)

/** Punkt [pointId] steht jetzt an [to]; „Rückgängig“ bringt ihn nach [from] und lässt alles andere, wie es ist. */
class MovedPoint(val pointId: Long, val from: GeoPoint, val to: GeoPoint, override val message: String) : Undoable

/**
 * „Verschieben“ im Punkt-Formular (map-screen.md §2.8): Das Formular macht dem Fadenkreuz Platz, „Liegt richtig“ ändert
 * nur die Stelle in der Datenbank. Steht im Formular Ungespeichertes, kommt es danach mit allem Getippten zurück
 * ([rememberPointFormDrafts]), sonst bleibt die Karte.
 */
class PointMover(
    private val context: Context,
    private val scope: CoroutineScope,
    private val lib: LibraryDao,
    private val library: LibraryController,
    /** Karte frei machen und das Fadenkreuz an diese Stelle setzen. */
    private val onStart: (GeoPoint) -> Unit,
    /** Fadenkreuz wegnehmen. */
    private val onEnd: () -> Unit,
    private val onUndoable: (MovedPoint) -> Unit,
    private val onMessage: (String) -> Unit,
) {
    var move by mutableStateOf<PointMove?>(null)
        private set
    private var writing = false

    /** Stelle vor dem Verschieben, solange das Formular danach noch offen ist: Auch nach „Speichern“ gibt es „Rückgängig“. */
    private var movedFrom: GeoPoint? = null

    fun start(formChanged: Boolean) {
        if (library.storing) return // Das Formular schließt gleich, dem Kreuz fehlte dann sein Punkt.
        val point = library.pointEdit?.point ?: return
        val below = library.screen
        onStart(point.spot) // beendet ein stehendes Kreuz; darum gilt [move] erst danach
        move = PointMove(formChanged, below)
    }

    /** Das Kreuz ist weg, ohne dass verschoben wurde: nach „Abbrechen“ zurück ins Formular; sonst nur, wenn dort etwas verloren ginge. */
    fun crossClosed(cancelled: Boolean) {
        val going = move ?: return
        move = null
        if (cancelled) library.screen = going.cameFrom else if (!going.formChanged) library.cancelPointEdit()
    }

    /** Etwas anderes soll geöffnet werden. */
    fun leave() {
        if (move != null) onEnd()
    }

    /** „Liegt richtig“. Scheitert das Schreiben, bleibt das Kreuz stehen. */
    fun confirm(to: GeoPoint) {
        val going = move ?: return
        val id = library.pointEdit?.point?.id ?: return
        if (writing) return
        writing = true
        attempt(onFailed = onMessage, finally = { writing = false }) {
            // Frisch aus der Datenbank: Name, Notiz, Foto und Ordner bleiben, wie sie gespeichert sind.
            val now = lib.point(id)
            val moved = now != null && now.spot != to
            if (now != null) library.selected.select(id) // auch ohne Schieben: Er ist danach auf der Karte zu sehen
            if (now != null && moved) {
                lib.updatePoint(now.at(to))
                library.quickPoints.onEdited(id)
                relocate(id, to)
                if (going.formChanged && library.pointEdit?.point?.id == id) movedFrom = movedFrom ?: now.spot // sonst ist das Formular schon zu
            }
            if (move === going) {
                move = null
                if (now != null && going.formChanged) library.screen = going.cameFrom else library.cancelPointEdit()
                onEnd()
            }
            if (now == null) {
                onMessage(context.getString(R.string.pointplace_gone))
            } else if (moved) {
                onUndoable(MovedPoint(id, now.spot, to, context.getString(R.string.pointplace_moved, now.name)))
            }
        }
    }

    fun undo(done: MovedPoint) = attempt(onFailed = { onUndoable(MovedPoint(done.pointId, done.from, done.to, it)) }) {
        val now = lib.point(done.pointId)
        when {
            now == null -> onMessage(context.getString(R.string.pointplace_gone))
            now.spot != done.to -> onMessage(context.getString(R.string.undo_point_changed, now.name))
            else -> {
                lib.updatePoint(now.at(done.from))
                library.selected.select(now.id)
                relocate(now.id, done.from)
                onMessage(context.getString(R.string.pointplace_moved_back, now.name))
            }
        }
    }

    /** Das Formular ist zu. Kam der Punkt zwischendurch an eine neue Stelle, gehört an die Meldung zu [saved] das „Rückgängig“ dafür. */
    fun formClosed(saved: PointEntity? = null): MovedPoint? {
        val from = movedFrom
        movedFrom = null
        if (saved == null || from == null || from == saved.spot) return null
        return MovedPoint(saved.id, from, saved.spot, context.getString(R.string.pointplace_saved_moved, saved.name))
    }

    /** Das offene Formular kennt noch die alte Stelle; „Speichern“ schriebe sie sonst zurück. */
    private fun relocate(id: Long, to: GeoPoint) {
        val edit = library.pointEdit?.takeIf { !it.isNew && it.point.id == id } ?: return
        library.pointEdit = edit.copy(point = edit.point.at(to))
    }

    private fun attempt(onFailed: (String) -> Unit, finally: () -> Unit = {}, block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // Speicher voll, Datenbank
                Log.w("PointMover", "Punkt nicht verschoben", e)
                onFailed(context.getString(R.string.lib_change_failed))
            } finally {
                finally()
            }
        }
    }

    fun saveState(out: Bundle) {
        move?.let {
            out.putBoolean(KEY_CHANGED, it.formChanged)
            out.putString(KEY_CAME_FROM, it.cameFrom.name)
        }
        movedFrom?.let { out.putDoubleArray(KEY_MOVED_FROM, doubleArrayOf(it.lat, it.lon)) }
    }

    fun restoreState(state: Bundle) {
        move = Screen.entries.firstOrNull { it.name == state.getString(KEY_CAME_FROM) }?.let { PointMove(state.getBoolean(KEY_CHANGED), it) }
        movedFrom = state.getDoubleArray(KEY_MOVED_FROM)?.let { (lat, lon) -> GeoPoint(lat, lon) }
    }

    private companion object {
        const val KEY_CHANGED = "pointMove.formChanged"
        const val KEY_CAME_FROM = "pointMove.cameFrom"
        const val KEY_MOVED_FROM = "pointMove.movedFrom"
    }
}

private val PointEntity.spot get() = GeoPoint(lat, lon)
private fun PointEntity.at(spot: GeoPoint) = copy(lat = spot.lat, lon = spot.lon)

/** Schlüssel des Formulars: Wechselt der Punkt, beginnt es neu (keine Werte des vorigen Punkts). */
val PointEdit.formKey: String get() = "${point.id}/$isNew/${point.createdAtMillis}"

/**
 * Hält Getipptes im Punkt-Formular, auch während es beim „Verschieben“ nicht zu sehen ist. Ist der Punkt [open] zu,
 * wird es vergessen: Beim nächsten Öffnen steht wieder das Gespeicherte da.
 */
@Composable
fun rememberPointFormDrafts(open: PointEdit?): SaveableStateHolder {
    val drafts = rememberSaveableStateHolder()
    val key = open?.formKey
    DisposableEffect(key) { onDispose { key?.let(drafts::removeState) } }
    return drafts
}
