package de.ctreitges.locuscraft.ui

import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.ctreitges.locuscraft.offline.NearbyKind
import de.ctreitges.locuscraft.offline.NearbyResult
import de.ctreitges.locuscraft.track.GeoPoint
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

/** Stand der Umkreis-Suche; bei [DONE] steht das Ergebnis in [NearbyController.result]. */
enum class NearbyStatus { IDLE, READING, NO_MAP, NO_POSITION, DONE }

/**
 * „In der Nähe“: Bildschirm offen, gewählte Art und Umkreis, Ergebnis aus der Offline-Karte. [read] ist
 * `NearbyReader.read`; gelesen wird im Hintergrund, [back] und [close] brechen ab. Nichts davon geht ins Netz.
 */
class NearbyController(
    private val scope: CoroutineScope,
    private val read: (maps: List<File>, center: GeoPoint, radiusM: Double, kinds: Set<NearbyKind>) -> NearbyResult,
    private val maps: () -> List<File>,
    private val here: () -> GeoPoint?,
    /** Die Position aus [here] ist nicht mehr frisch. */
    private val isOld: () -> Boolean,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    var isOpen by mutableStateOf(false)
        private set

    /** Gewählte Art; null = die Kacheln. */
    var kind by mutableStateOf<NearbyKind?>(null)
        private set
    var radiusM by mutableIntStateOf(DEFAULT_RADIUS_M)
        private set
    var status by mutableStateOf(NearbyStatus.IDLE)
        private set
    var result by mutableStateOf<NearbyResult?>(null)
        private set

    /** Die Liste gilt für eine alte Position; die Seite sagt es dazu. */
    var fromOldPosition by mutableStateOf(false)
        private set

    /** Über die Kacheln dieses Bildschirms gekommen: Zurück führt wieder zu ihnen, sonst zur Suche. */
    private var fromTiles = false
    private var center: GeoPoint? = null
    private var job: Job? = null

    fun openTiles() {
        stop()
        isOpen = true
        fromTiles = true
        kind = null
    }

    /** Art angetippt, hier oder auf dem Suchbildschirm. */
    fun show(kind: NearbyKind) {
        if (!isOpen) fromTiles = false
        isOpen = true
        this.kind = kind
        search(here())
    }

    fun chooseRadius(meters: Int) {
        if (meters == radiusM && status in setOf(NearbyStatus.READING, NearbyStatus.DONE)) return
        radiusM = meters
        search(here())
    }

    /** Noch einmal, z. B. sobald der Standort da ist. */
    fun retry() = search(here())

    private fun search(from: GeoPoint?, old: Boolean = isOld()) {
        val wanted = kind ?: return
        stop()
        center = from
        fromOldPosition = from != null && old
        val files = maps()
        status = when {
            files.isEmpty() -> NearbyStatus.NO_MAP
            from == null -> NearbyStatus.NO_POSITION
            else -> NearbyStatus.READING
        }
        if (from == null || status != NearbyStatus.READING) return
        job = scope.launch {
            result = runInterruptible(io) { read(files, from, radiusM.toDouble(), setOf(wanted)) }
            status = NearbyStatus.DONE
        }
    }

    private fun stop() {
        job?.cancel()
        result = null
        status = NearbyStatus.IDLE
    }

    fun back() {
        stop()
        if (kind != null && fromTiles) kind = null else isOpen = false
    }

    fun close() {
        stop()
        isOpen = false
    }

    fun saveState(out: Bundle) {
        out.putBoolean(KEY_OPEN, isOpen)
        out.putBoolean(KEY_FROM_TILES, fromTiles)
        out.putString(KEY_KIND, kind?.name)
        out.putInt(KEY_RADIUS, radiusM)
        out.putBoolean(KEY_OLD, fromOldPosition)
        center?.let { out.putDoubleArray(KEY_CENTER, doubleArrayOf(it.lat, it.lon)) }
    }

    /** Die Liste wird nach dem Drehen neu gelesen, um dieselbe Stelle wie vorher. Erst aufrufen, wenn die Karten bekannt sind. */
    fun restoreState(saved: Bundle?) {
        if (saved == null) return
        isOpen = saved.getBoolean(KEY_OPEN)
        fromTiles = saved.getBoolean(KEY_FROM_TILES)
        kind = NearbyKind.entries.firstOrNull { it.name == saved.getString(KEY_KIND) }
        radiusM = saved.getInt(KEY_RADIUS).takeIf { it in RADII_M } ?: DEFAULT_RADIUS_M
        val before = saved.getDoubleArray(KEY_CENTER)?.takeIf { it.size == 2 }?.let { GeoPoint(it[0], it[1]) }
        if (!isOpen) return
        if (before != null) search(before, saved.getBoolean(KEY_OLD)) else search(here())
    }

    companion object {
        /** Unter 2 km ist „nichts in der Nähe“ am Kartenrand nicht sicher (Prüfer TF-NEARBY). */
        val RADII_M = listOf(2_000, 5_000, 15_000)
        const val DEFAULT_RADIUS_M = 5_000
        private const val KEY_OPEN = "nearby.open"
        private const val KEY_FROM_TILES = "nearby.tiles"
        private const val KEY_KIND = "nearby.kind"
        private const val KEY_RADIUS = "nearby.radius"
        private const val KEY_OLD = "nearby.old"
        private const val KEY_CENTER = "nearby.center"
    }
}
