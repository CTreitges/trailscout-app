package de.ctreitges.locuscraft.map

import android.content.Context
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.ctreitges.locuscraft.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * Kartenverwaltung für den Einstellungen-Bildschirm: PMTiles-Karten und die OpenAndroMaps-Teile im App-Ordner, aktive
 * Karte (gespeichert, bleibt nach Neustart) und „Karte hinzufügen“. Alle OpenAndroMaps-Teile bilden zusammen eine Karte
 * „OpenAndroMaps“ mit dem Elevate-Stil, wenn er übernommen ist, sonst mit dem eingebauten Stil. [onShowMap] lädt eine
 * Karte auf die Kartenansicht, [onMessage] meldet in die Statuszeile.
 *
 * Ein Import läuft in [scope] (in der App: [processScope]) und übersteht damit das Drehen des Handys; sein Ergebnis
 * geht an die jeweils neueste Instanz, also an die gerade sichtbare Activity.
 */
class MapManager(
    context: Context,
    private val scope: CoroutineScope,
    private val onShowMap: (MapSource) -> Unit,
    private val importer: suspend (Uri, Boolean, ImportMonitor) -> MapImport = { uri, shared, monitor ->
        MapImporter.import(context.applicationContext, uri, shared, monitor)
    },
    /** Die gezeigte Karte ist weg und keine andere da (letzte Karte gelöscht): Kartenmotor freigeben. */
    private val onNoMap: () -> Unit = {},
    /** Gewähltes Aussehen der OpenAndroMaps-Karte (Einstellungen und geladene Höhendaten). */
    private val look: () -> MapLook = { MapLook() },
    /** Dieselbe Karte neu zeichnen (nur das Aussehen ist anders): Der Ausschnitt bleibt stehen. */
    private val onRedraw: (MapSource) -> Unit = onShowMap,
    private val onMessage: (String) -> Unit,
) {
    private val context = context.applicationContext
    private val dirs = MapImporter.dirs(context)
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    init {
        current = this
    }

    /** PMTiles-Karten. */
    var maps by mutableStateOf(emptyList<MapInfo>())
        private set

    /** OpenAndroMaps-Teile (zusammen eine Karte). */
    var oamParts by mutableStateOf(emptyList<MapInfo>())
        private set

    /** Elevate-Stil übernommen (sonst zeichnet OpenAndroMaps mit dem eingebauten Stil). */
    var hasElevate by mutableStateOf(false)
        private set

    var active by mutableStateOf<MapSource?>(null)
        private set
    val importing: Boolean get() = progressState != null

    /** Fortschritt des laufenden Imports, null ohne Import. */
    val importProgress: ImportProgress? get() = progressState

    /** Beim Start der Activity: Reste abgebrochener Importe löschen (nicht während eines Imports), Liste lesen. */
    fun load(): MapSource? {
        if (!importing) listOf(dirs.pmtiles, dirs.oam, dirs.themes).forEach(MapFiles::removeLeftovers)
        refresh()
        return active
    }

    /** Die Activity endet: Ergebnisse eines laufenden Imports nicht mehr an sie melden. */
    fun detach() {
        if (current === this) current = null
    }

    private fun refresh() {
        maps = MapFiles.list(dirs.pmtiles)
        oamParts = MapFiles.oamParts(dirs.oam)
        val theme = elevateFile()
        hasElevate = theme != null
        active = MapFiles.activeSource(dirs.pmtiles, oamParts, theme, prefs.getString(KEY_ACTIVE, null), look())
    }

    /** Ansicht, kräftige Wege, Bergschatten oder Höhendaten haben sich geändert: OpenAndroMaps damit neu zeichnen. */
    fun applyLook() {
        val before = active
        refresh()
        if (active != before) active?.let(onRedraw)
    }

    private fun elevateFile(): File? = File(File(dirs.themes, OamImporter.ELEVATE_DIR), OamImporter.ELEVATE_FILE).takeIf { it.isFile }

    /** PMTiles-Karte wählen: Wahl speichern und anzeigen. */
    fun select(map: MapInfo) {
        if ((active as? MapSource.Pmtiles)?.file == map.file) return
        choose(map.file.name, map.title)
    }

    /** Die OpenAndroMaps-Karte (alle Teile) wählen. */
    fun selectOam() {
        if (active is MapSource.OpenAndroMaps || oamParts.isEmpty()) return
        choose(MapFiles.OAM_CHOICE, MapSource.OAM_TITLE)
    }

    private fun choose(choice: String, title: String) {
        prefs.edit().putString(KEY_ACTIVE, choice).apply()
        refresh()
        active?.let(onShowMap)
        onMessage(context.getString(R.string.maps_switched, title))
    }

    /**
     * Einen OpenAndroMaps-Teil löschen (nach Rückfrage im Bildschirm). Ist OpenAndroMaps aktiv, zeigt die Karte die
     * übrigen Teile bzw. — ohne Teile — die nächste Karte; gibt es keine, gibt [onNoMap] den Kartenmotor frei.
     */
    fun deletePart(part: MapInfo) {
        if (part.file.parentFile != dirs.oam) return
        delete(part, shown = active is MapSource.OpenAndroMaps, R.string.maps_part_deleted, R.string.maps_part_delete_failed)
    }

    /** Eine PMTiles-Karte löschen (nach Rückfrage im Bildschirm); war sie zu sehen, zeigt die Karte die nächste. */
    fun deleteMap(map: MapInfo) {
        if (map.file.parentFile != dirs.pmtiles) return
        delete(map, shown = (active as? MapSource.Pmtiles)?.file == map.file, R.string.set_map_deleted, R.string.set_map_delete_failed)
    }

    private fun delete(map: MapInfo, shown: Boolean, @StringRes done: Int, @StringRes failed: Int) {
        if (importing) return
        if (!map.file.delete()) { // Meldung nur, wenn wirklich gelöscht (/code-review PR #40)
            onMessage(context.getString(failed, map.title))
            return
        }
        refresh()
        if (shown) active?.let(onShowMap) ?: onNoMap()
        onMessage(context.getString(done, map.title))
    }

    /** Gewählte Datei übernehmen; die neue Karte wird gleich aktiv. Ein zweiter Import wartet nicht, er wird ignoriert. */
    fun import(uri: Uri, shared: Boolean = false) {
        if (importing) return
        progressState = ImportProgress()
        val monitor = ImportMonitor { read, total -> progressState = progressState?.copy(readBytes = read, totalBytes = total) }
        running = monitor
        scope.launch {
            val result = try {
                importer(uri, shared, monitor)
            } finally {
                progressState = null
                running = null
            }
            // Wahl auch speichern, wenn gerade keine Activity da ist.
            when (result) {
                is MapImport.Ok -> saveChoice(result.file.name)
                is MapImport.OamParts -> saveChoice(MapFiles.OAM_CHOICE)
                else -> Unit
            }
            current?.finishImport(result)
        }
    }

    /** „Abbrechen“: der Import endet beim nächsten Lesen und löscht seine halbe Datei. */
    fun cancelImport() {
        running?.cancel()
        progressState = progressState?.copy(cancelling = true)
    }

    private fun finishImport(result: MapImport) {
        val before = active
        refresh()
        when (result) {
            is MapImport.Ok -> {
                active?.let(onShowMap)
                onMessage(context.getString(R.string.maps_added, maps.firstOrNull { it.file == result.file }?.title.orEmpty()))
            }
            is MapImport.OamParts -> {
                active?.let(onShowMap)
                val titles = oamParts.filter { it.file in result.files }.joinToString { it.title }
                val text = when (result.skipped) {
                    null -> R.string.maps_oam_added
                    MapImportError.NO_SPACE -> R.string.maps_oam_added_partial_no_space
                    MapImportError.CANCELLED -> R.string.set_import_cancelled_partial
                    else -> R.string.maps_oam_added_partial
                }
                onMessage(context.getString(text, titles))
            }
            is MapImport.Theme -> {
                if (before is MapSource.OpenAndroMaps) active?.let(onShowMap) // Stil gleich sichtbar
                onMessage(context.getString(R.string.maps_theme_added))
            }
            is MapImport.Failed -> {
                // Die Liste kann sich trotzdem geändert haben; zeigt sie jetzt eine andere Karte, diese auch laden.
                if (active != before) active?.let(onShowMap)
                onMessage(context.getString(errorText(result.reason)))
            }
        }
    }

    private fun saveChoice(choice: String) {
        prefs.edit().putString(KEY_ACTIVE, choice).apply()
    }

    private fun errorText(reason: MapImportError) = when (reason) {
        MapImportError.NOT_PMTILES -> R.string.map_import_failed
        MapImportError.RASTER -> R.string.map_import_raster
        MapImportError.UNSUPPORTED -> R.string.map_import_unsupported
        MapImportError.READ_FAILED -> R.string.map_import_read_failed
        MapImportError.NO_SPACE -> R.string.map_import_no_space
        MapImportError.TOO_LARGE -> R.string.map_import_too_large
        MapImportError.BROKEN_ZIP -> R.string.map_import_broken_zip
        MapImportError.NO_MAP_IN_ZIP -> R.string.map_import_no_map_in_zip
        MapImportError.UNSAFE_ZIP -> R.string.map_import_unsafe_zip
        MapImportError.CANCELLED -> R.string.set_import_cancelled
    }

    companion object {
        /** Lebt so lange wie der App-Prozess, nicht nur wie die Activity (Drehen bricht den Import nicht ab). */
        val processScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        /** Prozessweit: eine neue Activity (nach dem Drehen) sieht den laufenden Import und sperrt den Knopf weiter. */
        private var progressState by mutableStateOf<ImportProgress?>(null)
        private var running: ImportMonitor? = null
        private var current: MapManager? = null

        /** Höhendaten geladen oder gelöscht: die gerade sichtbare Karte neu zeichnen; ohne Activity erst beim nächsten Start. */
        fun lookChanged() {
            current?.applyLook()
        }

        private const val PREFS = "maps"
        private const val KEY_ACTIVE = "active"
    }
}
