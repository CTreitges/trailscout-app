package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.library.TrackFingerprint
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.recording.LiveValues
import de.ctreitges.locuscraft.track.GeoPoint

/**
 * Linie ([LineShape]) je sichtbarem gespeichertem Track für selbst zeichnende Kartenmotoren (Mapsforge), damit beim
 * Umschalten der Sichtbarkeit nur neu sichtbare Tracks gelesen werden — wie [TrackFeatureCache]. Mit [files]
 * überdauern die Linien den Prozess und den Motorwechsel (Teil 5: Kaltstart auf OpenAndroMaps las sonst 100 000
 * Punkte, 7,5 s statt 2,3 s); dort sichert der Fingerabdruck ab.
 * Sicher, weil sich die Punkte eines gespeicherten Tracks nie ändern. Nicht threadsicher: nur nacheinander benutzen.
 */
class TrackShapeCache(private val files: TrackLineFiles? = null) {
    /** Track-Id → Linie; null = Track ohne Punkte. */
    private val shapes = HashMap<Long, LineShape?>()

    /** Fingerabdrücke aus dem letzten [loadFiles]; nur damit werden neue Linien als Datei abgelegt. */
    private var fingerprints: Map<Long, TrackFingerprint> = emptyMap()

    /** Ids, deren Punkte noch gelesen werden müssen. */
    fun missing(ids: List<Long>): List<Long> = ids.filter { it !in shapes }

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
            files.readBytes(fp)?.let(LineShape::fromBytes)?.let { shapes[id] = it }
        }
    }

    /**
     * Nimmt die gelesenen Punkte der fehlenden Tracks auf (legt sie als Datei ab), vergisst nicht mehr sichtbare und
     * liefert die Linien in der Reihenfolge von [ids].
     */
    fun update(ids: List<Long>, read: List<TrackPointEntity>): List<LineShape> {
        val byTrack = read.groupBy { it.trackId }
        for (id in missing(ids)) {
            val points = byTrack[id]
            val shape = points?.let(::shapeOf)
            shapes[id] = shape
            val fp = fingerprints[id]
            // Nur ablegen, wenn der Fingerabdruck zu den gelesenen Punkten passt (sonst kam inzwischen ein Punkt dazu).
            if (shape != null && fp != null && fp.points == points.size) files?.writeBytes(fp, shape.toBytes())
        }
        shapes.keys.retainAll(ids.toSet())
        return ids.mapNotNull { shapes[it] }
    }

    /** Zahl der gemerkten Tracks (Test). */
    val size: Int get() = shapes.size

    companion object {
        /** Linie eines Tracks bzw. der Aufzeichnung; Abschnitte (Pausen) trennen die Linie wie bei MapLibre. */
        fun shapeOf(points: List<TrackPointEntity>): LineShape =
            LineShape.of(LiveValues.segments(points).map { segment -> segment.map { GeoPoint(it.lat, it.lon) } })
    }
}
