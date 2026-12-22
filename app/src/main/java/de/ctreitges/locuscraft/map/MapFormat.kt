package de.ctreitges.locuscraft.map

import java.util.Locale
import kotlin.math.cos

/** Texte für die Kartenliste, immer deutsch formatiert (Komma, Leerzeichen vor der Einheit). */
object MapFormat {
    private val GERMAN = Locale.GERMANY
    private const val KM_PER_DEGREE = 111.195

    /** Dateigröße in Dezimal-Einheiten wie Android: „850 KB“, „7,4 MB“, „312 MB“, „1,2 GB“. */
    fun size(bytes: Long): String = when {
        // Grenzen nach dem Runden: 999 700 Byte sind „1,0 MB“, nicht „1000 KB“.
        bytes < 999_500 -> "${maxOf(1, (bytes + 500) / 1_000)} KB"
        bytes < 999_500_000 -> number(bytes / 1e6) + " MB"
        else -> number(bytes / 1e9) + " GB"
    }

    /** Ungefähre Ausdehnung des Gebiets: „ca. 113 × 111 km“. */
    fun area(bounds: MapBounds): String {
        val widthKm = bounds.lonSpan * KM_PER_DEGREE * cos(Math.toRadians(bounds.centerLat))
        val heightKm = (bounds.north - bounds.south) * KM_PER_DEGREE
        return "ca. ${number(widthKm)} × ${number(heightKm)} km"
    }

    /** Unter 10 (nach dem Runden) mit einer Nachkommastelle, sonst ganzzahlig: 9,97 → „10“, nicht „10,0“. */
    private fun number(value: Double): String =
        if (value < 9.95) String.format(GERMAN, "%.1f", value) else String.format(GERMAN, "%.0f", value)
}
