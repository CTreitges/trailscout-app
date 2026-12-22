package de.ctreitges.locuscraft.recording

import android.location.Location
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Messpunkt der Aufzeichnung aus einem Android-Standort. Höhe = Meereshöhe: `altitude` ist die Höhe über dem
 * WGS84-Ellipsoid (in Deutschland rund 47 m darüber); GPX-Dateien und Routen-Höhen sind Meereshöhen (Review PR #27).
 */
// Context7: Android Reference — Location.hasMslAltitude()/getMslAltitudeMeters() (API 34) und
// AltitudeConverter.addMslAltitudeToLocation(Context, Location): nicht im Haupt-Thread, wirft IOException bzw.
// IllegalArgumentException.
internal object GpsSample {
    private const val TAG = "TrailScoutRecording"

    /** Ohne Meereshöhe keine Höhe: eine um ~47 m falsche Höhe oder ein Sprung mitten im Profil wäre schlimmer. */
    fun of(location: Location): Sample = Sample(
        lat = location.latitude,
        lon = location.longitude,
        timeMillis = location.time,
        accuracyM = if (location.hasAccuracy()) location.accuracy else null,
        altitudeM = seaLevelM(location),
    )

    /** Meereshöhe oder null; nie die Höhe über dem Ellipsoid. */
    fun seaLevelM(location: Location): Double? = if (location.hasMslAltitude()) location.mslAltitudeMeters else null

    /**
     * Für Anzeigen: Standort mit Meereshöhe, sofern sie sich ermitteln lässt. Ergänzt wird im Hintergrund an einer Kopie,
     * denn das Original gehört der Karte. [convert] wie bei [addSeaLevel].
     */
    suspend fun withSeaLevel(location: Location, convert: (Location) -> Unit): Location {
        if (location.hasMslAltitude() || !location.hasAltitude()) return location
        return withContext(Dispatchers.IO) { Location(location).also { addSeaLevel(it, convert) } }
    }

    /**
     * Fehlt die Meereshöhe, aber nicht die Ellipsoid-Höhe: [convert] ergänzt sie (in der App AltitudeConverter mit dem
     * Geoid-Modell aus Android, kein Download). Fehler → Punkt ohne Höhe.
     */
    fun addSeaLevel(location: Location, convert: (Location) -> Unit) {
        if (location.hasMslAltitude() || !location.hasAltitude()) return
        try {
            convert(location)
        } catch (e: IOException) {
            Log.w(TAG, "Meereshöhe nicht berechnet", e)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Meereshöhe nicht berechnet", e)
        }
    }
}
