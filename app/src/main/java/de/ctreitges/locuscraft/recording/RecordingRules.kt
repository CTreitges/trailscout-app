package de.ctreitges.locuscraft.recording

import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.Library
import de.ctreitges.locuscraft.library.TrackActivity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.library.TrackState

/** Eingaben im Speichern-Bildschirm. */
data class SaveForm(val name: String, val description: String, val activity: TrackActivity, val folder: String)

/** Was der Dienst nach einem Neustart (Prozessende, START_STICKY) mit der gespeicherten Aufzeichnung tut. */
enum class RestartAction { RESUME_RECORDING, SHOW_PAUSED, STOP_SERVICE }

/** Was der Dienst zum Weiterschreiben im Speicher braucht; kommt nach einem Prozessende aus der Datenbank. */
data class RecorderState(val trackId: Long, val profile: RecordingProfile, val segment: Int, val last: Sample?)

/** Was der Knopf neben einem Problem tut. */
enum class ProblemAction { ALLOW_LOCATION, LOCATION_SETTINGS, STORAGE_SETTINGS, RESUME }

/**
 * Warum die Aufzeichnung steht, lückenhaft wird oder ein Tippen nichts bewirkt hat; [action] = Abhilfe als Knopf.
 * Texte: RecordingTexts. Karte und Benachrichtigung zeigen denselben Wert.
 */
enum class RecordingProblem(val action: ProblemAction?) {
    PERMISSION_MISSING(ProblemAction.ALLOW_LOCATION),
    INTERRUPTED(ProblemAction.RESUME),

    /** Fortsetzen scheiterte an der Datenbank: Dort steht noch „läuft“, es zeichnet aber niemand auf. */
    STANDS(ProblemAction.RESUME),
    START_FAILED(ProblemAction.STORAGE_SETTINGS),
    COMMAND_FAILED(ProblemAction.STORAGE_SETTINGS),
    STORAGE_FULL(ProblemAction.STORAGE_SETTINGS),
    WRITE_FAILED(null),
    LOCATION_OFF(ProblemAction.LOCATION_SETTINGS),
    NO_GPS(null),
    STORAGE_LOW(ProblemAction.STORAGE_SETTINGS),
}

/** Zeit ohne Aufzeichnung, vom Abbruch bis sie von selbst weiterläuft. */
data class RecordingGap(val fromMillis: Long, val toMillis: Long)

/** Ergebnis von [RecordingRules.reopen]: neuer Stand und die zu meldende Lücke (null = keine). */
data class Reopened(val track: TrackEntity, val gap: RecordingGap?)

/** Was der Dienst gerade über Speicher und GPS weiß; [problem] nennt das Wichtigste davon. */
data class RecordingHealth(
    val command: RecordingProblem? = null,
    val write: RecordingProblem? = null,
    val locationOff: Boolean = false,
    val noGps: Boolean = false,
    val storageLow: Boolean = false,
) {
    /** Was gerade Punkte kostet, geht dem gescheiterten Tippen vor: Das verschwindet erst mit dem nächsten Befehl. */
    val problem: RecordingProblem?
        get() = write ?: when {
            locationOff -> RecordingProblem.LOCATION_OFF
            noGps -> RecordingProblem.NO_GPS
            command != null -> command
            storageLow -> RecordingProblem.STORAGE_LOW
            else -> null
        }
}

/**
 * Zustandswechsel der Aufzeichnung als reine Funktionen auf [TrackEntity]. Der Dienst schreibt das Ergebnis jedes
 * Wechsels sofort in die Datenbank — so steht dort immer der aktuelle Stand, auch wenn der Prozess endet.
 */
object RecordingRules {
    fun start(nowMillis: Long, profile: RecordingProfile, name: String): TrackEntity = TrackEntity(
        name = name,
        startedAtMillis = nowMillis,
        activity = profile.activity,
        state = TrackState.RECORDING,
        resumedAtMillis = nowMillis,
    )

    fun pause(track: TrackEntity, nowMillis: Long): TrackEntity {
        if (track.state != TrackState.RECORDING) return track
        return track.copy(state = TrackState.PAUSED, activeMillis = activeMillis(track, nowMillis), resumedAtMillis = null)
    }

