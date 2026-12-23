package de.ctreitges.locuscraft.map

import android.os.SystemClock
import android.util.Log
import de.ctreitges.locuscraft.BuildConfig
import de.ctreitges.locuscraft.library.LibraryDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Bibliothek auf der Karte: hält Punkte und gespeicherte Tracks in den Ebenen des Kartenmotors ([MapLayers]) aktuell. */
class MapOverlays(private val layers: MapLayers) {
    /**
     * Hält Punkte und gespeicherte Tracks mit der Bibliothek aktuell (Sichtbarkeit von Ordner und Objekt).
     * Trackpunkte werden nur neu gelesen, wenn sich die Menge der sichtbaren Tracks ändert — nicht bei jedem neuen
     * Punkt der laufenden Aufzeichnung.
     * Der gewählte Punkt ([selected], Id oder null) kommt immer dazu, auch wenn er oder sein Ordner ausgeblendet ist.
     */
    fun sync(scope: CoroutineScope, dao: LibraryDao, selected: Flow<Long?>) {
        scope.launch {
            // Room meldet jede Änderung an Punkten und Ordnern, auch wenn die sichtbaren gleich bleiben. So kommt auch ein
            // verschobener oder gelöschter Punkt an, der nur gewählt zu sehen ist.
            combine(dao.observeMapPoints(), selected) { points, id -> points to id }.collectLatest { (points, id) ->
                val chosen = id?.let { points.find { p -> p.id == it } ?: dao.point(it) }
                layers.showPoints(if (chosen == null) points else points.filter { it.id != chosen.id }, chosen)
            }
        }
        // Nur neu sichtbare Tracks lesen; collectLatest wartet das Ende des vorigen Durchlaufs ab, der Linien-Cache des
        // Kartenmotors bleibt einfädig.
        scope.launch {
            dao.observeMapTrackIds().distinctUntilChanged().collectLatest { ids ->
                val start = SystemClock.elapsedRealtime()
                val current = dao.trackFingerprints()
                var read = 0
                var readMs = 0L
                layers.showSavedTracks(ids, current) { missing ->
                    missing.chunked(LibraryDao.MAX_IDS_PER_QUERY).flatMap { dao.pointsOf(it) }.also {
                        read = it.size
                        readMs = SystemClock.elapsedRealtime() - start
                    }
                }
                // Messzeile für den Mengentest (Todo 01a23196-ddfd, 01a23666-ce34): Dauer je Änderung der sichtbaren Tracks,
                // davon Lesen aus der Datenbank; nur Debug-Build.
                if (BuildConfig.DEBUG) {
                    val total = SystemClock.elapsedRealtime() - start
                    Log.i(TAG, "Neu-Lesen: ${ids.size} Tracks, $read Punkte gelesen, $total ms (Lesen $readMs ms)")
                }
            }
        }
    }

    private companion object {
        const val TAG = "MapOverlays"
    }
}
