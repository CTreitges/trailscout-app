package de.ctreitges.locuscraft.ui

import android.content.res.Resources
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.location.FixState
import de.ctreitges.locuscraft.location.LocationAccess
import de.ctreitges.locuscraft.points.ParkingBlock
import de.ctreitges.locuscraft.points.ParkingRules
import de.ctreitges.locuscraft.share.LocationFix
import de.ctreitges.locuscraft.share.LocationShare
import de.ctreitges.locuscraft.track.GeoPoint

/** Satz zu einem Start. [closed]: Der Nutzer hat ihn weggetippt; zu dieser Route kommt er nicht noch einmal. */
class StartNote(val text: String) {
    var closed = false
}

/**
 * Welcher Satz zu welchem Start gehört. Liegt in [KeptMessages] neben der Meldung selbst: Beide überstehen das Drehen und
 * den Wechsel der Kartenart, sonst gehörte der Satz danach zu keiner Route mehr.
 */
class StartNotes {
    /** Auch frühere Starts, zu denen „Rückgängig“ noch führen kann. */
    internal val byStart = mutableMapOf<GeoPoint, StartNote>()

    /** Satz zum Start der Route, die gerade gilt; null = dort ist nichts zu sagen. */
    internal var current by mutableStateOf<StartNote?>(null)
}

/**
 * Sagt, wenn eine Route an einer alten Position beginnt, mit deren Uhrzeit: Sonst sähe der Weg richtig aus und finge
 * woanders an. Der Hinweis gehört zu diesem Start und geht mit ihm ([settle]), nicht schon mit einem frischen Standort.
 */
class StartHint(
    private val resources: Resources,
    private val fix: () -> LocationFix?,
    /** Messzeit von [fix] in `elapsedRealtimeNanos`. */
    private val fixNanos: () -> Long?,
    /** Ist eine Position mit dieser Messzeit jetzt alt? Dieselbe Regel wie bei „In der Nähe“ ([WeatherSpot.isOld]). */
    private val isOld: (fixNanos: Long?) -> Boolean,
    private val notes: StartNotes,
    /** Zeigt den Hinweis; null räumt einen früheren weg, andere Meldungen bleiben ([MapMessages.sayStart]). */
    private val say: (StartNote?) -> Unit,
) {
    /** Satz, der gerade gilt; ändert er sich, prüft [SettleStartHint] neu. */
    val current: StartNote? get() = notes.current

    /** Hinweis zum Start [at] an der jetzigen Position; ist nichts zu sagen, geht ein früherer weg. */
    fun show(at: GeoPoint, text: String? = capture()()) {
        val note = text?.let(::StartNote)
        if (note == null) notes.byStart.remove(at) else notes.byStart[at] = note
        tell(note)
    }

    /**
     * Ein Plan behält seinen Start [at]: Gilt dazu schon ein Hinweis, steht er wieder da; sonst zählt der Standort nur,
     * wenn der Start dort liegt ([here]).
     */
    fun showForKept(at: GeoPoint, here: GeoPoint?) {
        val note = notes.byStart[at]
        if (note != null) tell(note) else if (at == here) show(at)
    }

    fun clear() = tell(null)

    private fun tell(note: StartNote?) {
        notes.current = note
        say(note?.takeUnless { it.closed })
    }

    /**
     * Die Route beginnt jetzt an [start] (null = keine Route): Gehört dazu ein anderer Satz als der letzte, kommt er wieder
     * oder geht weg. Vergessen wird er erst, wenn auch „Rückgängig“ ([canUndo]) nicht mehr zu seinem Start führt;
     * [waiting] ist der Start eines Plans, der hinter der Route wartet.
     */
    fun settle(start: GeoPoint?, waiting: GeoPoint?, canUndo: Boolean) {
        val note = start?.let(notes.byStart::get)
        if (note !== notes.current) tell(note)
        if (!canUndo) notes.byStart.keys.removeAll { it != start && it != waiting }
    }

    /**
     * Merkt sich die jetzige Position; der Aufruf des Ergebnisses sagt, was dann über sie zu melden ist, null = nichts. So
     * zählt ihr Alter nach einer Rückfrage, nicht davor. Immer nur ein Satz: „alt“ geht vor „ungenau“. Ungenau meldet
     * nur, wer [inexactToo] verlangt („Zum Auto“).
     */
    fun capture(inexactToo: Boolean = false): () -> String? {
        val fix = fix() ?: return { null }
        val nanos = fixNanos()
        return { text(fix, nanos, inexactToo) }
    }

    private fun text(fix: LocationFix, nanos: Long?, inexactToo: Boolean): String? = when {
        isOld(nanos) -> resources.getString(R.string.fix3_start_old, LocationShare.time(fix.timeMillis))
        inexactToo && isInexact(fix) ->
            resources.getString(R.string.fix3_start_inexact, LocationShare.accuracy(fix.accuracyM, unknown = ""))
        else -> null
    }

    /** Dieselbe Grenze wie beim Merken des Parkplatzes. */
    private fun isInexact(fix: LocationFix) =
        ParkingRules.block(LocationAccess.PRECISE, locationOn = true, FixState.FRESH, fix.accuracyM) == ParkingBlock.TOO_INEXACT
}
