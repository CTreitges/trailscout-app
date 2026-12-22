package de.ctreitges.locuscraft.guide

/**
 * Reihenfolge der Sprachausgabe ohne Android: Ansagen vor dem Start der Stimme warten (höchstens [MAX_WAITING], die
 * neuesten), und der Audio-Fokus wird erst abgegeben, wenn keine Ansage mehr aussteht (Review PR #23). Die
 * TTS meldet „fertig“ aus einem eigenen Thread, daher synchronisiert.
 */
class SpeechQueue {
    private val waiting = ArrayDeque<String>()
    private var ready = false
    private var outstanding = 0

    /** Text, der jetzt gesprochen werden soll; leer, solange die Stimme noch startet (dann wartet er). */
    @Synchronized
    fun offer(text: String): List<String> {
        if (ready) return listOf(text)
        waiting.addLast(text)
        while (waiting.size > MAX_WAITING) waiting.removeFirst()
        return emptyList()
    }

    /** Stimme ist bereit: die wartenden Ansagen in Reihenfolge. */
    @Synchronized
    fun becameReady(): List<String> {
        ready = true
        return waiting.toList().also { waiting.clear() }
    }

    /** Keine Stimme: Wartendes verwerfen (es steht schon im Log). */
    @Synchronized
    fun unavailable() {
        waiting.clear()
    }

    /** Eine Ansage ging an die TTS. */
    @Synchronized
    fun started() {
        outstanding++
    }

    /** Eine Ansage ist fertig (oder fehlgeschlagen); true = keine mehr offen, Audio-Fokus abgeben. */
    @Synchronized
    fun finished(): Boolean {
        outstanding = maxOf(0, outstanding - 1)
        return outstanding == 0
    }

    /** Alle Ansagen bei der TTS wurden abgebrochen; [finished] meldet danach „keine mehr offen“. */
    @Synchronized
    fun dropped() {
        outstanding = 0
    }

    companion object {
        const val MAX_WAITING = 5
    }
}
