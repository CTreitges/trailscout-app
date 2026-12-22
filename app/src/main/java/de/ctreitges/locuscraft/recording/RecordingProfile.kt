package de.ctreitges.locuscraft.recording

import de.ctreitges.locuscraft.library.TrackActivity
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.TrackStats

/** Eine Position vom Standortdienst, ohne Android-Typen. */
data class Sample(
    val lat: Double,
    val lon: Double,
    val timeMillis: Long,
    val accuracyM: Float?,
    val altitudeM: Double? = null,
)

/**
 * Feste Profile (Ziel M1: „zwei feste Profile Gehen/Rad mit Mindestabstand und -zeit“).
 * Ein neuer Punkt wird erst geschrieben, wenn seit dem letzten geschriebenen Punkt mindestens [minIntervalMs]
 * vergangen sind UND er mindestens [minDistanceM] entfernt liegt. Beim Stillstand entstehen so keine Punktwolken.
 */
enum class RecordingProfile(val activity: TrackActivity, val minDistanceM: Double, val minIntervalMs: Long) {
    WALK(TrackActivity.WALK, minDistanceM = 5.0, minIntervalMs = 3_000),
    BIKE(TrackActivity.BIKE, minDistanceM = 10.0, minIntervalMs = 2_000),
    ;

    companion object {
        fun of(activity: TrackActivity): RecordingProfile = entries.first { it.activity == activity }
    }
}

object PointFilter {
    /** Ungenauere Positionen (z. B. Mobilfunk statt GPS) würden Zacken in die Linie zeichnen. */
    const val MAX_ACCURACY_M = 50f

    /** [last] = zuletzt geschriebener Punkt (auch aus der Datenbank nach einem Prozessende), null = erster Punkt. */
    fun accept(last: Sample?, next: Sample, profile: RecordingProfile): Boolean {
        val accuracy = next.accuracyM
        if (accuracy != null && accuracy > MAX_ACCURACY_M) return false
        if (last == null) return true
        if (next.timeMillis - last.timeMillis < profile.minIntervalMs) return false
        return TrackStats.distanceMeters(GeoPoint(last.lat, last.lon), GeoPoint(next.lat, next.lon)) >= profile.minDistanceM
    }
}
