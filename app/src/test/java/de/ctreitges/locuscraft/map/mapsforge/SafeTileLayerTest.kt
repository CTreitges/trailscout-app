package de.ctreitges.locuscraft.map.mapsforge

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mapsforge.core.graphics.Canvas
import org.mapsforge.core.graphics.GraphicFactory
import org.mapsforge.core.graphics.TileBitmap
import org.mapsforge.core.model.BoundingBox
import org.mapsforge.core.model.LatLong
import org.mapsforge.core.model.MapPosition
import org.mapsforge.core.model.Point
import org.mapsforge.core.model.Rotation
import org.mapsforge.core.model.Tile
import org.mapsforge.core.util.MercatorProjection
import org.mapsforge.map.datastore.MapDataStore
import org.mapsforge.map.datastore.MapReadResult
import org.mapsforge.map.layer.cache.InMemoryTileCache
import org.mapsforge.map.layer.cache.TileCache
import org.mapsforge.map.layer.queue.Job
import org.mapsforge.map.layer.renderer.RendererJob
import org.mapsforge.map.model.DisplayModel
import org.mapsforge.map.model.MapViewPosition
import org.mapsforge.map.rendertheme.XmlRenderTheme
import java.lang.reflect.Proxy
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * TF-MAPCORE V5: Ein Speicherfehler in den Karten-Threads von Mapsforge (`MapWorkerPool`, ohne `catch`) beendete die
 * App samt laufender Aufzeichnung. Auf Android beendet jeder nicht gefangene Fehler eines Threads den Prozess; hier
 * zählt der Standard-Fänger solche Fehler. Echte Mapsforge-Threads, Warteschlange und Cache, nur ohne Android-Grafik.
 */
class SafeTileLayerTest {
    private val uncaught = CopyOnWriteArrayList<Throwable>()
    private val previous = Thread.getDefaultUncaughtExceptionHandler()
    private val displayModel = DisplayModel()
    private val position = MapViewPosition(displayModel)
    private val memoryErrors = AtomicInteger()

    /** So oft wurde begonnen, eine Kachel zu zeichnen. */
    private val attempts = AtomicInteger()
    private var layer: SafeTileLayer? = null

    @Before
    fun setUp() {
        Thread.setDefaultUncaughtExceptionHandler { _, e -> uncaught += e }
        position.setMapPosition(MapPosition(CENTER, ZOOM), false)
    }

    @After
    fun tearDown() {
        layer?.setDisplayModel(null)
        position.destroy()
        Thread.setDefaultUncaughtExceptionHandler(previous)
    }

    /** Attrappe: jede Methode liefert nichts bzw. 0, außer [answer] kennt sie. */
    private inline fun <reified T> fake(crossinline answer: (String) -> Any? = { null }): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { self, method, args ->
            when (method.name) {
                "hashCode" -> System.identityHashCode(self)
                "equals" -> self === args[0]
                else -> answer(method.name) ?: when (method.returnType) {
                    Boolean::class.javaPrimitiveType -> false
                    Int::class.javaPrimitiveType -> 0
                    Long::class.javaPrimitiveType -> 0L
                    Float::class.javaPrimitiveType -> 0f
                    else -> null
                }
            }
        } as T

    private val graphics = fake<GraphicFactory> { name ->
        if (name == "createCanvas") {
            attempts.incrementAndGet()
            throw OutOfMemoryError("Kachel")
        }
        null
    }

    private object EmptyStore : MapDataStore() {
        override fun boundingBox() = BoundingBox(47.0, 5.0, 55.0, 15.0)
        override fun close() = Unit
        override fun getDataTimestamp(tile: Tile) = 0L
        override fun readMapData(tile: Tile): MapReadResult? = null
        override fun readPoiData(tile: Tile): MapReadResult? = null
        override fun startPosition() = CENTER
        override fun startZoomLevel() = ZOOM
        override fun supportsTile(tile: Tile) = true
        override fun supportsFullTile(tile: Tile) = true
        override fun supportsArea(box: BoundingBox, zoom: Byte) = true
        override fun supportsFullArea(box: BoundingBox, zoom: Byte) = true
    }

    private fun start(cache: TileCache): SafeTileLayer =
        SafeTileLayer(cache, EmptyStore, position, graphics, fake<XmlRenderTheme>(), retryDelayMs = 20) { memoryErrors.incrementAndGet() }
            .also { it.setDisplayModel(displayModel); layer = it }

