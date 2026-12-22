package de.ctreitges.locuscraft.debug

import android.content.Context
import android.os.SystemClock
import android.util.Log
import de.ctreitges.locuscraft.elevation.DemTile
import de.ctreitges.locuscraft.elevation.files.ElevationData
import de.ctreitges.locuscraft.map.MapImporter
import de.ctreitges.locuscraft.map.OamImporter
import de.ctreitges.locuscraft.map.mapsforge.MapsforgeEngine
import de.ctreitges.locuscraft.map.mapsforge.MapsforgeTheme
import de.ctreitges.locuscraft.settings.SettingsStore
import org.mapsforge.core.model.Tile
import org.mapsforge.core.util.MercatorProjection
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.datastore.MultiMapDataStore
import org.mapsforge.map.layer.cache.InMemoryTileCache
import org.mapsforge.map.layer.labels.TileBasedLabelStore
import org.mapsforge.map.layer.renderer.DatabaseRenderer
import org.mapsforge.map.layer.renderer.RendererJob
import org.mapsforge.map.model.DisplayModel
import org.mapsforge.map.reader.MapFile
import org.mapsforge.map.rendertheme.rule.RenderThemeFuture
import java.io.File

/**
 * Nur Debug-Build (Messung E3, Goal 2026-12-08-trailscout-mapsforge Teil 5): Renderzeit einer Mapsforge-Kachel je
 * Zoomstufe mit der Karte der App (alle importierten OpenAndroMaps-Teile, Elevate falls übernommen), Kachelgröße wie
 * die sichtbare Karte (DisplayModel des Geräts) und Renderer wie `TileRendererLayer` (Namen auf den Kacheln).
 * Je Zoomstufe [GRID] × [GRID] Kacheln um [lat]/[lon], jede einmal (kein Cache-Treffer). Ergebnis als Messzeilen
 * „Kachel z<N>: n=…, Median … ms, p95 … ms“ (Tag TsBench), am Ende „Kachel fertig“, bei Fehlern „Kachel Fehler: …“.
 */
// Context7: Mapsforge (/mapsforge/mapsforge, 0.25.0) — TileRendererLayer baut DatabaseRenderer(store, factory, tileCache,
// TileBasedLabelStore, renderLabels = true, cacheLabels = false, null); Signaturen aus mapsforge-map-0.25.0-sources.jar.
object MapsforgeBench {
    private const val TAG = "TsBench"
    private const val GRID = 5

    fun run(context: Context, lat: Double, lon: Double, zooms: List<Int>) {
        // Fehler enden mit „Kachel Fehler“, damit engines.py nicht bis zum Zeitlimit wartet (/code-review PR #43).
        try {
            measure(context, lat, lon, zooms)
        } catch (e: Throwable) {
            Log.e(TAG, "Kachel Fehler: $e", e)
        }
    }

    private fun measure(context: Context, lat: Double, lon: Double, zooms: List<Int>) {
        val dirs = MapImporter.dirs(context)
        val parts = dirs.oam.listFiles { f -> f.isFile && f.name.endsWith(".map") }.orEmpty().sortedBy { it.name }
        if (parts.isEmpty()) {
            Log.e(TAG, "Kachel Fehler: keine OpenAndroMaps-Teile in ${dirs.oam}")
            return
        }
        // Aussehen wie in der App eingestellt: „Berge schattieren“ aus und an ergibt den Vergleich.
        val look = SettingsStore.load(context).run { ElevationData.dir(context).let { mapLook(it, DemTile.loaded(it)) } }
        val theme = File(File(dirs.themes, OamImporter.ELEVATE_DIR), OamImporter.ELEVATE_FILE).takeIf { it.isFile }
        val store = MultiMapDataStore(MapsforgeEngine.POLICY)
        parts.forEach { store.addMapDataStore(MapFile(it), false, false) }
        val display = DisplayModel()
        val themeFuture = RenderThemeFuture(AndroidGraphicFactory.INSTANCE, MapsforgeTheme.of(theme, look), display)
        themeFuture.run()
        Log.i(TAG, "Karte: ${parts.joinToString { it.name }}, Stil ${theme?.name ?: "eingebaut"}, Kachel ${display.tileSize} px, $look")
        try {
            for (zoom in zooms) {
                val z = zoom.toByte()
                val renderer = DatabaseRenderer(store, AndroidGraphicFactory.INSTANCE, InMemoryTileCache(GRID * GRID), TileBasedLabelStore(GRID * GRID), true, false, MapsforgeTheme.hills(look, AndroidGraphicFactory.INSTANCE))
                val cx = MercatorProjection.longitudeToTileX(lon, z)
                val cy = MercatorProjection.latitudeToTileY(lat, z)
                val times = mutableListOf<Long>()
                for (dy in -GRID / 2..GRID / 2) for (dx in -GRID / 2..GRID / 2) {
                    val job = RendererJob(Tile(cx + dx, cy + dy, z, display.tileSize), store, themeFuture, display, 1f, false, false)
                    val start = SystemClock.elapsedRealtimeNanos()
                    renderer.executeJob(job)?.decrementRefCount()
                    times += (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000
                }
                val sorted = times.sorted()
                val median = sorted[sorted.size / 2]
                val p95 = sorted[((sorted.size * 95 + 99) / 100 - 1).coerceAtLeast(0)]
                Log.i(TAG, "Kachel z$zoom: n=${sorted.size}, Median $median ms, p95 $p95 ms, alle ${times.joinToString(" ")}")
            }
        } finally {
            themeFuture.decrementRefCount()
            store.close()
        }
        Log.i(TAG, "Kachel fertig")
    }
}
