package de.ctreitges.locuscraft.ui

import androidx.compose.runtime.Composable

/**
 * Schließt die Meldung der Bibliothek an die gemeinsame Regel [MessageTouch] an. [covered]: Ein Bildschirm außerhalb der
 * Bibliothek liegt darüber (Kompass, Hilfe …); was in ihr selbst davor liegt, weiß [LibraryController.messageStands].
 * [place] gehört mit [messagePlace] an den [LibraryScreen], sonst bleiben die Knöpfe gesperrt.
 */
@Composable
internal fun LibraryMessageTouch(
    library: LibraryController,
    messages: MapMessages,
    recent: RecentMessage?,
    place: MessagePlace,
    covered: Boolean,
) {
    MessageTouch(recent, place, uncovered = !covered && library.messageStands) {
        messages.leave(it)
        library.forgetUndo(it)
    }
}

/** „Schließen“ an der Meldung der Bibliothek und der Suche ([FindFrame]); wirkt erst, wenn [MessageTouch] die Knöpfe freigegeben hat. */
internal fun closeLibraryMessage(library: LibraryController, messages: MapMessages, recent: RecentMessage?) {
    if (recent?.takesTap() != true) return
    val done = recent.undo ?: return messages.closeEvent(recent.source)
    messages.leave(done)
    library.forgetUndo(done)
}
