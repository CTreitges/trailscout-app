package de.ctreitges.locuscraft.navigation

import de.ctreitges.locuscraft.track.GeoPoint

/**
 * Linie für den Rückweg: [points] vom Ende zum Anfang, für „Gegenrichtung“ eines gespeicherten Tracks und für „Zurück
 * zum Start“ aus den bisherigen Punkten einer laufenden Aufzeichnung (die Führung beginnt dann genau hier). Gleiche
 * Punkte hintereinander (Stehenbleiben) fallen zusammen. null, wenn weniger als zwei Punkte übrig bleiben.
 */
fun reverseTrack(points: List<GeoPoint>): List<GeoPoint>? {
    val back = points.asReversed()
    return back.filterIndexed { i, p -> i == 0 || p != back[i - 1] }.takeIf { it.size >= 2 }
}
