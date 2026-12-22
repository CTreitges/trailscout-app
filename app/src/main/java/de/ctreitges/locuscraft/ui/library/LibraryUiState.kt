package de.ctreitges.locuscraft.ui.library

import android.os.Bundle
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Was in der Bibliothek gerade offen ist. Liegt außerhalb des Bildschirms, damit nach „Auf der Karte zeigen“, dem
 * Bearbeiten oder Drehen dieselben Ordner zugeklappt sind und die Liste an derselben Stelle steht.
 */
class LibraryUiState {
    /** Zugeklappte Ordner; [NO_FOLDER] = „Ohne Ordner“. */
    var collapsed by mutableStateOf(emptySet<Long>())
        private set

    /** Track, dessen Seite offen ist (null = Liste). */
    var openTrack by mutableStateOf<Long?>(null)

    /**
     * Die Meldung der Bibliothek steht gerade da. Das meldet nur die Meldungsleiste selbst, solange sie gezeichnet wird:
     * Eine Seite, die sie nicht zeigt, zählt damit immer als „verdeckt“.
     */
    var messageShown by mutableStateOf(false)
        internal set

    var list by mutableStateOf(LazyListState())
        private set

    fun toggleFolder(id: Long) {
        collapsed = if (id in collapsed) collapsed - id else collapsed + id
    }

    fun save(out: Bundle) {
        out.putLongArray(KEY_COLLAPSED, collapsed.toLongArray())
        openTrack?.let { out.putLong(KEY_OPEN_TRACK, it) }
        out.putInt(KEY_ROW, list.firstVisibleItemIndex)
        out.putInt(KEY_OFFSET, list.firstVisibleItemScrollOffset)
    }

    fun restore(state: Bundle) {
        collapsed = state.getLongArray(KEY_COLLAPSED)?.toSet().orEmpty()
        openTrack = if (state.containsKey(KEY_OPEN_TRACK)) state.getLong(KEY_OPEN_TRACK) else null
        list = LazyListState(state.getInt(KEY_ROW), state.getInt(KEY_OFFSET))
    }

    companion object {
        const val NO_FOLDER = -1L
        private const val KEY_COLLAPSED = "library.collapsed"
        private const val KEY_OPEN_TRACK = "library.openTrack"
        private const val KEY_ROW = "library.row"
        private const val KEY_OFFSET = "library.offset"
    }
}
