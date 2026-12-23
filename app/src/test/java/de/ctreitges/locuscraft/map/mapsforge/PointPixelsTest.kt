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
import org.junit.Assert.fail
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
    private fun Bitmap.showsSymbolAt(x: Int, y: Int) = isSymbolColor(getPixel(x, y - ABOVE_CENTER))

    /** Spielraum für ein Bild mit weniger Farbstufen (RGB 565). */
    private fun isSymbolColor(pixel: Int) =
        listOf<(Int) -> Int>(Color::red, Color::green, Color::blue).all { abs(it(pixel) - it(symbolColor)) <= 8 }

    /** Für die Meldung bei Rot: trennt „woanders gezeichnet“ von „gar nicht gezeichnet“. */
    private fun Bitmap.report(what: String, x: Int, y: Int): String {
        val pixels = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }
        val hits = pixels.indices.filter { isSymbolColor(pixels[it]) }
        val frame = if (hits.isEmpty()) "keiner" else {
            "x ${hits.minOf { it % width }} bis ${hits.maxOf { it % width }}, y ${hits.minOf { it / width }} bis ${hits.maxOf { it / width }}"
        }
        return "$what: Ansicht $width × $height, Symbolmitte erwartet bei ($x, $y), Farbe bei ($x, ${y - ABOVE_CENTER}) " +
            "#%08X statt #%08X; Bildpunkte in Symbolfarbe im ganzen Bild: ${hits.size}, Rahmen: $frame"
                .format(getPixel(x, y - ABOVE_CENTER), symbolColor)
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
        try {
            stage.drawOn()
            val at = stage.onScreen(center)
            val x = at.x.toInt()
            val y = at.y.toInt()
            fun check(what: String, ok: Boolean) {
                if (!ok) fail(stage.screen.report(what, x, y))
            }
            check("vorher", !stage.screen.showsSymbolAt(x, y))
            stage.layers.showPoints(listOf(point), selected = null)
            check("danach", stage.drawUntil { stage.screen.showsSymbolAt(x, y) })
            stage.layers.showPoints(emptyList(), selected = null)
            check("wieder weg", stage.drawUntil { !stage.screen.showsSymbolAt(x, y) })
        } finally {
            stage.close()
        }
    }

    private companion object {
        const val ABOVE_CENTER = (MapsforgeStage.ICON_PX * 0.35).toInt()
    }
}
