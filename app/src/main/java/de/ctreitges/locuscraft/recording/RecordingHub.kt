package de.ctreitges.locuscraft.recording

import de.ctreitges.locuscraft.library.TrackDao
import de.ctreitges.locuscraft.library.TrackEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Was der Dienst neben der Datenbank meldet: [problem] und die zuletzt überbrückte Lücke [gap]. Steht die Aufzeichnung,
 * dazu der Merker [mark], damit die Uhr dort stehen bleibt, wo es später weitergeht ([RecordingRules.standsSince]).
 */
data class RecordingStatus(val problem: RecordingProblem? = null, val gap: RecordingGap? = null, val mark: AliveMark? = null)

/**
 * Verbindung zwischen Aufzeichnungsdienst und Bildschirm im selben Prozess (wie NavigationHub). Track, Punkte und
 * Zustand stehen in der Datenbank; hier steht nur, was dort nicht hineinpasst — vor allem Fehler beim Schreiben.
 */
object RecordingHub {
    private val mutableStatus = MutableStateFlow(RecordingStatus())
    val status: StateFlow<RecordingStatus> = mutableStatus.asStateFlow()

    /** Der Dienst zeichnet auf oder zeigt die Pause an; dann gilt nur, was er selbst meldet. */
    @Volatile
    internal var serviceActive = false

    /** Die App konnte den Dienst nicht anstoßen. Nur wenn er wirklich nicht läuft, steht die Aufzeichnung (TF-RIDE). */
    internal fun resumeFailed(mark: AliveMark? = null) {
        if (!serviceActive) publish(RecordingStatus(RecordingProblem.INTERRUPTED, mark = mark))
    }

    internal fun publish(status: RecordingStatus) {
        mutableStatus.value = status
    }

    /** Neuer Versuch über „Aufzeichnen“: die Meldung zum gescheiterten Start wegnehmen. */
    fun clear() = publish(RecordingStatus())
}

/**
 * Ohne genauen Standort kann der Dienst nicht aufzeichnen: [RecordingRules.withoutForeground] anwenden und speichern.
 * Liefert den neuen Stand der laufenden Aufzeichnung oder null, wenn es keine gibt.
 */
internal suspend fun TrackDao.applyWithoutForeground(action: String, nowMillis: Long, mark: AliveMark? = null): TrackEntity? {
    val active = activeTrack() ?: return null
    val updated = RecordingRules.withoutForeground(action, active, lastPoint(active.id)?.timeMillis, nowMillis, mark)
    if (updated != active) updateTrack(updated)
    return updated
}
