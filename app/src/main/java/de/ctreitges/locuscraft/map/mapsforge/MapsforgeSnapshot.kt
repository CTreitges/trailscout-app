package de.ctreitges.locuscraft.map.mapsforge

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Log
import de.ctreitges.locuscraft.map.MapImage
import de.ctreitges.locuscraft.map.MapKind
import de.ctreitges.locuscraft.map.MapSource
import de.ctreitges.locuscraft.map.TileFrame
import de.ctreitges.locuscraft.share.GeoBox
import de.ctreitges.locuscraft.share.TrackImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.mapsforge.core.model.Tile
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.datastore.MultiMapDataStore
import org.mapsforge.map.layer.labels.MapDataStoreLabelStore
import org.mapsforge.map.layer.renderer.DatabaseRenderer
import org.mapsforge.map.layer.renderer.RendererJob
import org.mapsforge.map.model.DisplayModel
import org.mapsforge.map.reader.MapFile
import org.mapsforge.map.rendertheme.rule.RenderThemeFuture
import kotlin.coroutines.coroutineContext

/**
 * Kartenbild eines Ausschnitts aus der OpenAndroMaps-Karte, ohne sichtbare Kartenansicht („Track als Bild“, F35;
 * Goal 2026-12-08-trailscout-mapsforge Teil 5). Mapsforge zeichnet Kachel für Kachel ([DatabaseRenderer]) auf ein
 * eigenes Bild; wo welche Kachel liegt und wohin eine Stelle fällt, rechnet [TileFrame] (Web-Mercator, wie MapLibres
 * Snapshot `withRegion`). Maßstab der Schrift und Symbole wie beim MapLibre-Bild (Pixel-Verhältnis [SCALE]).
 * Ansicht und kräftige Wege wie auf der Karte, aber ohne Bergschatten: Der brauchte ein zweites Mal Speicher und einen
 * Quellenvermerk im Bild.
 * Eigene Datei-Handles: Die sichtbare Karte bleibt unberührt, das Bild schließt seine beim Ende.
 */
// Context7: Mapsforge (/mapsforge/mapsforge, 0.25.0) — Signaturen aus mapsforge-map(-android)-0.25.0-sources.jar:
// DatabaseRenderer(MapDataStore, GraphicFactory, TileCache?, LabelStore, renderLabels, cacheLabels, HillsRenderConfig?)
// .executeJob(RendererJob) → TileBitmap; MapDataStoreLabelStore (Namen über Kachelgrenzen ohne Abriss, ohne Cache);
// RendererJob(Tile, MapDataStore, RenderThemeFuture, DisplayModel, textScale, isTransparent, labelsOnly);
// DisplayModel.setFixedTileSize/setUserScaleFactor; AndroidGraphicFactory.getBitmap(TileBitmap).
object MapsforgeSnapshot {
    /** null ohne lesbaren Kartenteil, bei Fehler oder nach [TIMEOUT_MS]. */
    suspend fun image(context: Context, source: MapSource.OpenAndroMaps, region: GeoBox): MapImage? {
        MapsforgeGraphics.init(context.applicationContext as Application)
        return withContext(Dispatchers.Default) {
            withTimeoutOrNull(TIMEOUT_MS) { render(source, region) }
        }
    }

    private suspend fun render(source: MapSource.OpenAndroMaps, region: GeoBox): MapImage? {
        val frame = TileFrame.fit(region, TrackImage.WIDTH, TrackImage.MAP_HEIGHT, BASE_TILE_PX, MIN_ZOOM, MAX_ZOOM)
        val store = MultiMapDataStore(MapsforgeEngine.POLICY)
        var parts = 0
        for (file in source.files) {
            try {
                store.addMapDataStore(MapFile(file), false, false)
                parts++
            } catch (e: RuntimeException) {
                Log.w(TAG, "Teil nicht lesbar: ${file.name}", e)
            }
        }
        if (parts == 0) {
            store.close()
            return null
        }
        val display = DisplayModel().apply {
            setUserScaleFactor(SCALE / DisplayModel.getDeviceScaleFactor())
            setFixedTileSize(frame.tileSize)
        }
        val theme = RenderThemeFuture(AndroidGraphicFactory.INSTANCE, MapsforgeTheme.of(source.theme, source.look), display)
        val bitmap = Bitmap.createBitmap(frame.width, frame.height, Bitmap.Config.ARGB_8888)
        var drawn = 0
        try {
            theme.run() // Stil hier lesen, nicht in einem eigenen Thread
            val labels = MapDataStoreLabelStore(store, theme, 1f, display, AndroidGraphicFactory.INSTANCE)
            val renderer = DatabaseRenderer(store, AndroidGraphicFactory.INSTANCE, null, labels, true, false, null)
            // Wiederverwendete Kachelbilder tragen nach geänderter Anzeigegröße die alte Dichte (MapsforgeEngine.drawPixelByPixel).
            val canvas = Canvas(bitmap).apply { density = Bitmap.DENSITY_NONE }
            for (t in frame.tiles()) {
                coroutineContext.ensureActive()
                val job = RendererJob(Tile(t.x, t.y, frame.zoom.toByte(), frame.tileSize), store, theme, display, 1f, false, false)
                val tile = renderer.executeJob(job) ?: continue
                canvas.drawBitmap(AndroidGraphicFactory.getBitmap(tile), t.left.toFloat(), t.top.toFloat(), null)
                tile.decrementRefCount()
                drawn++
            }
        } catch (e: Throwable) {
            bitmap.recycle()
            throw e
        } finally {
            theme.decrementRefCount()
            store.close()
        }
        Log.i(TAG, "Kartenbild: Zoom ${frame.zoom}, Kachel ${frame.tileSize} px, $drawn von ${frame.tiles().size} Kacheln")
        // Keine Kachel gezeichnet (Stil kaputt: Mapsforge liefert dann je Kachel null): neutraler Grund statt einer
        // leeren Karte mit OpenAndroMaps-Quellenangabe (/code-review PR #43).
        if (drawn == 0) {
            bitmap.recycle()
            return null
        }
        return MapImage(bitmap, MapKind.MAPSFORGE, frame::pixelOf)
    }

    private const val TAG = "TrailScoutImage"

    /** Pixel-Verhältnis wie MapLibreSnapshot: Schrift und Symbole doppelt so groß wie bei 1 dp = 1 Bildpunkt. */
    private const val SCALE = 2f
    private const val BASE_TILE_PX = (256 * SCALE).toInt()
    private const val MIN_ZOOM = 3
    private const val MAX_ZOOM = 20
    private const val TIMEOUT_MS = 30_000L
}
