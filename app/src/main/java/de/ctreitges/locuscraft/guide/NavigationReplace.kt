package de.ctreitges.locuscraft.guide

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.ctreitges.locuscraft.navigation.GuidanceTarget

/**
 * „Laufende Navigation ersetzen?“: Ein neues Ziel beendet die laufende Führung erst nach einem Ja. Bis dahin und bei
 * Nein führt die alte weiter. Nach „Ziel erreicht“ läuft nichts mehr, dann startet das neue sofort.
 */
class NavigationReplace(
    private val running: () -> Boolean,
    /** Offene Rückfrage; in der App liegt sie im ViewModel und übersteht so das Drehen. */
    private val question: Question = Question(),
    private val begin: (GuidanceTarget) -> Unit,
) {
    class Question {
        internal var target by mutableStateOf<GuidanceTarget?>(null)
    }

    /** Ziel, das auf die Antwort wartet; nicht null = Rückfrage zeigen. */
    val asking: GuidanceTarget? get() = question.target

    fun start(target: GuidanceTarget) {
        if (running()) question.target = target else begin(target)
    }

    fun confirm() {
        val target = asking ?: return
        question.target = null
        begin(target)
    }

    fun keep() {
        question.target = null
    }
}
