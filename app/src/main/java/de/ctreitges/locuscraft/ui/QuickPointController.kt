package de.ctreitges.locuscraft.ui

import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.library.LibraryDao
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.points.PointRules
import de.ctreitges.locuscraft.recording.LiveFormat
import de.ctreitges.locuscraft.ui.library.Undoable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Schnellpunkt (F25): „Punkt hier“ speichert mit einem Tipp — Standard-Symbol, Name mit Uhrzeit, Ordner wie beim neuen
 * Punkt. Neben seiner Meldung steht „Rückgängig“ ([undo]), solange niemand den Punkt bearbeitet hat.
 */
class QuickPointController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val lib: LibraryDao,
    private val onUndoable: (QuickPoint) -> Unit,
    private val undo: QuickUndo = QuickUndo(),
    private val onMessage: (String) -> Unit,
) {
    /** Zuletzt gesetzter Schnellpunkt, solange er rückgängig zu machen ist. */
    var last by undo::last
        private set

    /** Nicht gespeicherter Schnellpunkt (Speicher voll): Stelle und Uhrzeit bleiben für [retry]. */
    var failed by mutableStateOf<UnsavedQuickPoint?>(null)
        private set

    fun add(lat: Double, lon: Double) = save(UnsavedQuickPoint(lat, lon, System.currentTimeMillis()))

    fun retry() {
        failed?.let(::save)
    }

    fun giveUp() {
        failed = null
    }

    /** Ein nicht gespeicherter Schnellpunkt übersteht Drehen und Prozessende. */
    fun saveState(out: Bundle) {
        failed?.let {
            out.putDoubleArray(KEY_SPOT, doubleArrayOf(it.lat, it.lon))
            out.putLong(KEY_TIME, it.atMillis)
        }
    }

    fun restoreState(state: Bundle) {
        failed = state.getDoubleArray(KEY_SPOT)?.let { (lat, lon) -> UnsavedQuickPoint(lat, lon, state.getLong(KEY_TIME)) }
    }

    private fun save(spot: UnsavedQuickPoint) {
        failed = null
        scope.launch {
            try {
                insert(spot)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // Speicher voll, Datenbank
                Log.w("QuickPoint", "Punkt nicht gespeichert", e)
                failed = spot
            }
        }
    }

    private suspend fun insert(spot: UnsavedQuickPoint) {
        val (lat, lon, now) = spot
        val point = PointRules.newPoint(lat, lon, context.getString(R.string.quick_point_name, LiveFormat.time(now)), now)
        val folders = lib.observeFolders().first()
        val folderName = PointRules.defaultFolder(
            point = point,
            isNew = true,
            lastPoint = PointRules.lastOwnPoint(lib.allPoints(), folders, context.getString(R.string.parking_folder)),
            folders = folders,
            fallback = context.getString(R.string.point_folder_default),
        )
        val folderId = lib.folderFor(folderName)
        val saved = point.copy(folderId = folderId).let { it.copy(id = lib.insertPoint(it)) }
        // Review PR #33: landet er in einem ausgeblendeten Ordner, sagt die Meldung das (wie beim Punkt-Bildschirm).
        val folder = folderId?.let { lib.folder(it) }
        val message = if (folder != null && !folder.visible) {
            context.getString(R.string.point_saved_hidden, point.name, folder.name)
        } else {
            context.getString(R.string.quick_point_saved, point.name)
        }
        last = QuickPoint(saved, message).also(onUndoable)
    }

    /** Punkt [pointId] wurde bearbeitet und gespeichert: Er gehört jetzt dem Nutzer, „Rückgängig“ ist vorbei. */
    fun onEdited(pointId: Long) {
        if (last?.id == pointId) last = null
    }

    /** Die Meldung ist weg; der Punkt bleibt. */
    fun forget(quick: QuickPoint) {
        if (last === quick) last = null
    }

    /** Entfernt genau [quick], und nur, solange er noch so ist, wie er gesetzt wurde. */
    fun undo(quick: QuickPoint) {
        if (last !== quick) return
        last = null
        scope.launch {
            try {
                val now = lib.point(quick.id) ?: return@launch
                if (now == quick.saved) {
                    lib.deletePoint(quick.id)
                    onMessage(context.getString(R.string.quick_point_undone, now.name))
                } else {
                    onMessage(context.getString(R.string.undo_point_changed, now.name))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // Speicher voll, Datenbank
                Log.w("QuickPoint", "Punkt nicht entfernt", e)
                onMessage(context.getString(R.string.lib_change_failed))
            }
        }
    }

    private companion object {
        const val KEY_SPOT = "quickPoint.spot"
        const val KEY_TIME = "quickPoint.time"
    }
}

/** Gerade gesetzter Schnellpunkt, so wie er gespeichert wurde. */
class QuickPoint(val saved: PointEntity, override val message: String) : Undoable {
    val id get() = saved.id
}

/** Merkt sich den Schnellpunkt, den „Rückgängig“ noch entfernen kann; übersteht mit [KeptMessages] das Drehen. */
class QuickUndo {
    var last by mutableStateOf<QuickPoint?>(null)
}

/** Stelle und Zeitpunkt eines Schnellpunkts, der noch nicht gespeichert ist. */
data class UnsavedQuickPoint(val lat: Double, val lon: Double, val atMillis: Long)
