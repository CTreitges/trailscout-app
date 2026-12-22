package de.ctreitges.locuscraft.guide

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.ctreitges.locuscraft.navigation.GuidanceTarget

/**
 * „Laufende Navigation ersetzen?“: Ein neues Ziel beendet die laufende Führung erst nach einem Ja. Bis dahin und bei
 * Nein führt die alte weiter. Nach „Ziel erreicht“ läuft nichts mehr, dann startet das neue sofort.
 */
class NavigationReplace(private val running: () -> Boolean, private val begin: (GuidanceTarget) -> Unit) {
    /** Ziel, das auf die Antwort wartet; nicht null = Rückfrage zeigen. */
    var asking by mutableStateOf<GuidanceTarget?>(null)
        private set

    fun start(target: GuidanceTarget) {
        if (running()) asking = target else begin(target)
    }

    fun confirm() {
        val target = asking ?: return
        asking = null
        begin(target)
    }

    fun keep() {
        asking = null
    }
}
