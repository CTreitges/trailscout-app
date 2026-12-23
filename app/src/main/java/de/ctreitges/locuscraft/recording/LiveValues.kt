package de.ctreitges.locuscraft.recording

import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.track.Elevation
import de.ctreitges.locuscraft.track.ElevationSample
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.Measure
import de.ctreitges.locuscraft.track.TrackStats
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Live-Werte der Aufzeichnung: Bewegungszeit, Strecke, Durchschnittstempo. */
data class LiveValues(val durationMillis: Long, val distanceM: Double) {
    val speedKmh: Double get() = if (durationMillis <= 0) 0.0 else distanceM / 1000.0 / (durationMillis / 3_600_000.0)

    companion object {
        fun of(track: TrackEntity, points: List<TrackPointEntity>, nowMillis: Long): LiveValues =
            LiveValues(RecordingRules.activeMillis(track, nowMillis), distanceMeters(points))

        /** Strecke nur innerhalb der Abschnitte; der Weg während einer Pause zählt nicht. */
        fun distanceMeters(points: List<TrackPointEntity>): Double =
            segments(points).sumOf { segment -> TrackStats.lengthMeters(segment.map { GeoPoint(it.lat, it.lon) }) }

        /**
         * Meter bergauf bis jetzt, geglättet wie im Höhenprofil ([Elevation]); null ohne Höhen. Rechnet über alle Punkte:
         * nicht im Haupt-Thread und nicht bei jedem Punkt aufrufen.
         */
        fun ascentMeters(points: List<TrackPointEntity>): Double? =
            Elevation.profile(points.map { ElevationSample(it.lat, it.lon, it.altitudeM, it.segment) })?.ascentM

        fun segments(points: List<TrackPointEntity>): List<List<TrackPointEntity>> {
            val result = mutableListOf<MutableList<TrackPointEntity>>()
            for (p in points) {
                val current = result.lastOrNull()
                if (current == null || current.last().segment != p.segment) result += mutableListOf(p) else current += p
            }
            return result
        }
    }
}

/** Anzeigeformate für die großen Live-Werte, deutsch. */
object LiveFormat {
    private val GERMAN = Locale.GERMANY

    /** „0:05:07“ — Stunden immer sichtbar, damit sich die Breite beim Wandern nicht ändert. */
    fun duration(millis: Long): String {
        val s = millis / 1000
        return String.format(GERMAN, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
    }

    /** „850 m“ unter 1 km, sonst „2,35 km“. */
    fun distance(meters: Double): String =
        if (meters < 1000) Measure.of(meters.toInt(), "m") else Measure.of(String.format(GERMAN, "%.2f", meters / 1000), "km")

    fun speed(kmh: Double): String = Measure.of(String.format(GERMAN, "%.1f", kmh), "km/h")

    private val DATE_TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm", GERMAN)

    /** „01.12.2026 22:50“ — immer 24 h und deutsch, unabhängig von der Sprache des Geräts. */
    fun dateTime(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        DATE_TIME.format(Instant.ofEpochMilli(millis).atZone(zone))

    private val TIME = DateTimeFormatter.ofPattern("HH:mm", GERMAN)

    /** „14:32“ — Name eines Schnellpunkts. */
    fun time(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String = TIME.format(Instant.ofEpochMilli(millis).atZone(zone))

    private val ISO_DATE_TIME =DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)

    /** „2026-11-30 23:19“ — so heißen viele eingelesene Tracks (Bibliothek: Datum dann nicht noch einmal zeigen). */
    fun isoDateTime(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        ISO_DATE_TIME.format(Instant.ofEpochMilli(millis).atZone(zone))
}
