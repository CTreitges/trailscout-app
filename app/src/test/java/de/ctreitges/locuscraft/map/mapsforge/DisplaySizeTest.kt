package de.ctreitges.locuscraft.map.mapsforge

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.map.MapInfo
import de.ctreitges.locuscraft.map.MapPosition
import de.ctreitges.locuscraft.map.MapSource
import de.ctreitges.locuscraft.offline.PlaceMapFixture
import de.ctreitges.locuscraft.share.GeoBox
import de.ctreitges.locuscraft.track.GeoPoint
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mapsforge.core.util.MercatorProjection
import org.mapsforge.map.android.graphics.AndroidBitmap
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.android.graphics.AndroidTileBitmap
import org.mapsforge.map.rendertheme.ThemeCallback
import org.mapsforge.map.rendertheme.renderinstruction.RenderInstruction
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowStatFs
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import java.io.File
import java.lang.ref.SoftReference
import java.util.concurrent.CountDownLatch
import kotlin.math.ln

/**
 * TF-FIXES10 (Abnahme F25): Nach geänderter Anzeigegröße setzte sich die Karte aus falsch großen Kacheln zusammen. Hier
 * malt der echte Kartenmotor eine kleine Karte, dann stellt der Test die Anzeigegröße um und vergleicht Bildpunkte:
 * Kachelgröße, Ausschnitt und Zoomstufe sind gleich, also muss auch das Bild gleich sein.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w240dp-h320dp-480dpi")
// Context7: Robolectric GraphicsMode — NATIVE zeichnet echt (Skia); nur dort rechnet Canvas.drawBitmap die Dichte um.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DisplaySizeTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val here = GeoPoint(50.3356, 6.9475)
    private val source by lazy {
        // Mitten in der Kachel: Ein Symbol auf der Kachelgrenze lässt Mapsforge je nach Reihenfolge seiner Zeichen-Threads weg.
        val map = MercatorProjection.getMapSize(ZOOM.toByte(), TILE)
        fun middles(tile: Int) = (tile - 4..tile + 4).flatMap { listOf(it * TILE + TILE * 0.25, it * TILE + TILE * 0.75) }
        val peaks = middles(MercatorProjection.latitudeToTileY(here.lat, ZOOM.toByte())).flatMap { y ->
            middles(MercatorProjection.longitudeToTileX(here.lon, ZOOM.toByte())).map { x ->
                PlaceMapFixture.Poi("natural=peak", null, MercatorProjection.pixelYToLatitude(y, map), MercatorProjection.pixelXToLongitude(x, map))
            }
        }
        val dot = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        folder.newFile("peak.png").outputStream().use { dot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val theme = folder.newFile("style.xml").apply { writeText(STYLE) }
        MapSource.OpenAndroMaps(listOf(MapInfo(PlaceMapFixture.write(folder.newFile("eifel.map"), peaks), 0, null)), theme)
    }
    private val open = mutableListOf<Shown>()
    private var dpi = 0
    private var densityBefore = 0

    @Before
    fun roomForTiles() {
        densityBefore = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).density
        tileStock.clear() // nur Bilder aus diesem Test, sonst hinge das Ergebnis an der Reihenfolge
        bufferStock.clear()
        ShadowStatFs.registerStats(app.cacheDir, 1_000_000, 1_000_000, 1_000_000) // sonst ist kein Platz für Kachel-Dateien
    }

    @After
    fun closeAll() {
        open.toList().forEach { it.close() }
        setDefaultDensity(densityBefore)
    }

    /** Wie Android, wenn man die Anzeigegröße umstellt: neue Dichte für die Oberfläche und für jedes neue Bild; der Prozess läuft weiter. */
    private fun displaySize(dpi: Int) {
        this.dpi = dpi
        RuntimeEnvironment.setQualifiers("+${dpi}dpi")
        setDefaultDensity(dpi)
    }

    /** `ActivityThread` ruft das bei neuer Dichte auf; für Apps ist es verborgen. */
    private fun setDefaultDensity(dpi: Int) =
        ReflectionHelpers.callStaticMethod<Unit>(Bitmap::class.java, "setDefaultDensity", ClassParameter.from(Int::class.javaPrimitiveType, dpi))

    /** Mapsforges Vorrat weggeworfener Kachelbilder je Größe: Daraus macht es die nächsten Kacheln. Gilt für den ganzen Prozess. */
    private val tileStock = ReflectionHelpers.getStaticField<MutableMap<Int, Set<SoftReference<Bitmap>>>>(AndroidTileBitmap::class.java, "reusableTileBitmaps")

    /** Dasselbe für die Bilder, in denen Mapsforge die ganze Karte zusammensetzt. */
    private val bufferStock = ReflectionHelpers.getStaticField<MutableSet<SoftReference<Bitmap>>>(AndroidBitmap::class.java, "REUSABLE_BITMAPS")

    /** Festgehalten, damit die Speicherbereinigung den Vorrat nicht mitten im Test leert. */
    private fun oldTileImages() = synchronized(tileStock) { tileStock.values.flatten().mapNotNull { it.get() } }

    private fun mapThreads() = Thread.getAllStackTraces().keys.count { it.name.startsWith("LayerManager") }

    /** Eine langsame Kachel: Ihr Zeichen-Thread bleibt beim ersten Symbol stehen, bis [go]; `interrupt` hilft wie beim Malen nicht. */
    private class SlowTile {
        private val arrived = CountDownLatch(1)
        private val go = CountDownLatch(1)
        @Volatile private var painter: Thread? = null
        val reached get() = arrived.count == 0L

        fun pass() {
            synchronized(this) { if (painter != null) return else painter = Thread.currentThread() }
            arrived.countDown()
            while (go.count > 0) {
                try {
                    go.await()
                } catch (_: InterruptedException) {
                }
            }
        }

        /** Malt zu Ende und wartet darauf. */
        fun finish() {
            go.countDown()
            painter?.join(20_000)
        }
    }

    /** Eine Karte bei der eingestellten Anzeigegröße, [WIDTH] × [HEIGHT] Bildpunkte, Mapsforge-Stufe [ZOOM]. */
    private inner class Shown(val slow: SlowTile? = null) {
        private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        private val engine = MapsforgeEngine(activity.get(), MapsforgeStage.ICON_PX, 72f)
        private val view = engine.view as GestureMapView
        private val screen = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)

        init {
            view.model.displayModel.setFixedTileSize(TILE)
            if (slow != null) {
                view.model.displayModel.themeCallback = object : ThemeCallback {
                    override fun getColor(origin: RenderInstruction?, color: Int) = color
                    override fun getBitmap(bitmap: org.mapsforge.core.graphics.Bitmap) = object : AndroidBitmap(AndroidGraphicFactory.getBitmap(bitmap)) {
                        override fun incrementRefCount() {
                            super.incrementRefCount()
                            slow.pass()
                        }
                    }
                }
            }
            engine.setPosition(MapPosition(here, ZOOM - ln(512.0 * dpi / 160 / TILE) / ln(2.0), 0.0))
            engine.showMap(source, {}, {})
            activity.get().setContentView(view, ViewGroup.LayoutParams(WIDTH, HEIGHT))
            open += this
        }

        /** Was gerade auf dem Bildschirm steht. */
        fun picture(): IntArray {
            shadowOf(Looper.getMainLooper()).idle()
            view.draw(Canvas(screen))
            return IntArray(WIDTH * HEIGHT).also { screen.getPixels(it, 0, WIDTH, 0, 0, WIDTH, HEIGHT) }
        }

        /** Das fertige Bild: überall Karte, dazu die roten Gipfel. */
        fun complete(): IntArray {
            var last = picture()
            waitUntil({ "Karte fertig: ${last.report()}" }) { last = picture(); last.withoutMap() == 0 && last.count { it == Color.RED } > 100 }
            return last
        }

        /** Zeichnet wie der Bildschirm weiter, bis die Karte aussieht wie [expected]. */
        fun assertShows(what: String, expected: IntArray) {
            var last = picture()
            waitUntil({ "$what: ${last.indices.count { last[it] != expected[it] }} Bildpunkte anders, ${last.report()}" }) {
                last = picture()
                last contentEquals expected
            }
        }

        fun close() {
            open -= this
            engine.onDestroy()
            activity.pause().stop().destroy()
        }
    }

    private fun IntArray.withoutMap() = count { it in NO_MAP }
    private fun IntArray.report() = "${withoutMap()} von $size ohne Karte, ${count { it == Color.RED }} rot"

    private fun waitUntil(what: () -> String, condition: () -> Boolean) {
        val end = System.nanoTime() + 20_000_000_000
        while (!condition()) {
            assertTrue(what(), System.nanoTime() < end)
            Thread.sleep(20)
        }
    }

    private fun folders() = app.cacheDir.listFiles { f -> f.name.startsWith(MapsforgeTheme.CACHE_PREFIX) }.orEmpty().toSet()
    private fun File.tiles() = walk().count { it.name.endsWith(".tile") }

    /** Karte bei [before], dann Anzeigegröße [after] und neue Karte, während ein Ordner mit alten Kacheln noch daliegt. */
    private fun assertSameMap(before: Int, after: Int) {
        displaySize(before)
        val old = Shown()
        val expected = old.complete()
        val oldTiles = folders().single()
        val leaving = Shown().apply { complete() } // steht für den Ordner, der im Hintergrund noch gelöscht wird
        val threads = mapThreads()
        old.close()
        waitUntil({ "alte Karte abgebaut" }) { mapThreads() < threads }
        bufferStock.clear() // auf dem Handy ist die Kartenfläche danach anders hoch, der alte Puffer passt nicht mehr
        val oldImages = oldTileImages()
        assertTrue("Kachelbilder der alten Karte: ${oldImages.map { it.density }}", oldImages.count { it.density == before } >= 4)

        displaySize(after)
        Shown().assertShows("Karte nach $before auf $after dpi", expected)

        assertTrue("die neue Karte malt in alte Kachelbilder", !oldTileImages().containsAll(oldImages))
        assertTrue("alte Kacheln liegen noch da", (folders() - oldTiles).any { it.tiles() > 0 })
        leaving.close()
    }

    /** Vorher waren die Kacheln zu klein, dazwischen blieben helle Streifen. */
    @Test
    fun smallerDisplaySizeLeavesNoGaps() = assertSameMap(480, 420)

    /** Vorher waren die Kacheln zu groß und verdeckten einander. */
    @Test
    fun largerDisplaySizeKeepsEveryTileInPlace() = assertSameMap(420, 540)

    /** „Track als Bild“ malt aus denselben wiederverwendeten Kacheln. */
    @Test
    fun trackImageIsTheSameAtEveryDisplaySize() {
        fun image(): IntArray = runBlocking {
            val image = checkNotNull(MapsforgeSnapshot.image(app, source, GeoBox(50.33, 6.94, 50.341, 6.955))) { "kein Kartenbild" }
            IntArray(image.bitmap.width * image.bitmap.height).also { image.bitmap.getPixels(it, 0, image.bitmap.width, 0, 0, image.bitmap.width, image.bitmap.height) }
        }
        displaySize(480)
        val expected = image()
        assertTrue("Gipfel im Bild", expected.count { it == Color.RED } > 100)
        val oldImages = oldTileImages()
        displaySize(420)
        val now = image()
        assertEquals("Bildpunkte anders", 0, now.indices.count { now[it] != expected[it] })
        assertTrue("Kachelbilder mit alter Dichte: ${oldImages.map { it.density }}", oldImages.any { it.density == 480 })
    }

    /**
     * Mehrmals hin und her: Am Ende liegt nur der Zwischenspeicher der sichtbaren Karte da. Jede alte Karte malt beim
     * Umstellen noch an einer Kachel und wird erst fertig, wenn ihr Ordner gelöscht und die nächste Karte schon da ist.
     */
    @Test
    fun switchingBackAndForthLeavesOneTileFolder() {
        File(app.cacheDir, "${MapsforgeTheme.CACHE_PREFIX}killed/15").mkdirs() // Rest eines Prozesses, den Android beendet hat
        var leaving: Pair<SlowTile, File>? = null
        for (dpi in listOf(480, 420, 480, 420)) {
            displaySize(dpi)
            val before = folders()
            val slow = SlowTile()
            val map = Shown(slow)
            waitUntil({ "eine Kachel wird gemalt" }) { map.picture(); slow.reached }
            val own = (folders() - before).single()
            leaving?.first?.finish()
            map.close()
            waitUntil({ "Ordner der alten Karte gelöscht" }) { !own.exists() }
            leaving = slow to own
        }
        displaySize(480)
        Shown().complete()
        leaving?.first?.finish()
        waitUntil({ "Zwischenspeicher: ${folders().map { "${it.name} mit ${it.tiles()} Kacheln" }}" }) { folders().size == 1 }
        assertTrue("Kacheln der sichtbaren Karte", folders().single().let { it != leaving?.second && it.tiles() > 0 })
    }

    private companion object {
        const val WIDTH = 360
        const val HEIGHT = 480
        const val TILE = 256
        const val ZOOM = 15

        /** Hintergrund der Kartenansicht, hier fehlt eine Kachel; im Kartenbild mit 16 Bit Farbtiefe ist er etwas heller. */
        val NO_MAP = setOf(0xFFEEEEEE.toInt(), 0xFFEFEFEF.toInt())

        const val STYLE = """<?xml version="1.0" encoding="UTF-8"?>
<rendertheme xmlns="http://mapsforge.org/renderTheme" version="5" map-background="#ffffff">
  <rule e="node" k="natural" v="peak"><symbol src="file:peak.png" symbol-width="8" symbol-height="8"/></rule>
</rendertheme>"""
    }
}
