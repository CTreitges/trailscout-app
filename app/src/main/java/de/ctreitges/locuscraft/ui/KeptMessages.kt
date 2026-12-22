package de.ctreitges.locuscraft.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import de.ctreitges.locuscraft.ui.library.UndoDelete

/**
 * Meldungen der Karte samt „Rückgängig“ und Geschlossenem. Sie überstehen das Drehen und den Wechsel der Kartenart, aber
 * nicht das Ende der App: Danach wären sie veraltet. Darum im Speicher und nicht im Bundle.
 */
class KeptMessages(app: Application) : AndroidViewModel(app) {
    // Texte aus der App, nicht aus der Activity: Die alte Activity darf nach dem Drehen weg.
    val messages = MapMessages(app.resources, UndoDelete.app)
    val quickUndo = QuickUndo()
    val startNotes = StartNotes()

    companion object {
        fun of(activity: ComponentActivity): KeptMessages = ViewModelProvider(activity)[KeptMessages::class.java]
    }
}
