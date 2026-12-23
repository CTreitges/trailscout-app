package de.ctreitges.locuscraft.map.mapsforge

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.points.PointSymbol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mapsforge.core.graphics.Canvas
import org.mapsforge.core.model.BoundingBox
import org.mapsforge.core.model.Point
import org.mapsforge.core.model.Rotation
import org.mapsforge.core.util.MercatorProjection
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.model.DisplayModel
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Welche Symbole und Namen die Punkt-Ebene auf Mapsforge wirklich zeichnet, abgelesen an den Zeichenbefehlen: In einer
 * Rasterzelle steht der neueste Punkt, sein Name geht vor, und Antippen trifft, was zu sehen ist.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.LEGACY) // zeichnet nicht, merkt sich aber jeden Zeichenbefehl
class PointOverlayTest {
    private class Drawing(val icons: List<Pair<PointSymbol, Double>>, val names: List<String>)

    private lateinit var overlay: PointOverlay
    private var mapSize = 0.0

    /** Kantenlänge einer Rasterzelle in Weltkoordinaten. */
    private val cell get() = ICON_PX / 4.0 / mapSize

    @Before
    fun create() {
        MapsforgeGraphics.init(ApplicationProvider.getApplicationContext<Application>())
        // Jedes Symbol hat eine eigene Bildgröße: So verrät der Zeichenbefehl, welcher Punkt gezeichnet wurde.
        val bitmaps = PointSymbol.entries.associateWith { Bitmap.createBitmap(ICON_PX + it.ordinal, ICON_PX, Bitmap.Config.ARGB_8888) }
        // Feste Kachelgröße: Sonst gilt die Bildschirmdichte des Tests, der Mapsforge in dieser JVM zuerst gestartet hat.
        overlay = PointOverlay(bitmaps, ICON_PX, density = 1f).apply { displayModel = DisplayModel().apply { setFixedTileSize(256) } }
        mapSize = MercatorProjection.getMapSize(ZOOM, overlay.displayModel.tileSize).toDouble()
    }

    /** Punkt in Zelle ([column], [row]); [inCell] verschiebt ihn darin um Bildpunkte. */
    private fun item(
        id: Long, symbol: PointSymbol, column: Int = 0, row: Int = 0, inCell: Double = 0.0, name: String = "", selected: Boolean = false,
    ) = PointOverlay.Item(id, (COLUMN + column + 0.5) * cell + inCell / mapSize, (ROW + row + 0.5) * cell, name, symbol, selected)

    /** Zeichnet ein Bild; ([panX], [panY]) verschiebt den Ausschnitt um Bildpunkte. */
    private fun draw(panX: Double = 0.0, panY: Double = 0.0): Drawing {
        val canvas = AndroidGraphicFactory.INSTANCE.createCanvas()
        canvas.setBitmap(AndroidGraphicFactory.INSTANCE.createBitmap(800, 800))
        val topLeft = Point(COLUMN * cell * mapSize - 300 + panX, ROW * cell * mapSize - 300 + panY)
        overlay.draw(BoundingBox(-80.0, -180.0, 80.0, 180.0), ZOOM, canvas, topLeft, Rotation.NULL_ROTATION)
        val shadow = shadowOf(AndroidGraphicFactory.getCanvas(canvas))
        val icons = BITMAP.findAll(shadow.description).map { m ->
            val (width, left) = m.destructured
            PointSymbol.entries[width.toInt() - ICON_PX] to left.toDouble() + panX
        }.toList()
        // Jeder Name wird zweimal geschrieben: weißer Rand und Schrift.
        val names = (0 until shadow.textHistoryCount).map { shadow.getDrawnTextEvent(it).text }.distinct()
        return Drawing(icons, names)
    }

    private fun Drawing.symbols() = icons.map { it.first }

    /** Id unter der Mitte von [item]. */
    private fun tap(item: PointOverlay.Item) = overlay.idAt(item.x * mapSize, item.y * mapSize, mapSize, 0.0)

    @Test
    fun ofTwoPointsInACellTheNewestIsDrawnWithItsName() {
        val old = item(1, PointSymbol.HOUSE, inCell = -3.0, name = "Alter Rastplatz")
        val new = item(2, PointSymbol.STAR, inCell = 3.0, name = "Neuer Rastplatz")
        overlay.items = listOf(old, new)

        val drawn = draw()

        assertEquals(listOf(PointSymbol.STAR), drawn.symbols())
        assertEquals(listOf("Neuer Rastplatz"), drawn.names)
        assertEquals("Antippen trifft das gezeichnete Symbol", 2L, tap(new))
        assertEquals("auch an der Stelle des alten", 2L, tap(old))
    }

    @Test
    fun ofThreePointsInACellOnlyTheNewestIsDrawn() {
        val points = listOf(
            item(1, PointSymbol.HOUSE, inCell = -3.0, name = "Erster"),
            item(2, PointSymbol.FOOD, name = "Zweiter"),
            item(3, PointSymbol.STAR, inCell = 3.0, name = "Dritter"),
        )
        overlay.items = points

        val drawn = draw()

        assertEquals(listOf(PointSymbol.STAR), drawn.symbols())
        assertEquals(listOf("Dritter"), drawn.names)
        points.forEach { assertEquals(3L, tap(it)) }
    }