    /** Weiter nach Pause oder nach „Stopp“ (aus dem Speichern-Bildschirm zurück); der nächste Punkt beginnt einen neuen Abschnitt. */
    fun resume(track: TrackEntity, nowMillis: Long): TrackEntity {
        if (track.state != TrackState.PAUSED && track.state != TrackState.STOPPED) return track
        return track.copy(state = TrackState.RECORDING, resumedAtMillis = nowMillis, endedAtMillis = null)
    }

    fun stop(track: TrackEntity, nowMillis: Long): TrackEntity {
        if (track.state != TrackState.RECORDING && track.state != TrackState.PAUSED) return track
        return track.copy(
            state = TrackState.STOPPED,
            activeMillis = activeMillis(track, nowMillis),
            resumedAtMillis = null,
            endedAtMillis = nowMillis,
        )
    }

    /** Bewegungszeit ohne Pausen; läuft die Aufzeichnung, zählt der laufende Abschnitt bis [nowMillis] mit. */
    fun activeMillis(track: TrackEntity, nowMillis: Long): Long {
        val running = track.resumedAtMillis?.let { (nowMillis - it).coerceAtLeast(0) } ?: 0
        return track.activeMillis + running
    }

    fun restartAction(track: TrackEntity?): RestartAction = when (track?.state) {
        TrackState.RECORDING -> RestartAction.RESUME_RECORDING
        TrackState.PAUSED -> RestartAction.SHOW_PAUSED
        TrackState.STOPPED, TrackState.SAVED, null -> RestartAction.STOP_SERVICE
    }

    /**
     * Zwangspause: Die Aufzeichnung steht seit [sinceMillis], ohne dass der Nutzer es wollte. Gemerkt wird sie ohne
     * eigenes Feld: [TrackState.PAUSED] mit gesetztem [TrackEntity.endedAtMillis] (bei einer eigenen Pause ist es leer).
     */
    private fun interrupt(track: TrackEntity, sinceMillis: Long): TrackEntity =
        if (track.state == TrackState.RECORDING) pause(track, sinceMillis).copy(endedAtMillis = sinceMillis) else track

    /** Seit wann die Aufzeichnung unfreiwillig steht; null = läuft, eigene Pause oder beendet. */
    fun interruptedSince(track: TrackEntity): Long? = track.endedAtMillis.takeIf { track.state == TrackState.PAUSED }

    /**
     * Bis hierhin lief die Aufzeichnung sicher: letzter Punkt, letztes Start/Weiter oder Merker des Dienstes [mark],
     * was später war. Ohne gültigen Merker zählt eine Rast vor einem Absturz nicht mit.
     */
    private fun lastActiveMillis(track: TrackEntity, lastPointMillis: Long?, nowMillis: Long, mark: AliveMark?): Long =
        maxOf(lastPointMillis ?: 0, track.resumedAtMillis ?: track.startedAtMillis, mark?.within(track, nowMillis) ?: 0)
            .coerceAtMost(nowMillis)

    /**
     * Die Datenbank sagt „läuft“, aber der Dienst [service] meldet, dass niemand aufzeichnet: seit wann die Uhr steht.
     * null = die Aufzeichnung läuft wirklich oder ist pausiert.
     */
    fun standsSince(
        track: TrackEntity, service: RecordingProblem?, lastPointMillis: Long?, nowMillis: Long, mark: AliveMark? = null,
    ): Long? {
        val stands = service == RecordingProblem.STANDS || service == RecordingProblem.INTERRUPTED
        return if (stands && track.state == TrackState.RECORDING) lastActiveMillis(track, lastPointMillis, nowMillis, mark) else null
    }

    /**
     * Pause oder Stopp ([action]). Zeichnet der Dienst nicht selbst auf ([recordingHere] false: Prozessende, Fortsetzen
     * gescheitert), endet die Bewegungszeit beim Abbruch ([lastActiveMillis]) statt jetzt.
     */
    fun end(
        action: String, track: TrackEntity, recordingHere: Boolean, lastPointMillis: Long?, nowMillis: Long, mark: AliveMark? = null,
    ): TrackEntity = when {
        !recordingHere -> withoutForeground(action, track, lastPointMillis, nowMillis, mark)
        action == RecordingService.ACTION_STOP -> stop(track, nowMillis)
        else -> pause(track, nowMillis)
    }

