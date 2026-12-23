package de.ctreitges.locuscraft.map.mapsforge

import org.mapsforge.core.graphics.Canvas
import org.mapsforge.core.graphics.GraphicFactory
import org.mapsforge.core.graphics.TileBitmap
import org.mapsforge.core.model.BoundingBox
import org.mapsforge.core.model.Point
import org.mapsforge.core.model.Rotation
import org.mapsforge.core.model.Tile
import org.mapsforge.map.datastore.MapDataStore
import org.mapsforge.map.layer.TileLayer
import org.mapsforge.map.layer.cache.TileCache
import org.mapsforge.map.layer.cache.TwoLevelTileCache
import org.mapsforge.map.layer.hills.HillsRenderConfig
import org.mapsforge.map.layer.queue.JobQueue
import org.mapsforge.map.layer.renderer.DatabaseRenderer
import org.mapsforge.map.layer.renderer.MapWorkerPool
import org.mapsforge.map.layer.renderer.RendererJob
import org.mapsforge.map.model.DisplayModel
import org.mapsforge.map.model.MapViewPosition
import org.mapsforge.map.model.common.Observer
import org.mapsforge.map.rendertheme.XmlRenderTheme
import org.mapsforge.map.rendertheme.rule.RenderThemeFuture
import java.util.concurrent.ExecutionException

/**
 * Grundkarte aus Kartendatei [store] und Stil [theme] — wie `TileRendererLayer`, aber ein Speicherfehler beendet nicht
 * die App. Dort bleibt der `MapWorkerPool` privat, und seine Threads haben kein `catch`; `DatabaseRenderer.executeJob`
 * fängt nur `Exception`, nicht `OutOfMemoryError`. Damit endete der Prozess und mit ihm eine laufende Aufzeichnung.
 *
 * Hier fehlt nach einem Speicherfehler nur die eine Kachel: Der Kachel-Cache im Speicher wird geleert (die Dateien auf
 * der Platte bleiben), [onMemoryError] meldet es, und nach [retryDelayMs] versucht die Karte die Kachel erneut.
 *
 * Scheitert schon das Laden des Stils, liefert Mapsforge für jede Kachel nichts und fordert pausenlos das nächste Bild
 * an. Darum: [onThemeError] meldet es, die Zeichen-Threads warten, und der Stil wird neu geladen — mit wachsender Pause.
 */
