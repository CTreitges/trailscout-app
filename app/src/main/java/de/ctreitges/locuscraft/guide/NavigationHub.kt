package de.ctreitges.locuscraft.guide

import de.ctreitges.locuscraft.navigation.GuidanceTarget
import de.ctreitges.locuscraft.navigation.GuidanceView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Was die Navigationsanzeige zeigt: Sicht der Sitzung, [noGps] = seit einer Weile kein Fix, [voice] = Stand der
 * Sprachausgabe (Hinweis, falls keine deutsche Stimme da ist).
 */
data class NavState(val view: GuidanceView, val noGps: Boolean = false, val voice: VoiceStatus = VoiceStatus.STARTING)

enum class VoiceStatus { STARTING, READY, MISSING }

/**
 * Verbindung zwischen Navigationsdienst und Bildschirm im selben Prozess: die App legt das Ziel ab und startet den
 * Dienst, der Dienst schreibt den Stand, der Bildschirm liest mit. Endet der Prozess, endet die Navigation (sie wird
 * nicht wiederhergestellt — anders als die Aufzeichnung gehen dabei keine Daten verloren).
 */
object NavigationHub {
    private val mutableState = MutableStateFlow<NavState?>(null)
    val state: StateFlow<NavState?> = mutableState.asStateFlow()

    /** Vom Bildschirm gesetzt, vom Dienst beim Start abgeholt. */
    @Volatile
    var pending: GuidanceTarget? = null

    internal fun publish(state: NavState?) {
        mutableState.value = state
    }

    /** „Ziel erreicht“ bzw. „Ende des Tracks“ quittiert: Anzeige schließen. */
    fun dismiss() {
        if (mutableState.value?.view?.finished == true) mutableState.value = null
    }
}
