package de.ctreitges.locuscraft.io

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.library.AppDatabase
import de.ctreitges.locuscraft.map.MapImage
import de.ctreitges.locuscraft.map.MapKind
import de.ctreitges.locuscraft.share.ImagePoint
import de.ctreitges.locuscraft.share.PngChunks
import de.ctreitges.locuscraft.share.TrackImage
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.track.Elevation
import de.ctreitges.locuscraft.track.ElevationSample
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Echtes PNG aus der Datenbank (ohne Karte: Linie auf neutralem Grund): Größe, Ablage in `cache/export/`, keine
 * Metadaten-Chunks; ohne Höhen ohne Profil-Streifen.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
// Context7: Robolectric GraphicsMode — NATIVE zeichnet echt (Skia), Bitmap.compress liefert eine echte PNG.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TrackImageMakerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = AppDatabase.build(context, "track-image-test.db")
    private val lib = db.libraryDao()
    private val maker = TrackImageMaker(context, lib) { null }

    @After
    fun close() {
        db.close()
        context.deleteDatabase("track-image-test.db")
    }

    private fun track(withHeights: Boolean): Long = runBlocking {
        val id = lib.insertTrack(TrackEntity(name = "Runde: Eifel/Ahr", startedAtMillis = 1_764_600_000_000))
        lib.insertTrackPoints(
            (0..200).map { i ->
                TrackPointEntity(
                    trackId = id,
                    lat = 50.30 + i * 0.0002,
                    lon = 6.90 + (i % 50) * 0.0003,
                    timeMillis = 1_764_600_000_000 + i * 10_000L,
                    altitudeM = if (withHeights) 400.0 + i else null,
                    segment = if (i < 120) 0 else 1,
                )
            },
        )
        id
    }

    private fun make(id: Long) = runBlocking {
        maker.make(id) { t -> Elevation.profile(lib.trackPoints(t.id).map { ElevationSample(it.lat, it.lon, it.altitudeM, it.segment) }) }
    }

    @Test
    fun writesPngWithProfileAndNoMetadata() {
        val image = make(track(withHeights = true))!!
        assertTrue(image.withProfile)
        assertEquals("Runde_Eifel_Ahr.png", image.file.name)
        assertEquals(GeoExporter.exportDir(context.cacheDir).canonicalPath, image.file.parentFile!!.parentFile!!.canonicalPath)
        val bytes = image.file.readBytes()
        assertTrue(PngChunks.types(bytes).all { it in PngChunks.KEEP })
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        assertEquals(1080, opts.outWidth)
        assertEquals(TrackImage.height(withProfile = true), opts.outHeight)
    }

    @Test
    fun withoutHeightsNoProfileStrip() {
        val image = make(track(withHeights = false))!!
        assertFalse(image.withProfile)
        val bitmap = BitmapFactory.decodeFile(image.file.path)
        assertEquals(TrackImage.height(withProfile = false), bitmap.height)
    }

    @Test
    fun goneTrackGivesNull() = assertNull(make(424242))

    /** Review PR #32: wirft das Kartenbild (Karte kaputt, Stil nicht lesbar), entsteht das Bild trotzdem, ohne Karte. */
    @Test
    fun mapFailureStillGivesImage() {
        val id = track(withHeights = true)
        val broken = TrackImageMaker(context, lib) { throw IllegalStateException("Karte kaputt") }
        val image = runBlocking { broken.make(id) { null } }!!
        assertEquals(TrackImage.height(withProfile = false), BitmapFactory.decodeFile(image.file.path).height)
    }

    /**
     * Teil 5 (OpenAndroMaps): Mit Kartenbild steht die Linie dort, wo [MapImage.pixelOf] sie hinlegt, und die
     * Quellenangabe im Fuß richtet sich nach der Kartenart — sonst gleiches Bild.
     */
    @Test
    fun mapImageCarriesLineAndAttributionPerMapKind() {
        val id = track(withHeights = false)
        fun imageWith(kind: MapKind): Bitmap {
            val maker = TrackImageMaker(context, lib) {
                val map = Bitmap.createBitmap(TrackImage.WIDTH, TrackImage.MAP_HEIGHT, Bitmap.Config.ARGB_8888)
                map.eraseColor(MAP_BLUE)
                // Start (50,30° N) links oben, alle übrigen Punkte rechts unten.
                MapImage(map, kind) { lat, _ -> if (lat < 50.3001) ImagePoint(100f, 200f) else ImagePoint(900f, 600f) }
            }
            return BitmapFactory.decodeFile(runBlocking { maker.make(id) { null } }!!.file.path)
        }
        val oam = imageWith(MapKind.MAPSFORGE)
        val pmtiles = imageWith(MapKind.PMTILES)
        val top = TrackImage.map.top.toInt()
        assertEquals(MAP_BLUE, oam.getPixel(540, top + 20))
        assertEquals(START_GREEN, oam.getPixel(100, top + 200))
        assertEquals(LINE_RED, oam.getPixel(900, top + 600))
        // Karte gleich, Fuß verschieden (OAM nennt OpenAndroMaps).
        val footer = oam.height - 50
        assertEquals(pmtiles.getPixel(100, top + 200), oam.getPixel(100, top + 200))
        assertNotEquals(
            (0 until oam.width).map { pmtiles.getPixel(it, footer) },
            (0 until oam.width).map { oam.getPixel(it, footer) },
        )
    }

    private companion object {
        const val MAP_BLUE = 0xFF3366AA.toInt()
        const val START_GREEN = 0xFF2E9D4F.toInt()
        const val LINE_RED = 0xFFE0451F.toInt()
    }
}
