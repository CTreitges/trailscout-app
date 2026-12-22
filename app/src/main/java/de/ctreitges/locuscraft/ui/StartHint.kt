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
    /** Zeigt den Hinweis; null räumt einen früheren weg, andere Meldungen bleiben ([MapMessages.sayStart]). */
    private val say: (String?) -> Unit,
) {
    /** Start, zu dem der letzte Hinweis gehört; null = keiner. */
    var start by mutableStateOf<GeoPoint?>(null)
        private set
    private var shown: String? = null

    /** Hinweis zum Start [at] an der jetzigen Position; ist nichts zu sagen, geht ein früherer weg. */
    fun show(at: GeoPoint, text: String? = capture()()) {
        start = at.takeIf { text != null }
        shown = text
        say(text)
    }

    /**
     * Ein Plan behält seinen Start [at]: Gilt dazu schon ein Hinweis, steht er wieder da; sonst zählt der Standort nur,
     * wenn der Start dort liegt ([here]).
     */
    fun showForKept(at: GeoPoint, here: GeoPoint?) {
        if (at == start) say(shown) else if (at == here) show(at)
    }

    fun clear() {
        start = null
        shown = null
        say(null)
    }

    /** Beginnt keine der offenen Routen ([starts]) mehr am gemeldeten Start, gilt der Hinweis nicht mehr. */
    fun settle(vararg starts: GeoPoint?) {
        if (start != null && start !in starts) clear()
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
