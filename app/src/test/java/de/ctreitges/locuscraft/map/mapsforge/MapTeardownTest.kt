package de.ctreitges.locuscraft.map.mapsforge

import android.Manifest
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.location.Location
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.location.LocationController
import de.ctreitges.locuscraft.map.MapCamera
import de.ctreitges.locuscraft.map.MapInfo
import de.ctreitges.locuscraft.map.MapPosition
import de.ctreitges.locuscraft.map.MapSource
import de.ctreitges.locuscraft.offline.PlaceMapFixture
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mapsforge.map.android.graphics.AndroidBitmap
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.rendertheme.ThemeCallback
import org.mapsforge.map.rendertheme.renderinstruction.RenderInstruction
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowStatFs
import java.io.File
import java.lang.ref.WeakReference
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

/**
 * TF-FIXES9 (Abnahme F23): Beim Zurückdrehen endete die App mit „cannot access an invalid/free'd bitmap here!“. Der
 * Abbau der Karte gab die Symbolbilder frei, während ein Zeichen-Thread sie noch malte. Hier läuft der echte
 * Kartenmotor mit einer echten kleinen Karte und einem Stil mit Symbolen; [Hold] hält seinen Zeichen-Thread mitten in
 * einer Kachel an, statt auf den unglücklichen Moment zu hoffen.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
class MapTeardownTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val here = GeoPoint(50.3356, 6.9475)
    private val source by lazy {
        val peaks = (-12..12).flatMap { y -> (-12..12).map { x -> PlaceMapFixture.Poi("natural=peak", null, here.lat + y * 0.002, here.lon + x * 0.003) } }
        folder.newFile("peak.png").writeBytes(Base64.getDecoder().decode(DOT))
        val theme = folder.newFile("style.xml").apply { writeText(STYLE) }
        MapSource.OpenAndroMaps(listOf(MapInfo(PlaceMapFixture.write(folder.newFile("eifel.map"), peaks), 0, null)), theme)
    }
    private val screen = Canvas(Bitmap.createBitmap(360, 640, Bitmap.Config.ARGB_8888))
    private val open = mutableListOf<Shown>()

    /** Jedes Symbolbild, das ein Stil geladen hat. */
    private val symbols = CopyOnWriteArrayList<WeakReference<Bitmap>>()

    /** Symbole, die schon freigegeben waren, als ein Zeichen-Thread sie für seine Kachel holte: Auf dem Handy endet die App beim Malen. */
    private val crashes = AtomicInteger()
    private lateinit var before: Set<Thread>

    @Before
    fun freshFix() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        val manager = shadowOf(app.getSystemService(LocationManager::class.java))
        manager.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        manager.setLastKnownLocation(
            LocationManager.GPS_PROVIDER,
            Location(LocationManager.GPS_PROVIDER).apply {
                latitude = here.lat
                longitude = here.lon
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            },
        )
        before = Thread.getAllStackTraces().keys.toSet()
    }

    @After
    fun closeAll() = open.toList().forEach {
        it.hold?.release()
        it.close()
    }

    /** Hält den Karten-Thread an, der als [nth]-ter hier vorbeikommt; wie beim Malen hilft kein `interrupt`. */
    private class Hold(private val nth: Int) {
        private val passed = AtomicInteger()
        private val arrived = CountDownLatch(1)
        private val go = CountDownLatch(1)
        val reached get() = arrived.count == 0L

        fun pass() {
            if (passed.incrementAndGet() != nth) return
            arrived.countDown()
            var interrupted = false
            while (go.count > 0) {
                try {
                    go.await()
                } catch (_: InterruptedException) {
                    interrupted = true
                }
            }
            if (interrupted) Thread.currentThread().interrupt()
        }

        fun release() = go.countDown()
    }

    /** Symbolbild des Stils: Mapsforge zählt es im Zeichen-Thread hoch, wenn es die Symbole einer Kachel sammelt; danach malt es sie. */
    private inner class Symbol(private val pixels: Bitmap, private val hold: Hold?, private val painted: AtomicInteger) : AndroidBitmap(pixels) {
        override fun incrementRefCount() {
            super.incrementRefCount()
            hold?.pass()
            if (pixels.isRecycled) crashes.incrementAndGet()
            painted.incrementAndGet()
        }

        override fun destroyBitmap() { // wie AndroidResourceBitmap: die Bildpunkte gehören der Tabelle aller Symbole
            bitmap = null
        }
    }

    /** Eine Karte auf dem Bildschirm; [hold] hält ihren Zeichen-Thread an, mit [inTheme] den Thread, der den Stil lädt. */
    private inner class Shown(val hold: Hold? = null, inTheme: Boolean = false, following: Boolean = false) {
        private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        private val location: LocationController
        val engine = MapsforgeEngine(activity.get(), MapsforgeStage.ICON_PX, 72f)
        val view = engine.view as GestureMapView
        val painted = AtomicInteger()

        init {
            view.model.displayModel.setFixedTileSize(256)
            view.model.displayModel.themeCallback = object : ThemeCallback {
                override fun getColor(origin: RenderInstruction?, color: Int) = color
                override fun getBitmap(bitmap: org.mapsforge.core.graphics.Bitmap): org.mapsforge.core.graphics.Bitmap {
                    val pixels = AndroidGraphicFactory.getBitmap(bitmap)
                    symbols += WeakReference(pixels)
                    if (inTheme) hold?.pass()
                    return Symbol(pixels, hold.takeIf { !inTheme }, painted)
                }
            }
            location = LocationController(activity.get(), engine, Bundle().apply { putBoolean(LocationController.KEY_FOLLOWING, following) }) { null }
            MapCamera(activity.get(), engine, location).showMap(source, false, MapPosition(here, 14.0))
            activity.get().setContentView(view)
            location.setStarted(true)
            location.refreshAccess()
            idle()
            assertEquals("folgt", following, location.following)
            open += this
        }

        fun draw() {
            idle()
            view.draw(screen)
        }

        /** Zeichnet wie der Bildschirm weiter, bis [done]; höchstens 20 Sekunden. */
        fun drawUntil(what: String, done: () -> Boolean) = waitUntil(what) { draw(); done() }

        /** Wie `MainActivity.onStop` und `onDestroy`; liefert, wie lange der Abbau den Haupt-Faden aufhielt (ms). */
        fun close(): Long {
            open -= this
            location.setStarted(false)
            val start = System.nanoTime()
            engine.onDestroy()
            val ms = (System.nanoTime() - start) / 1_000_000
            activity.pause().stop().destroy()
            return ms
        }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 20_000_000_000
        while (!condition()) {
            assertTrue(what, System.nanoTime() < end)
            Thread.sleep(5)
        }
    }

    private fun freed() = symbols.count { it.get()?.isRecycled == true }

    /** Threads der Karten, die noch laufen: Karten-Thread, Fahrten, Stil und Abbau, Zeichen-Threads. */
    private fun running() = Thread.getAllStackTraces().filterKeys { it.isAlive && it !in before && MAP_THREAD.matches(it.name) }
        .map { (thread, stack) -> "${thread.name}: ${stack.take(4).joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}" }}" }

    /** Ein Abbau im Hintergrund ist durch: Erst danach zeigt sich, was er freigegeben hat. */
    private fun awaitTeardown() = waitUntil("Abbau fertig") { running().none { it.startsWith("map-teardown") } }

    private fun assertNoThreadLeft() {
        val end = System.nanoTime() + 10_000_000_000
        while (running().isNotEmpty() && System.nanoTime() < end) {
            idle()
            Thread.sleep(20)
        }
        assertEquals("Karten-Threads nach dem Abbau", emptyList<String>(), running())
    }

    /** F23: drehen, während eine Kachel gemalt wird. */
    @Test
    fun noSymbolIsFreedWhileATileIsPainted() {
        val painting = Hold(5)
        val map = Shown(painting)
        map.drawUntil("eine Kachel wird gemalt") { painting.reached }
        map.close()
        awaitTeardown()
        assertEquals("freigegebene Symbolbilder, während eine Kachel gemalt wird", 0, freed())
        painting.release()
        assertNoThreadLeft()
        assertEquals("Abstürze beim Malen", 0, crashes.get())
    }

    /** Der Abbau wartete je bis zu 200 ms auf die angefangene Kachel, und das im Haupt-Faden: Das Drehen stockte. */
    @Test
    fun turningDoesNotWaitForTheTileBeingPainted() {
        val blocked = List(3) {
            val painting = Hold(1)
            val map = Shown(painting)
            map.drawUntil("eine Kachel wird gemalt") { painting.reached }
            map.close().also { painting.release() }
        }
        // Der kürzeste Abbau: unabhängig davon, wie ausgelastet der Rechner ist. Mapsforge wartet je Runde 100 ms.
        assertTrue("Haupt-Faden wartet beim Abbau: $blocked ms", blocked.min() < 100)
    }

    /** Die neue Karte (oder „Track als Bild“) nutzt dieselben Bilder: Der Abbau der alten darf sie ihr nicht nehmen. */
    @Test
    fun closingOneMapLeavesTheSymbolsOfAnother() {
        val old = Shown()
        old.drawUntil("alte Karte malt") { old.painted.get() > 0 }
        val painting = Hold(5)
        val new = Shown(painting)
        new.drawUntil("neue Karte malt") { painting.reached }
        old.close()
        awaitTeardown()
        assertEquals("freigegebene Symbolbilder der neuen Karte", 0, freed())
        painting.release()
        val before = new.painted.get()
        new.drawUntil("neue Karte malt weiter") { new.painted.get() > before }
        assertEquals("Abstürze beim Malen", 0, crashes.get())
    }

    /** Beim Drehen räumt die alte Karte ihre Kacheln erst weg, wenn die neue schon welche ablegt: Die müssen bleiben. */
    @Test
    fun theOldMapDeletesOnlyItsOwnTiles() {
        ShadowStatFs.registerStats(app.cacheDir, 1_000_000, 1_000_000, 1_000_000) // sonst ist kein Platz für Kachel-Dateien
        fun folders() = app.cacheDir.listFiles { f -> f.name.startsWith(MapsforgeTheme.CACHE_PREFIX) }.orEmpty().toSet()
        fun File.tiles() = walk().count { it.name.endsWith(".tile") }
        val old = Shown()
        old.drawUntil("Kacheln der alten Karte") { folders().any { it.tiles() > 0 } }
        val oldFolder = folders().single()
        val new = Shown()
        new.drawUntil("Kacheln der neuen Karte in einem eigenen Ordner") { (folders() - oldFolder).any { it.tiles() > 0 } }
        val newFolder = (folders() - oldFolder).single()
        old.close()
        waitUntil("Ordner der alten Karte gelöscht") { !oldFolder.exists() }
        awaitTeardown()
        assertTrue("Kacheln der neuen Karte bleiben", newFolder.tiles() > 0)
        new.close()
        waitUntil("Ordner der neuen Karte gelöscht: ${folders()}") { folders().isEmpty() }
    }

    /**
     * 48-mal drehen, je 16-mal während der Stil lädt (0,4 s), die erste Kachel entsteht (0,8 s) und schon Kacheln da
     * sind (1,2 s) — ohne Wartezeit: Der Thread steht genau dort. Er malt erst weiter, wenn die nächste Karte auch malt.
     * Die eine Hälfte mit „Folgen an“, die andere mit „Folgen aus“.
     */
    @Test
    fun turningTheDevice48TimesNeitherCrashesNorBlocksNorLeaks() {
        val maps = mutableListOf<WeakReference<GestureMapView>>()
        val blocked = mutableListOf<Long>()
        var previous: Hold? = null
        repeat(48) { i ->
            val hold = Hold(if (i % 3 == 2) 40 else 1)
            val map = Shown(hold, inTheme = i % 3 == 0, following = i % 2 == 0)
            maps += WeakReference(map.view)
            map.drawUntil("Karte $i arbeitet") { hold.reached }
            previous?.release()
            blocked += map.close()
            assertEquals("freigegebene Symbolbilder nach Karte $i", 0, freed())
            previous = hold
        }
        val last = Shown()
        previous?.release()
        last.drawUntil("die letzte Karte ist zu sehen") { last.painted.get() > 100 && last.view.model.frameBufferModel.mapPosition != null }
        awaitTeardown()
        assertEquals("freigegebene Symbolbilder nach 48 Karten", 0, freed())
        assertEquals("Abstürze beim Malen", 0, crashes.get())
        println("Haupt-Faden beim Abbau: ${blocked.sorted()} ms")
        assertTrue("Haupt-Faden wartet beim Abbau: ${blocked.sorted()} ms", blocked.sorted()[blocked.size / 2] < 100)

        last.close()
        assertNoThreadLeft()
        assertEquals("49 Karten luden ihren Stil", 49, symbols.size)
        waitUntil("Bilder im Speicher: ${symbols.count { it.get() != null }}, Karten: ${maps.count { it.get() != null }}") {
            System.gc()
            idle()
            symbols.all { it.get() == null } && maps.count { it.get() != null } <= 1
        }
    }

    /**
     * Mitten in einer Zoom-Fahrt gedreht, ehe der Karten-Thread (`LayerManager`) sein erstes Bild hat: Er wartete auf das
     * Ende einer Fahrt, die niemand mehr beendet, zeichnete für immer weiter und hielt die alte Activity fest.
     */
    @Test
    fun turningDuringAZoomLeavesNoThreadBehind() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val engine = MapsforgeEngine(activity.get(), MapsforgeStage.ICON_PX, 72f)
        val view = engine.view as GestureMapView
        synchronized(view.layerManager) { // so lange schläft er: Er kommt erst nach dem Abbau zum Zeichnen
            engine.showMap(source, {}, {})
            activity.get().setContentView(view)
            idle()
            engine.moveTo(here, 14.0)
            engine.zoomBy(2)
            assertTrue("die Fahrt läuft", view.model.mapViewPosition.animationInProgress())
            engine.onDestroy()
        }
        activity.pause().stop().destroy()
        assertNoThreadLeft()
    }

    private companion object {
        val MAP_THREAD = Regex("LayerManager|Animator|map-.*|pool-.*")

        const val STYLE = """<?xml version="1.0" encoding="UTF-8"?>
<rendertheme xmlns="http://mapsforge.org/renderTheme" version="5" map-background="#ffffff">
  <rule e="node" k="natural" v="peak"><symbol src="file:peak.png" symbol-width="8" symbol-height="8"/></rule>
</rendertheme>"""

        /** 8 × 8 Bildpunkte in einer Farbe als PNG, mit gültigen Prüfsummen: Die echte Grafik der CI lehnt es sonst ab. */
        const val DOT = "iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAYAAADED76LAAAAEklEQVR42mPgjw74jw8zjAwFAISwbkFsAKzgAAAAAElFTkSuQmCC"
    }
}