    /** Beide Symbole stehen da, das neue liegt oben. Für zwei Namen ist kein Platz: Der neue bleibt. */
    @Test
    fun inNeighbouringCellsBothAreDrawnAndTheNewNameWins() {
        val old = item(1, PointSymbol.HOUSE, column = 0, name = "Alter Rastplatz")
        val new = item(2, PointSymbol.STAR, column = 1, name = "Neuer Rastplatz")
        overlay.items = listOf(old, new)

        val drawn = draw()

        assertEquals(listOf(PointSymbol.HOUSE, PointSymbol.STAR), drawn.symbols())
        assertEquals(listOf("Neuer Rastplatz"), drawn.names)
        assertEquals(1L, tap(old))
        assertEquals(2L, tap(new))
    }

    @Test
    fun namesWithRoomAreAllDrawn() {
        overlay.items = listOf(item(1, PointSymbol.HOUSE, name = "Alt"), item(2, PointSymbol.STAR, column = 20, row = 20, name = "Neu"))
        assertEquals(setOf("Alt", "Neu"), draw().names.toSet())
    }

    /** Beim Schwenken steht in jeder Zelle weiter derselbe Punkt an derselben Stelle der Welt. */
    @Test
    fun panningDoesNotSwapTheSymbol() {
        overlay.items = listOf(item(1, PointSymbol.HOUSE, inCell = -3.0), item(2, PointSymbol.STAR, inCell = 3.0), item(3, PointSymbol.FOOD, column = 1))
        val before = draw().icons
        assertEquals(listOf(PointSymbol.STAR, PointSymbol.FOOD), before.map { it.first })
        for (pan in 1..12) {
            val after = draw(panX = pan.toDouble(), panY = pan / 2.0).icons
            assertEquals("um $pan verschoben", before.map { it.first }, after.map { it.first })
            before.zip(after).forEach { (a, b) -> assertEquals("um $pan verschoben", a.second, b.second, 1.0) }
        }
    }

    /** Mengentest: 5 000 Punkte in 25 × 25 Zellen, je Zelle steht genau der neueste. */
    @Test
    fun ofFiveThousandPointsEachCellShowsItsNewest() {
        val all = List(5_000) { i -> item(i + 1L, PointSymbol.entries[i % 12], column = (i * 7) % 25, row = (i * 11 / 25) % 25, inCell = i % 7 - 3.0) }
        overlay.items = all
        val newest = all.groupBy { (it.x / cell).toInt() to (it.y / cell).toInt() }.values.map { it.last() }.sortedBy { it.id }

        val drawn = draw()

        assertEquals(newest.map { it.symbol }, drawn.symbols())
        assertEquals("ein Symbol je Zelle", newest.size, drawn.icons.size)
    }

    /** Älter als der Nachbar in derselben Zelle, trotzdem gezeichnet, benannt und getroffen. */
    @Test
    fun theChosenPointWinsItsCellAndItsName() {
        val new = item(2, PointSymbol.STAR, inCell = 3.0, name = "Neuer Rastplatz")
        val chosen = item(1, PointSymbol.HOUSE, inCell = -3.0, name = "Alter Rastplatz", selected = true)
        overlay.items = listOf(new, chosen)

        val drawn = draw()

        assertEquals(listOf(PointSymbol.HOUSE), drawn.symbols())
        assertEquals(listOf("Alter Rastplatz"), drawn.names)
        assertEquals(1L, tap(new))
    }

    /** Kein Name eines Nachbarn läuft über das Symbol des gewählten Punkts. */
    @Test
    fun theChosenSymbolIsDrawnAfterEverythingElse() {
        val commands = mutableListOf<String>()
        val canvas = object : android.graphics.Canvas() {
            override fun drawBitmap(bitmap: Bitmap, left: Float, top: Float, paint: Paint?) {
                commands += PointSymbol.entries[bitmap.width - ICON_PX].name
            }
            override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
                commands += text
            }
        }
        overlay.items = listOf(
            item(1, PointSymbol.STAR, row = -2, name = "Nachbar"),
            item(2, PointSymbol.HOUSE, name = "Bank", selected = true),
        )
        overlay.draw(
            BoundingBox(-80.0, -180.0, 80.0, 180.0), ZOOM, AndroidGraphicFactory.createGraphicContext(canvas) as Canvas,
            Point(COLUMN * cell * mapSize - 300, ROW * cell * mapSize - 300), Rotation.NULL_ROTATION,
        )
        assertEquals(setOf("STAR", "Nachbar", "Bank", "HOUSE"), commands.toSet())
        assertEquals("HOUSE", commands.last())
    }

    @Test
    fun withoutPointsNothingIsDrawnOrHit() {
        val gone = item(1, PointSymbol.HOUSE, name = "Weg")
        overlay.items = listOf(gone)
        draw()
        overlay.items = emptyList()
        val drawn = draw()
        assertEquals(0, drawn.icons.size + drawn.names.size)
        assertNull(tap(gone))
    }

    private companion object {
        const val ICON_PX = 40
        const val ZOOM: Byte = 14
        const val COLUMN = 200_000
        const val ROW = 120_000
        val BITMAP = Regex("""Bitmap \((\d+) x \d+\) at \((-?[\d.]+),""")
    }
}
