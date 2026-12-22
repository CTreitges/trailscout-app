package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.library.TrackFingerprint
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.recording.TrackGeoJson

/**
 * GeoJSON-Linie je sichtbarem gespeichertem Track, damit beim Umschalten der Sichtbarkeit nur neu sichtbare Tracks
 * gelesen werden (Todo 01a23196-ddfd: vorher 2,3 s je Umschalten mit 100 000 Punkten im Container).
 * Sicher, weil sich die Punkte eines gespeicherten Tracks nie ändern: die Bibliothek fügt nur ein, eine Kopie bekommt
 * eine neue Id, Löschen nimmt die Id aus der sichtbaren Menge (und Ids werden nicht wiederverwendet, AUTOINCREMENT).
 * Mit [files] überdauern die Linien den Prozess (App-Start, Todo 01a23666-ce34); dort sichert der Fingerabdruck ab.
 * Nicht threadsicher: nur aus einem Sammler nacheinander benutzen.
 */
class TrackFeatureCache(private val files: TrackLineFiles? = null) {
    /** Track-Id → Feature; null = Track ohne Punkte (bekommt wie vorher kein Feature). */
    private val features = HashMap<Long, String?>()

    /** Fingerabdrücke aus dem letzten [loadFiles]; nur damit werden neue Linien als Datei abgelegt. */
    private var fingerprints: Map<Long, TrackFingerprint> = emptyMap()

    /** Ids, deren Punkte noch gelesen werden müssen. */
    fun missing(ids: List<Long>): List<Long> = ids.filter { it !in features }

    /**
     * Fehlende Linien aus den Dateien holen (blockierendes Lesen, nicht auf dem UI-Thread) und Dateien nicht mehr
     * vorhandener Tracks entfernen. [current] = Fingerabdrücke aller Tracks mit Punkten.
     */
    fun loadFiles(ids: List<Long>, current: List<TrackFingerprint>) {
        val files = files ?: return
        fingerprints = current.associateBy { it.trackId }
        files.keepOnly(current)
        for (id in missing(ids)) {
            val fp = fingerprints[id] ?: continue
            files.read(fp)?.let { features[id] = it }
        }
    }

    /**
     * Nimmt die gelesenen Punkte der fehlenden Tracks auf, vergisst Tracks, die nicht mehr sichtbar sind, und liefert die
     * FeatureCollection in der Reihenfolge von [ids] — gleich der früheren Ausgabe von [TrackGeoJson.collection].
     */
    fun collection(ids: List<Long>, read: List<TrackPointEntity>): String {
        val byTrack = read.groupBy { it.trackId }
        for (id in missing(ids)) {
            val feature = byTrack[id]?.let { TrackGeoJson.feature(it) }
            features[id] = feature
            val fp = fingerprints[id]
            // Nur ablegen, wenn der Fingerabdruck zu den gelesenen Punkten passt (sonst kam inzwischen ein Punkt dazu).
            if (feature != null && fp != null && fp.points == byTrack.getValue(id).size) files?.write(fp, feature)
        }
        features.keys.retainAll(ids.toSet())
        return TrackGeoJson.collectionOf(ids.mapNotNull { features[it] })
    }

    /** Zahl der gemerkten Tracks (Test). */
    val size: Int get() = features.size
}
