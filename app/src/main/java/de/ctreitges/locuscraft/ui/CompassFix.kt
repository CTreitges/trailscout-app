package de.ctreitges.locuscraft.ui

import android.location.Location
import de.ctreitges.locuscraft.recording.GpsSample
import de.ctreitges.locuscraft.track.GeoPoint

/** Messwerte der letzten Position für Kompass und große Anzeige; Tempo und Höhe null, wenn unbekannt. */
data class CompassFix(
    val point: GeoPoint,
    val accuracyM: Float?,
    /** Tempo, das gerade gilt; Quelle und Frist: [LiveSpeed]. */
    val speedMps: Double?,
    /** Meereshöhe wie auf Karte und Gipfelschild. */
    val altitudeM: Double?,
) {
    companion object {
        /** [speedMps] kommt aus [LiveSpeed], nicht aus [location]: Nur dort gilt die Frist. */
        fun of(location: Location, speedMps: Double?) = CompassFix(
            point = GeoPoint(location.latitude, location.longitude),
            accuracyM = if (location.hasAccuracy()) location.accuracy else null,
            speedMps = speedMps,
            altitudeM = GpsSample.seaLevelM(location),
        )
    }
}