    /** Kürzere Lücken meldet die App nicht (Ziel M1: „keine Lücke über 60 s“). */
    const val MIN_GAP_MS = 60_000L

    /**
     * Öffnen der App oder Neustart des Dienstes nach einem Prozessende: Eine unterbrochene Aufzeichnung läuft von
     * selbst weiter, die Zeit seit dem Abbruch zählt nicht als Bewegungszeit, danach beginnt ein neuer Abschnitt
     * ([restore]). Eine eigene Pause bleibt Pause. Nicht für einen Dienst, der gerade aufzeichnet.
     */
    fun reopen(track: TrackEntity, lastPointMillis: Long?, nowMillis: Long, mark: AliveMark? = null): Reopened {
        val since = when (track.state) {
            TrackState.RECORDING -> lastActiveMillis(track, lastPointMillis, nowMillis, mark)
            else -> interruptedSince(track) ?: return Reopened(track, null)
        }
        val gap = RecordingGap(since, nowMillis).takeIf { nowMillis - since >= MIN_GAP_MS }
        if (track.state == TrackState.RECORDING && gap == null) return Reopened(track, null)
        return Reopened(resume(interrupt(track, since), nowMillis), gap)
    }

    /**
     * Das eine Problem, das Karte und Aufzeichnungsfeld zeigen. [service] = Meldung des Dienstes ([RecordingHealth]),
     * [precise] = genauer Standort erlaubt, [locationOn] = Standort am Handy eingeschaltet. Die Ursache geht vor:
     * Ohne Erlaubnis hilft weder „Fortsetzen“ noch der Standort-Schalter.
     */
    fun problem(track: TrackEntity?, service: RecordingProblem?, precise: Boolean, locationOn: Boolean): RecordingProblem? = when {
        // Ohne Aufzeichnung gilt nur noch, warum „Aufzeichnen“ nicht ging; Meldungen zur gespeicherten sind vorbei.
        track == null -> service.takeIf { it == RecordingProblem.START_FAILED || it == RecordingProblem.PERMISSION_MISSING }
        track.state != TrackState.RECORDING && track.state != TrackState.PAUSED -> null
        !precise -> RecordingProblem.PERMISSION_MISSING
        interruptedSince(track) != null -> service ?: RecordingProblem.INTERRUPTED
        track.state == TrackState.RECORDING && !locationOn && service !in BEFORE_LOCATION_OFF -> RecordingProblem.LOCATION_OFF
        else -> service
    }

    /** Hier hilft das Einschalten des Standorts allein nicht. */
    private val BEFORE_LOCATION_OFF = setOf(
        RecordingProblem.STANDS, RecordingProblem.INTERRUPTED, RecordingProblem.STORAGE_FULL, RecordingProblem.WRITE_FAILED,
    )

    /** Darunter warnt die App beim Aufzeichnen; ein Punkt braucht unter 100 Byte, der Rest ist Puffer für Fotos und Karten. */
    const val LOW_STORAGE_BYTES = 200_000_000L
    private const val FULL_STORAGE_BYTES = 10_000_000L

    /** Voller Speicher (SQLite meldet „disk is full“, oder es ist kaum noch etwas frei) oder ein anderer Schreibfehler. */
    fun writeProblem(error: Throwable, freeBytes: Long): RecordingProblem {
        val full = generateSequence(error) { it.cause }.take(MAX_CAUSES).any { it.message.orEmpty().contains("is full") }
        return if (full || freeBytes < FULL_STORAGE_BYTES) RecordingProblem.STORAGE_FULL else RecordingProblem.WRITE_FAILED
    }

    private const val MAX_CAUSES = 10

    /** GPS-Zeit eines Punkts und Systemuhr beim Weiter-Tippen können etwas auseinanderliegen. */
    const val CLOCK_TOLERANCE_MS = 5_000L

