package de.ctreitges.locuscraft.ui.area

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Größen und Tage im Blatt „Daten für diese Gegend“. Was gebraucht wird, ist immer aufgerundet, was frei ist, abgerundet:
 * Sonst reicht der genannte Platz knapp nicht. `MapFormat.size` rundet kaufmännisch und passt dafür nicht.
 */
object AreaFormat {
    private const val MB = 1_000_000L
    private const val TENTH_GB = 100_000_000L
    private val MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.GERMANY)

    /** Nötiger Platz oder Größe zum Laden: 4,61 GB → „4,7 GB“. */
    fun needed(bytes: Long): String = text(bytes + MB - 1, bytes + TENTH_GB - 1)

    /** Freier oder schon geladener Teil: 2,19 GB → „2,1 GB“. */
    fun free(bytes: Long): String = text(bytes, bytes)

    private fun text(forMb: Long, forTenths: Long): String {
        val tenths = forTenths / TENTH_GB
        return if (forMb / MB < 1000) "${forMb / MB} MB" else "${tenths / 10},${tenths % 10} GB"
    }

    /** Zwei Größen für einen Satz wie „45 von 183 MB“: Die Einheit steht nur einmal, wenn sie gleich ist. */
    fun pair(smaller: String, larger: String): Pair<String, String> {
        val unit = larger.substringAfter(' ')
        return smaller.removeSuffix(" $unit") to larger
    }

    /** „März 2025“; der Tag zählt wie in `DataAge` nach Weltzeit. */
    fun month(ms: Long): String = MONTH.format(Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC))
}
