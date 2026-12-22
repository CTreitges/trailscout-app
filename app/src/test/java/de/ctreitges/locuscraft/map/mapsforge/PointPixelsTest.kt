package de.ctreitges.locuscraft.map.mapsforge

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.map.WebMercator
import de.ctreitges.locuscraft.points.PointSymbol
import de.ctreitges.locuscraft.points.PointSymbolBitmap
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mapsforge.core.model.BoundingBox
import org.mapsforge.core.model.Point
import org.mapsforge.core.model.Rotation
import org.mapsforge.core.util.MercatorProjection
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.model.DisplayModel
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/** Ein Punkt ist auf der OpenAndroMaps-Karte als Farbe zu sehen: echte Bildpunkte, vorher nicht und danach an seiner Stelle. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h923dp-xxhdpi")
// Context7: Robolectric GraphicsMode — NATIVE zeichnet echt (Skia), wie in TrackImageMakerTest.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PointPixelsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val symbolColor = ContextCompat.getColor(context, R.color.ts_primaryContainer)
    private val center = MapsforgeStage.CENTER
    private val point = PointEntity(id = 1, name = "", lat = center.lat, lon = center.lon, symbol = "PIN", createdAtMillis = 1)

    /** Zwischen Zeichen und weißem Rand liegt nur die Füllfarbe: 35 % der Symbolgröße über der Mitte. */
    private fun Bitmap.showsSymbolAt(x: Int, y: Int): Boolean {
        val pixel = getPixel(x, y - (MapsforgeStage.ICON_PX * 0.35).toInt())
        // Spielraum für ein Bild mit weniger Farbstufen (RGB 565).
        return listOf<(Int) -> Int>(Color::red, Color::green, Color::blue).all { abs(it(pixel) - it(symbolColor)) <= 8 }
    }

    /** Die Ebene allein, ohne Zeichen-Thread und MapView. */
    @Test
    fun theLayerPaintsTheSymbolColour() {
        MapsforgeGraphics.init(ApplicationProvider.getApplicationContext<Application>())
        val size = MapsforgeStage.ICON_PX
        val overlay = PointOverlay(PointSymbol.entries.associateWith { PointSymbolBitmap.draw(context, it, size) }, size, density = 3f)
        overlay.displayModel = DisplayModel()
        val x = WebMercator.x(point.lon)
        val y = WebMercator.y(point.lat)
        val zoom: Byte = 14
        val mapSize = MercatorProjection.getMapSize(zoom, overlay.displayModel.tileSize).toDouble()
        val target = AndroidGraphicFactory.INSTANCE.createBitmap(400, 400)
        val canvas = AndroidGraphicFactory.INSTANCE.createCanvas().apply { setBitmap(target) }
        fun draw() = overlay.draw(
            BoundingBox(-80.0, -180.0, 80.0, 180.0), zoom, canvas, Point(x * mapSize - 200, y * mapSize - 200), Rotation.NULL_ROTATION,
        )
        draw()
        assertFalse("vorher", AndroidGraphicFactory.getBitmap(target).showsSymbolAt(200, 200))

        overlay.items = listOf(PointOverlay.Item(1, x, y, "", PointSymbol.PIN))
        draw()

        assertTrue("danach", AndroidGraphicFactory.getBitmap(target).showsSymbolAt(200, 200))
    }

    /** Der ganze Motor: `showPoints` allein bringt den Punkt auf den Bildschirm, ohne Verschieben oder Neustart. */
    @Test
    fun showPointsBringsTheSymbolToTheScreen() {
        val stage = MapsforgeStage()
        val x = MapsforgeStage.WIDTH / 2
        val y = MapsforgeStage.HEIGHT / 2
        try {
            stage.drawOn()
            assertFalse("vorher", stage.screen.showsSymbolAt(x, y))
            stage.layers.showPoints(listOf(point))
            assertTrue("danach", stage.drawUntil { stage.screen.showsSymbolAt(x, y) })
            stage.layers.showPoints(emptyList())
            assertTrue("wieder weg", stage.drawUntil { !stage.screen.showsSymbolAt(x, y) })
        } finally {
            stage.close()
        }
    }
}
