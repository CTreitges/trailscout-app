package de.ctreitges.locuscraft.area

import java.time.Instant
import java.time.ZoneOffset

/** Stand einer Zeile im Blatt „Daten für diese Gegend“ (`docs/design/data-and-guides.md` A.3), ohne die Stände beim Laden. */
enum class DataState {
    /** „Ist da“ */
    PRESENT,

    /** „Fehlt“ */
    MISSING,

    /** „Ein Teil fehlt noch“ */
    PARTIAL,

    /** „Datei ist kaputt“ */
    BROKEN,

    /** „Ist da · Stand: März 2025“ */
    OLD,

    /** „Gibt es für diese Gegend nicht“ */
    UNAVAILABLE;

    /** Die Zeile beginnt mit „Ist da“. */
    val isHere: Boolean get() = this == PRESENT || this == OLD
}

/** Ab wann Daten als alt gelten. */
internal object DataAge {
    const val ROUTING_MONTHS = 12L
    const val MAP_MONTHS = 18L

    /** Vor [months] Monaten oder früher. Der Wert 0 oder ein Tag in der Zukunft heißt „unbekannt“, dann nie alt. */
    fun isOld(sinceMs: Long, months: Long, nowMs: Long): Boolean =
        sinceMs in 1..Instant.ofEpochMilli(nowMs).atZone(ZoneOffset.UTC).minusMonths(months).toInstant().toEpochMilli()
}