    /** Zeichnet die Karte wie der LayerManager; fordert dabei die fehlenden Kacheln an. */
    private fun SafeTileLayer.drawOnce() {
        val size = MercatorProjection.getMapSize(ZOOM, displayModel.tileSize)
        val topLeft = Point(MercatorProjection.longitudeToPixelX(CENTER.longitude, size), MercatorProjection.latitudeToPixelY(CENTER.latitude, size))
        draw(BoundingBox(50.33, 6.94, 50.34, 6.95), ZOOM, fake<Canvas>(), topLeft, Rotation.NULL_ROTATION)
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!condition()) {
            assertTrue("$what (nicht gefangen: $uncaught, Versuche: ${attempts.get()})", System.nanoTime() < end)
            Thread.sleep(5)
        }
    }

    @Test
    fun outOfMemoryWhileRenderingATileDoesNotEndTheApp() {
        val layer = start(InMemoryTileCache(8))
        layer.drawOnce()
        waitUntil("Kachel versucht") { attempts.get() > 0 }
        waitUntil("Speicherfehler gemeldet oder nicht gefangen") { memoryErrors.get() > 0 || uncaught.isNotEmpty() }
        assertEquals(emptyList<Throwable>(), uncaught)
        // Die Karte lebt weiter: der nächste Aufbau versucht die Kachel erneut.
        val before = attempts.get()
        waitUntil("erneuter Versuch") { layer.drawOnce(); attempts.get() > before + 3 }
        assertEquals(emptyList<Throwable>(), uncaught)
    }

    @Test
    fun outOfMemoryFreesTheTilesInMemory() {
        val cache = InMemoryTileCache(8)
        val layer = start(cache)
        val other = RendererJob(Tile(1, 1, 5, displayModel.tileSize), EmptyStore, null, displayModel, 1f, false, false)
        cache.put(other, fake<TileBitmap>())
        assertTrue(cache.containsKey(other))
        layer.drawOnce()
        waitUntil("Speicher freigegeben") { !cache.containsKey(other) }
        assertEquals(emptyList<Throwable>(), uncaught)
    }

    @Test
    fun outOfMemoryWhileDrawingTheMapSkipsOnlyThisFrame() {
        val full = InMemoryTileCache(8)
        var fail = true
        val cache = object : TileCache by full {
            override fun setWorkingSet(workingSet: Set<Job>) {
                if (fail) throw OutOfMemoryError("Bild")
                full.setWorkingSet(workingSet)
            }
        }
        val layer = start(cache)
        layer.drawOnce() // wirft nicht
        assertEquals(1, memoryErrors.get())
        fail = false
        layer.drawOnce()
        waitUntil("Kacheln wieder angefordert") { attempts.get() > 0 }
    }

    /** Mengentest mit echter Karte: Ist der Speicher ganz voll, scheitert auch das Freigeben, im Bild wie im Zeichen-Thread. */
    @Test
    fun outOfMemoryWhileFreeingMemoryDoesNotEndTheApp() {
        val full = InMemoryTileCache(8)
        val purges = AtomicInteger()
        var failDraw = true
        val cache = object : TileCache by full {
            override fun setWorkingSet(workingSet: Set<Job>) {
                if (failDraw) throw OutOfMemoryError("Bild")
                full.setWorkingSet(workingSet)
            }

            override fun purge() {
                purges.incrementAndGet()
                throw OutOfMemoryError("Freigeben")
            }
        }
        val layer = start(cache)
        layer.drawOnce() // wirft nicht
        assertEquals(1, purges.get())
        failDraw = false
        waitUntil("Zeichen-Thread gibt frei") { layer.drawOnce(); purges.get() > 3 || uncaught.isNotEmpty() }
        assertEquals(emptyList<Throwable>(), uncaught)
        assertTrue("trotzdem gemeldet", memoryErrors.get() > 0)
    }

    /** Auch der Verteiler-Thread des Pools kann scheitern, etwa wenn kein weiterer Thread mehr entsteht. */
    @Test
    fun outOfMemoryWhileHandingOutTilesKeepsTheMapAlive() {
        val full = InMemoryTileCache(8)
        val failures = AtomicInteger(1)
        val cache = object : TileCache by full {
            override fun containsKey(key: Job): Boolean {
                val dispatcher = Thread.currentThread().stackTrace.any { it.className.endsWith("MapWorkerPool") }
                if (dispatcher && failures.getAndDecrement() > 0) throw OutOfMemoryError("Thread")
                return full.containsKey(key)
            }
        }
        val layer = start(cache)
        layer.drawOnce()
        waitUntil("Kacheln danach versucht") { layer.drawOnce(); attempts.get() > 0 }
        assertEquals(emptyList<Throwable>(), uncaught)
    }

    /** Der Stil passte nicht in den Speicher: Die Karte zeichnete ohne Pause neu (127 Bilder in 4 s) und blieb leer. */
    @Test
    fun failedThemeIsRetriedWithGrowingPauses() {
        val broken = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(XmlRenderTheme::class.java)) { self, method, args ->
            when (method.name) {
                "hashCode" -> System.identityHashCode(self)
                "equals" -> self === args[0]
                else -> throw OutOfMemoryError("Stil")
            }
        } as XmlRenderTheme
        val errors = CopyOnWriteArrayList<Throwable>()
        val l = SafeTileLayer(InMemoryTileCache(8), EmptyStore, position, fake<GraphicFactory>(), broken, retryDelayMs = 50, onThemeError = { errors += it })
            .also { it.setDisplayModel(displayModel); layer = it }
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
        while (System.nanoTime() < end) {
            l.drawOnce()
            Thread.sleep(5)
        }
        assertEquals(emptyList<Throwable>(), uncaught)
        assertTrue("gemeldet: $errors", errors.size in 2..6)
    }

    private companion object {
        val CENTER = LatLong(50.3356, 6.9475)
        const val ZOOM: Byte = 16
    }
}