// Context7: Mapsforge (/mapsforge/mapsforge, 0.25.0) — Signaturen aus mapsforge-map-0.25.0-sources.jar: TileLayer
// (jobQueue, createJob, isTileStale), MapWorkerPool(TileCache, JobQueue, DatabaseRenderer, Layer).run/start/stop,
// DatabaseRenderer.executeJob/removeTileInProgress, RenderThemeFuture (Referenzzähler), TwoLevelTileCache.
internal class SafeTileLayer(
    tileCache: TileCache,
    private val store: MapDataStore,
    private val viewPosition: MapViewPosition,
    private val graphics: GraphicFactory,
    private val theme: XmlRenderTheme,
    private val retryDelayMs: Long = RETRY_DELAY_MS,
    private val hills: HillsRenderConfig? = null,
    private val prepareCanvas: (Canvas) -> Unit = {},
    private val onThemeError: (Throwable) -> Unit = {},
    private val onMemoryError: (OutOfMemoryError) -> Unit = {},
) : TileLayer<RendererJob>(tileCache, viewPosition, graphics.createMatrix(), false), Observer {
    private val renderer = SafeRenderer()
    private var workers: MapWorkerPool? = null
    @Volatile private var themeFuture: RenderThemeFuture? = null
    private var themeFailures = 0
    @Volatile private var closed = false

    @Synchronized
    override fun setDisplayModel(displayModel: DisplayModel?) {
        super.setDisplayModel(displayModel)
        if (displayModel == null) {
            workers?.stop()
            return
        }
        val future = RenderThemeFuture(graphics, theme, displayModel)
        themeFuture = future
        Thread(future, "map-theme").start()
        val pool = workers ?: run {
            val queue = TileQueue(displayModel)
            jobQueue = queue
            SafeWorkers(queue).also { workers = it }
        }
        pool.start()
    }

    override fun createJob(tile: Tile): RendererJob = RendererJob(tile, store, themeFuture, displayModel, 1f, isTransparent, false)

    override fun isTileStale(tile: Tile, bitmap: TileBitmap): Boolean = store.getDataTimestamp(tile) > bitmap.timestamp

    override fun onAdd() {
        workers?.start()
        tileCache.addObserver(this)
        super.onAdd()
    }

    override fun onRemove() {
        tileCache.removeObserver(this)
        super.onRemove()
    }

    /**
     * Zeichen-Threads beenden, danach Kacheln, Stil, Kartendatei und Symbole loslassen — in einem eigenen Thread, denn
     * `MapWorkerPool.stop` wartet bis zu 400 ms auf eine angefangene Kachel, dazu kommen bis zu 2000 Kachel-Dateien, und
     * beim Drehen ist das hier der Haupt-Faden. Nur die Kacheln im Speicher gehen sofort: Die nächste Karte braucht ihn.
     */
    override fun onDestroy() {
        super.onDestroy()
        closed = true
        purgeMemory()
        val release = Runnable {
            ignoreMemoryError { workers?.stop() }
            destroyTiles()
            ignoreMemoryError { themeFuture?.decrementRefCount() }
            ignoreMemoryError { store.close() }
            ignoreMemoryError { LoadedSymbols.forget() }
        }
        try {
            Thread(release, "map-teardown").start()
        } catch (_: OutOfMemoryError) { // kein Platz für einen weiteren Thread
            release.run()
        }
    }

    /** Zeichnen im Karten-Thread (`LayerManager`), ebenfalls ohne `catch`: Dieses Bild bleibt ohne Grundkarte, die App läuft. */
    override fun draw(boundingBox: BoundingBox, zoomLevel: Byte, canvas: Canvas, topLeftPoint: Point, rotation: Rotation) {
        try {
            prepareCanvas(canvas)
            super.draw(boundingBox, zoomLevel, canvas, topLeftPoint, rotation)
        } catch (e: OutOfMemoryError) {
            freeMemory(e)
            ignoreMemoryError { canvas.resetClip() } // Ausschnitt einer halb gezeichneten Kachel, sonst fehlten auch die Ebenen darüber
        }
    }

    /** Kacheln im Speicher freigeben; auf der Platte bleiben sie, darum baut sich die Karte schnell wieder auf. */
    private fun freeMemory(e: OutOfMemoryError) {
        purgeMemory()
        ignoreMemoryError { onMemoryError(e) }
    }

    private fun purgeMemory() = ignoreMemoryError { ((tileCache as? TwoLevelTileCache)?.firstLevelTileCache ?: tileCache).purge() }

    /** Einer nach dem anderen: Mapsforge bricht das Löschen ab, wenn eine Datei gerade in einem anderen Thread verschwindet. */
    private fun destroyTiles() = ignoreMemoryError { synchronized(tileCache) { tileCache.destroy() } }

    /** Ist der Speicher ganz voll, scheitert auch das Aufräumen; der nächste Speicherfehler versucht es erneut. */
    private inline fun ignoreMemoryError(action: () -> Unit) {
        try {
            action()
        } catch (_: OutOfMemoryError) {
        }
    }

    /** Zeichnet eine Kachel; bei einem Speicherfehler fehlt sie, bis die Karte sie nach der Pause neu anfordert. */
    private inner class SafeRenderer : DatabaseRenderer(store, graphics, tileCache, null, true, false, hills) {
        override fun executeJob(job: RendererJob): TileBitmap? = try {
            super.executeJob(job) ?: null.also { job.renderThemeFuture?.let { retryFailedTheme(it, job.displayModel) } }
        } catch (e: OutOfMemoryError) {
            removeTileInProgress(job.tile) // das übersprang executeJob
            freeMemory(e)
            pause(retryDelayMs)
            null
        } finally {
            // Erst nach dem Löschen fertig geworden: `put` hat den Kachel-Ordner neu angelegt, sonst bliebe er liegen.
            if (closed) destroyTiles()
        }
    }

    /** false, wenn die Karte dabei abgebaut wird. */
    private fun pause(ms: Long): Boolean = try {
        Thread.sleep(ms)
        true
    } catch (interrupted: InterruptedException) {
        Thread.currentThread().interrupt()
        false
    }

    /** Ist der Stil [failed] nicht zu laden: warten und ihn neu laden; andere Gründe für eine leere Kachel ändern nichts. */
    private fun retryFailedTheme(failed: RenderThemeFuture, displayModel: DisplayModel) {
        val cause = try {
            if (failed.isCancelled || !failed.isDone) return
            failed.get()
            return
        } catch (e: ExecutionException) {
            e.cause ?: e
        }
        if (themeFuture !== failed) return // ein anderer Thread hat ihn schon neu geladen
        val delay = synchronized(themeLock) { retryDelayMs shl themeFailures.coerceAtMost(MAX_THEME_DOUBLINGS) }
        if (cause is OutOfMemoryError) freeMemory(cause)
        if (!pause(delay)) return
        val next = synchronized(themeLock) {
            if (themeFuture !== failed) return
            themeFailures++
            RenderThemeFuture(graphics, theme, displayModel).also { themeFuture = it }
        }
        ignoreMemoryError { onThemeError(cause) }
        next.run() // hier statt in einem neuen Thread: Der wäre bei knappem Speicher der nächste Fehler
        failed.decrementRefCount()
    }

    private val themeLock = Any()

    /** Merkt sich die zuletzt vergebene Kachel: Scheitert die Vergabe, bliebe ihr Platz sonst für immer belegt. */
    private inner class TileQueue(displayModel: DisplayModel) : JobQueue<RendererJob>(viewPosition, displayModel) {
        private var last: RendererJob? = null

        override fun get(maxAssigned: Int): RendererJob? = super.get(maxAssigned).also { last = it }

        fun releaseLast() {
            last?.let(::remove)
            last = null
        }
    }

    /** Verteilt die Kacheln an die Zeichen-Threads; ein Speicherfehler dabei (kein neuer Thread) beendet ihn nicht. */
    private inner class SafeWorkers(private val queue: TileQueue) : MapWorkerPool(tileCache, queue, renderer, this@SafeTileLayer) {
        override fun run() {
            while (true) {
                try {
                    return super.run() // endet nur beim Abbau der Karte
                } catch (e: OutOfMemoryError) {
                    queue.releaseLast()
                    freeMemory(e)
                }
            }
        }
    }

    /** Neue Kachel im Cache. */
    override fun onChange() = requestRedraw()

    companion object {
        /** Pause nach einem Speicherfehler, damit die Karte nicht pausenlos dieselbe Kachel versucht. */
        const val RETRY_DELAY_MS = 1_000L

        /** Pause beim Stil höchstens 2^6 = 64-mal so lang (rund eine Minute). */
        private const val MAX_THEME_DOUBLINGS = 6
    }
}
