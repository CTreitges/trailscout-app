package de.ctreitges.locuscraft.help

import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import de.ctreitges.locuscraft.guide.Announcer
import de.ctreitges.locuscraft.guide.VoiceStatus
import de.ctreitges.locuscraft.navigation.Announcement

/** Welche Hilfeseite offen ist. Von einem „?“ geöffnet, führt Zurück dorthin; aus der Übersicht geöffnet, zur Übersicht. */
class HelpController(val reader: HelpReader) {
    var isOpen by mutableStateOf(false)
        private set

    /** Offene Seite; null = Übersicht. */
    var topic by mutableStateOf<HelpTopic?>(null)
        private set
    private var fromOverview = false

    fun openOverview() {
        fromOverview = true
        topic = null
        isOpen = true
    }

    /** „?“ an der Stelle [place]: gleich die passende Seite. */
    fun open(place: HelpPlace) {
        fromOverview = false
        topic = place.topic
        isOpen = true
    }

    fun choose(topic: HelpTopic) {
        this.topic = topic
    }

    /** Ganz schließen, gleich auf welcher Seite. */
    fun close() {
        reader.stop()
        isOpen = false
        topic = null
    }

    fun back() {
        reader.stop()
        if (topic == null || !fromOverview) isOpen = false
        topic = null
    }

    /** Offene Seite übersteht Drehen und Prozessende; das Vorlesen endet dabei. */
    fun saveState(out: Bundle) {
        out.putBoolean(KEY_OPEN, isOpen)
        out.putBoolean(KEY_OVERVIEW, fromOverview)
        topic?.let { out.putString(KEY_TOPIC, it.name) }
    }

    fun restoreState(saved: Bundle?) {
        if (saved == null) return
        isOpen = saved.getBoolean(KEY_OPEN)
        fromOverview = saved.getBoolean(KEY_OVERVIEW)
        topic = saved.getString(KEY_TOPIC)?.let { name -> HelpTopic.entries.find { it.name == name } }
    }

    private companion object {
        const val KEY_OPEN = "help.open"
        const val KEY_TOPIC = "help.topic"
        const val KEY_OVERVIEW = "help.overview"
    }
}

/**
 * Liest eine Hilfeseite vor. [create] baut je Seite eine Stimme (App: [de.ctreitges.locuscraft.guide.Speaker]) und
 * bekommt Rückrufe für ihren Zustand und das Ende des Textes. Die Stimme wird danach sofort freigegeben, ebenso wenn die
 * App verlassen wird ([lifecycle]): Sonst spräche sie in ein Telefonat.
 */
class HelpReader(lifecycle: Lifecycle, private val create: (onStatus: (VoiceStatus) -> Unit, onIdle: () -> Unit) -> Announcer) {
    enum class State { IDLE, STARTING, READING, MISSING }

    var state by mutableStateOf(State.IDLE)
        private set
    private var voice: Announcer? = null

    /** Meldungen einer schon freigegebenen Stimme zählen nicht mehr (wie in `VoiceTestController`). */
    private var generation = 0

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) = stop()
        })
    }

    fun read(text: String) {
        stop()
        val mine = generation
        state = State.STARTING
        // Ohne Sprach-Engine meldet Android MISSING schon, während create läuft.
        val speaker = create(
            { status ->
                if (mine == generation) {
                    state = when (status) {
                        VoiceStatus.STARTING -> State.STARTING
                        VoiceStatus.READY -> State.READING
                        VoiceStatus.MISSING -> State.MISSING
                    }
                }
            },
            { if (mine == generation) stop() },
        )
        voice = speaker
        speaker.say(listOf(Announcement(Announcement.Kind.START, text)))
    }

    fun stop() {
        generation++
        voice?.shutdown()
        voice = null
        state = State.IDLE
    }
}
