package de.ctreitges.locuscraft.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import de.ctreitges.locuscraft.guide.NavigationHub
import de.ctreitges.locuscraft.ui.library.UndoDelete
import kotlinx.coroutines.launch

/**
 * Meldungen der Karte samt „Rückgängig“ und Geschlossenem. Sie überstehen das Drehen und den Wechsel der Kartenart, aber
 * nicht das Ende der App: Danach wären sie veraltet. Darum im Speicher und nicht im Bundle.
 */
class KeptMessages(app: Application) : AndroidViewModel(app) {
    // Texte aus der App, nicht aus der Activity: Die alte Activity darf nach dem Drehen weg.
    val messages = MapMessages(app.resources, UndoDelete.app)
    val quickUndo = QuickUndo()
    val startNotes = StartNotes()

    init {
        // Hier und nicht im Bildschirm: Die Navigation endet auch aus der Benachrichtigung, während die Karte nicht zu sehen ist.
        viewModelScope.launch { messages.followGuidance(NavigationHub.state) }
    }

    companion object {
        fun of(activity: ComponentActivity): KeptMessages = ViewModelProvider(activity)[KeptMessages::class.java]
    }
}
