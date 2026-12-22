package de.ctreitges.locuscraft.ui.library

import android.os.SystemClock
import android.util.Log
import de.ctreitges.locuscraft.library.Library
import de.ctreitges.locuscraft.library.LibraryDao
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackFingerprint
import de.ctreitges.locuscraft.library.TrackSummary
import de.ctreitges.locuscraft.track.Elevation
import de.ctreitges.locuscraft.track.ElevationProfile
import de.ctreitges.locuscraft.track.ElevationSample
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Länge, Dauer und Höhenprofil gespeicherter Tracks, je Stand der Punkte nur einmal gerechnet. „Weiter aufzeichnen“
 * ändert einen gespeicherten Track: Der Fingerabdruck seiner Punkte und die Bewegungszeit sagen, ob die Werte noch gelten.
 */
class TrackValues(private val lib: LibraryDao) {
    private data class Stand(val points: TrackFingerprint?, val activeMillis: Long)

    private val summaries = mutableMapOf<Long, Pair<Stand, TrackSummary>>()

    /** Nur ein Eintrag: ein Profil mit 100 000 Punkten belegt einige MB. */
    private var elevation: Pair<TrackFingerprint?, ElevationProfile?>? = null

    suspend fun summaries(tracks: List<TrackEntity>): Map<Long, TrackSummary> {
        val prints = lib.trackFingerprints().associateBy { it.trackId }
        return tracks.associate { track ->
            val stand = Stand(prints[track.id], track.activeMillis)
            val known = summaries[track.id]?.takeIf { it.first == stand }?.second
            track.id to (known ?: summary(track).also { summaries[track.id] = stand to it })
        }
    }

    private suspend fun summary(track: TrackEntity): TrackSummary {
        val points = lib.trackPoints(track.id)
        return withContext(Dispatchers.Default) { Library.summary(track, points) }
    }

    /** Höhenprofil eines Tracks (M3a Teil 3); null = weniger als zwei Punkte mit Höhe. Rechenzeit ins Log. */
    suspend fun elevation(track: TrackEntity): ElevationProfile? {
        val print = lib.trackFingerprint(track.id) ?: return null
        elevation?.let { (of, profile) -> if (of == print) return profile }
        val points = lib.trackPoints(track.id)
        return withContext(Dispatchers.Default) {
            val started = SystemClock.elapsedRealtime()
            val profile = Elevation.profile(points.map { ElevationSample(it.lat, it.lon, it.altitudeM, it.segment) })
            Log.i(TAG, "Höhenprofil ${track.id}: ${points.size} Punkte in ${SystemClock.elapsedRealtime() - started} ms, " +
                "Aufstieg ${profile?.ascentM?.let { "%.1f".format(Locale.ROOT, it) } ?: "-"} m")
            profile
        }.also { elevation = print to it }
    }

    private companion object {
        const val TAG = "TrailScoutLibrary"
    }
}
