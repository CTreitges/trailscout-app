package de.ctreitges.locuscraft.ui.library

import android.os.Bundle
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.Library
import de.ctreitges.locuscraft.library.LibraryDao
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.components.TsConfirmDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Zeigt einen Punkt oder Track auf der Karte. Nichts wird still eingeblendet: Was der Nutzer nicht selbst angetippt hat
 * (den Ordner mit allem darin), nennt vorher eine Rückfrage ([question]).
 */
class ShowOnMap(
    private val scope: CoroutineScope,
    private val lib: LibraryDao,
    /** Diesen Punkt auf der Karte zeigen. */
    private val onGo: (pointId: Long, spot: GeoPoint) -> Unit,
    /** Einblenden ohne Rückfrage ist gescheitert. */
    private val onFailed: () -> Unit,
) {
    /** Offene Rückfrage. [folder] = null: Nur der Eintrag selbst ist ausgeblendet. [goTo] = null: danach nicht zur Karte. */
    class Question(
        val id: Long,
        val isTrack: Boolean,
        val name: String,
        val folder: String?,
        /** Was mit dem Ordner außerdem erscheint; einzeln Ausgeblendetes zählt nicht. */
        val otherTracks: Int,
        val otherPoints: Int,
        val goTo: GeoPoint?,
        /** Letzter Versuch gescheitert (Speicher voll). */
        val failed: Boolean = false,
    )

    private class Item(val id: Long, val isTrack: Boolean, val name: String, val visible: Boolean, val folder: FolderEntity?, val spot: GeoPoint?)

    var question by mutableStateOf<Question?>(null)
        private set

    /** „Auf der Karte zeigen“ am Punkt: sofort hin, wenn er zu sehen ist, sonst erst fragen. */
    fun goToPoint(id: Long) = attempt {
        val item = point(id) ?: return@attempt
        if (Library.shownOnMap(item.visible, item.folder)) item.spot?.let { onGo(id, it) } else question = ask(item, go = true)
    }

    /** Durchgestrichenes Auge angetippt: Den Eintrag selbst sofort einblenden, seinen Ordner nur nach Rückfrage. */
    fun showPoint(id: Long) = attempt { point(id)?.let { reveal(it) } }

    fun showTrack(id: Long) = attempt { track(id)?.let { reveal(it) } }

    private suspend fun reveal(item: Item) {
        if (item.folder?.visible == false) question = ask(item, go = false) else write(item.id, item.isTrack)
    }

    fun confirm() {
        val asked = question ?: return
        scope.launch {
            try {
                write(asked.id, asked.isTrack)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // Speicher voll, Datenbank: Die Rückfrage bleibt und sagt es, eine Meldung läge unter dem Formular
                Log.w(TAG, "Nicht eingeblendet", e)
                if (question === asked) question = asked.run { Question(id, isTrack, name, folder, otherTracks, otherPoints, goTo, failed = true) }
                return@launch
            }
            if (question !== asked) return@launch // zweiter Tipp
            question = null
            asked.goTo?.let { onGo(asked.id, it) }
        }
    }

    fun dismiss() {
        question = null
    }

    fun saveState(out: Bundle) {
        val asked = question ?: return
        out.putLong(KEY_ID, asked.id)
        out.putBoolean(KEY_TRACK, asked.isTrack)
        out.putBoolean(KEY_GO, asked.goTo != null)
    }

    /** Nach dem Drehen dieselbe Frage noch einmal; stimmt sie nicht mehr, geschieht nichts. */
    fun restoreState(state: Bundle) {
        if (!state.containsKey(KEY_ID)) return
        val id = state.getLong(KEY_ID)
        attempt {
            val item = (if (state.getBoolean(KEY_TRACK)) track(id) else point(id)) ?: return@attempt
            if (!Library.shownOnMap(item.visible, item.folder)) question = ask(item, go = state.getBoolean(KEY_GO))
        }
    }

    private suspend fun write(id: Long, isTrack: Boolean) = if (isTrack) lib.showTrack(id) else lib.showPoint(id)

    private suspend fun point(id: Long) = lib.point(id)?.let { p ->
        Item(p.id, isTrack = false, p.name, p.visible, p.folderId?.let { lib.folder(it) }, GeoPoint(p.lat, p.lon))
    }

    private suspend fun track(id: Long) = lib.track(id)?.let { t ->
        Item(t.id, isTrack = true, t.name, t.visible, t.folderId?.let { lib.folder(it) }, spot = null)
    }

    private suspend fun ask(item: Item, go: Boolean): Question {
        val hidden = item.folder?.takeIf { !it.visible }
        return Question(
            item.id, item.isTrack, item.name, hidden?.name,
            otherTracks = hidden?.let { f -> lib.savedTracksIn(f.id).count { it.visible && !(item.isTrack && it.id == item.id) } } ?: 0,
            otherPoints = hidden?.let { f -> lib.pointsIn(f.id).count { it.visible && (item.isTrack || it.id != item.id) } } ?: 0,
            goTo = item.spot.takeIf { go },
        )
    }

    private fun attempt(block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // Speicher voll, Datenbank
                Log.w(TAG, "Nicht gezeigt", e)
                onFailed()
            }
        }
    }

    private companion object {
        const val TAG = "TrailScoutLibrary"
        const val KEY_ID = "library.show.id"
        const val KEY_TRACK = "library.show.track"
        const val KEY_GO = "library.show.go"
    }
}

/** Nur was es gibt: keine „Tracks: 0“. */
@Composable
private fun othersText(tracks: Int, points: Int): String = when {
    tracks == 0 -> stringResource(R.string.fixes5_only_points, points)
    points == 0 -> stringResource(R.string.fixes5_only_tracks, tracks)
    else -> stringResource(R.string.library_counts, tracks, points)
}

/** „Einblenden?“ mit dem, was dadurch sichtbar wird; Abbrechen, Zurück und Tippen daneben ändern nichts. */
@Composable
internal fun ShowOnMapDialog(show: ShowOnMap) {
    val asked = show.question ?: return
    val text = when {
        asked.folder == null -> stringResource(R.string.vis_ask_item, asked.name)
        asked.otherTracks + asked.otherPoints == 0 -> stringResource(R.string.vis_ask_folder_alone, asked.folder, asked.name)
        else -> stringResource(
            R.string.vis_ask_folder, asked.folder, asked.name, othersText(asked.otherTracks, asked.otherPoints),
        )
    }
    TsConfirmDialog(
        title = stringResource(R.string.vis_ask_title),
        text = if (asked.failed) stringResource(R.string.lib_change_failed) + "\n\n" + text else text,
        confirmLabel = stringResource(R.string.show_folder),
        onConfirm = show::confirm,
        onDismiss = show::dismiss,
    )
}