    /**
     * Stand zum Weiterschreiben, nur aus der Datenbank abgeleitet (gilt also auch nach jedem Prozessende):
     * Liegt der letzte Punkt vor dem Beginn des laufenden Abschnitts ([TrackEntity.resumedAtMillis]), war dazwischen
     * eine Pause → neuer Abschnitt, Filter ohne Bezug. Sonst (Prozessende mitten im Abschnitt) gleicher Abschnitt,
     * letzter Punkt als Bezug für den Profil-Filter.
     */
    fun restore(track: TrackEntity, lastPoint: TrackPointEntity?): RecorderState {
        val profile = RecordingProfile.of(track.activity)
        if (lastPoint == null) return RecorderState(track.id, profile, segment = 0, last = null)
        val resumedAt = track.resumedAtMillis
        val afterPause = resumedAt != null && lastPoint.timeMillis + CLOCK_TOLERANCE_MS < resumedAt
        if (afterPause) return RecorderState(track.id, profile, lastPoint.segment + 1, last = null)
        val last = Sample(lastPoint.lat, lastPoint.lon, lastPoint.timeMillis, accuracyM = null, altitudeM = lastPoint.altitudeM)
        return RecorderState(track.id, profile, lastPoint.segment, last)
    }

    /**
     * Ordner-Vorbelegung im Speichern-Bildschirm: Ordner der zuletzt gespeicherten eigenen Aufzeichnung [lastRecorded]
     * (auch „ohne Ordner“ = leer); gibt es keine, ist ihr Ordner ausgeblendet oder weg, dann [fallback] („Meine Tracks“).
     * Nie ein ausgeblendeter Ordner — der neue Track wäre unsichtbar und ginge etwa beim Löschen eines Import-Ordners
     * mit. Ist auch [fallback] ausgeblendet: ohne Ordner.
     */
    fun defaultFolder(folders: List<FolderEntity>, lastRecorded: TrackEntity?, fallback: String): String {
        val fallbackShown = if (Library.isHiddenFolder(fallback, folders)) "" else fallback
        val track = lastRecorded ?: return fallbackShown
        val folderId = track.folderId ?: return ""
        // Ordnerliste evtl. noch nicht geladen: kurz die Vorgabe, der Bildschirm zieht nach (rememberSaveable-Schlüssel).
        val folder = folders.firstOrNull { it.id == folderId } ?: return fallbackShown
        return if (folder.visible) folder.name else fallbackShown
    }

    /**
     * Der Dienst darf nicht in den Vordergrund (Standort-Erlaubnis fehlt, z. B. entzogen): was der Befehl [action]
     * dann trotzdem an der Aufzeichnung ändert. Stopp beendet (der Speichern-Bildschirm kommt), Pause pausiert, alles
     * andere unterbricht eine laufende Aufzeichnung: Sie läuft beim Öffnen von selbst weiter ([reopen]). Weiter nach
     * eigener Pause bleibt ohne Wirkung. Sie endet beim Abbruch ([lastActiveMillis]), damit die Zeit ohne Erlaubnis
     * nicht als Bewegungszeit zählt.
     */
    fun withoutForeground(action: String, track: TrackEntity, lastPointMillis: Long?, nowMillis: Long, mark: AliveMark? = null): TrackEntity {
        val endMillis = if (track.state == TrackState.RECORDING) lastActiveMillis(track, lastPointMillis, nowMillis, mark) else nowMillis
        return when (action) {
            RecordingService.ACTION_STOP -> stop(track, endMillis)
            RecordingService.ACTION_PAUSE -> pause(track, endMillis)
            else -> interrupt(track, endMillis)
        }
    }

    /** Ordnerfeld nach einem neuen Vorschlag [suggestion] (Listen laden nach): [current] bleibt, wenn [edited]. */
    fun folderAfterSuggestion(current: String, edited: Boolean, suggestion: String): String = if (edited) current else suggestion

    /** Vorbelegung: Name aus dem Start, Aktivität = Profil, Ordner = [defaultFolder]. */
    fun saveForm(track: TrackEntity, defaultFolder: String) = SaveForm(track.name, track.description, track.activity, defaultFolder)

    /** Leere Namen behalten den Startnamen, Leerzeichen am Rand fallen weg; [folderId] null = ohne Ordner. */
    fun save(track: TrackEntity, form: SaveForm, folderId: Long?): TrackEntity = track.copy(
        name = form.name.trim().ifEmpty { track.name },
        description = form.description.trim(),
        activity = form.activity,
        folderId = folderId,
        state = TrackState.SAVED,
    )

    fun point(state: RecorderState, sample: Sample): TrackPointEntity = TrackPointEntity(
        trackId = state.trackId,
        lat = sample.lat,
        lon = sample.lon,
        timeMillis = sample.timeMillis,
        altitudeM = sample.altitudeM,
        segment = state.segment,
    )
}
