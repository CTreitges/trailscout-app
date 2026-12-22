package de.ctreitges.locuscraft.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.ctreitges.locuscraft.guide.Announcer
import de.ctreitges.locuscraft.guide.VoiceStatus
import de.ctreitges.locuscraft.navigation.Announcement

/**
 * Test-Ansage in den Einstellungen: eine eigene Stimme (wie in der Navigation), solange die Einstellungen offen sind.
 * [create] baut die Stimme und meldet ihren Zustand über den mitgegebenen Rückruf (App: [de.ctreitges.locuscraft.guide.Speaker]).
 */
class VoiceTestController(private val create: (onStatus: (VoiceStatus) -> Unit) -> Announcer) {
    /** Zustand der Test-Stimme; null = noch nicht getestet. */
    var status by mutableStateOf<VoiceStatus?>(null)
        private set
    private var voice: Announcer? = null

    /** Zählt die gebauten Stimmen: Meldungen einer schon freigegebenen Stimme zählen nicht mehr. */
    private var generation = 0

    /**
     * Spricht [text]. Nach „keine deutsche Stimme“ wird eine neue Stimme versucht (vielleicht inzwischen geladen).
     * Der Zustand kann schon während [create] kommen (Android ohne Sprach-Engine meldet im Konstruktor) — darum
     * vergleicht der Rückruf eine Nummer statt der noch nicht zugewiesenen Stimme (Review PR #30).
     */
    fun test(text: String) {
        if (status == VoiceStatus.MISSING) stop()
        val speaker = voice ?: run {
            val mine = ++generation
            status = VoiceStatus.STARTING
            create { s -> if (mine == generation) status = s }.also { voice = it }
        }
        speaker.say(listOf(Announcement(Announcement.Kind.START, text)))
    }

    /** Stimme freigeben (Einstellungen zu, Activity endet). */
    fun stop() {
        generation++
        voice?.shutdown()
        voice = null
        status = null
    }
}
