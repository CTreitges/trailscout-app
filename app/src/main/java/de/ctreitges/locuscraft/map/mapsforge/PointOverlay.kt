package de.ctreitges.locuscraft.map.mapsforge

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.Canvas as AndroidCanvas
import de.ctreitges.locuscraft.map.IconCells
import de.ctreitges.locuscraft.map.LabelGrid
import de.ctreitges.locuscraft.map.MapHitTest
import de.ctreitges.locuscraft.map.OverlayStyle
import de.ctreitges.locuscraft.points.PointSymbol
import kotlin.math.cos
import kotlin.math.sin

/** Schrift der Beschriftungen mit weißem Halo, Größe und Farben aus [OverlayStyle]. */
internal class LabelPaint(color: String, density: Float, halo: Boolean) {
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = Color.parseColor(color)
        textSize = OverlayStyle.LABEL_SIZE_DP * density
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    val halo = if (!halo) null else Paint(fill).apply {
        this.color = Color.parseColor(OverlayStyle.LABEL_HALO_COLOR)
        style = Paint.Style.STROKE
        strokeWidth = 2 * OverlayStyle.LABEL_HALO_WIDTH_DP * density
        strokeJoin = Paint.Join.ROUND
    }
    val ascent = fill.fontMetrics.ascent
    val height = fill.fontMetrics.descent - ascent

    /** Text mittig über [x], Oberkante bei [top]. */
    fun draw(canvas: AndroidCanvas, text: String, x: Float, top: Float) {
        halo?.let { canvas.drawText(text, x, top - ascent, it) }
        canvas.drawText(text, x, top - ascent, fill)
    }
}

/**
 * Eigene Punkte auf der Mapsforge-Karte wie bei MapLibre (PointLayer): Symbol mittig auf der Stelle, Name darunter;
 * beides bleibt beim Drehen aufrecht. Symbole dürfen sich überdecken, das neueste liegt oben; von Namen, die sich
 * überschneiden, bleibt der des neuesten Punkts (die anderen entfallen, MapLibre textOptional). Fast deckungsgleiche Symbole (gleiche Viertel-Symbol-Zelle der
 * Welt, [IconCells]) zeichnet die Ebene nur einmal, und zwar den neuesten Punkt — sieht gleich aus, und die Liste der gezeichneten Punkte gilt für die
 * ganze Zoomstufe: 4 000 Punkte kosten dann je Bild nur noch die sichtbaren Vertreter.
 * Der gewählte Punkt gewinnt seine Zelle und den Platz für seinen Namen immer, sein Symbol liegt über allen Symbolen und Namen.
 */
internal class PointOverlay(
    private val bitmaps: Map<PointSymbol, Bitmap>,
    private val iconSizePx: Int,
    private val density: Float,
) : Overlay() {
    /** Ein Punkt in Weltkoordinaten (0…1). */
    class Item(val id: Long, val x: Double, val y: Double, val name: String, val symbol: PointSymbol, val selected: Boolean = false) {
        /** Breite des Namens in Bildpunkten; nur der Zeichen-Thread misst und merkt sie. */
        var labelWidth = -1f
    }

    /** Punkte nach Id, der neueste zuletzt (LibraryDao.observeMapPoints); der gewählte steht hinter allen. */
    @Volatile
    var items: List<Item> = emptyList()
        set(value) {
            field = value
            requestRedraw()
        }

    private val label = LabelPaint(OverlayStyle.POINT_LABEL_COLOR, density, halo = true)
    private val labelOffset = (OverlayStyle.POINT_LABEL_OFFSET_EM * label.fill.textSize).toDouble()
    private val haloPx = (OverlayStyle.LABEL_HALO_WIDTH_DP * density).toDouble()
    private val iconBox = MapHitTest.iconBox(iconSizePx.toDouble())

    /** Gezeichnete Vertreter je Zoomstufe für die Liste [cellsOf] (nur Zeichen-Thread). */
    private var cellsOf: List<Item>? = null
    private val cellsByZoom = arrayOfNulls<IntArray>(MAX_ZOOM + 1)

    /** Was im letzten Bild gezeichnet wurde: Indizes in [items] der Symbole und der Namen samt Breite. */
    private class Drawn(val items: List<Item>, val icons: IntArray, val labels: IntArray, val widths: FloatArray)

    @Volatile
    private var drawn = Drawn(emptyList(), IntArray(0), IntArray(0), FloatArray(0))

    override val marginPx: Double get() = MAX_LABEL_HALF_WIDTH_DP * density

    override fun draw(canvas: AndroidCanvas, frame: Frame) {
        val items = items
        if (items.isEmpty()) {
            drawn = Drawn(items, IntArray(0), IntArray(0), FloatArray(0))
            return
        }
        val candidates = candidates(items, frame)
        // Lage auf dem Bildschirm (bis auf eine Verschiebung): Weltbildpunkte um die Drehung des Bildes gedreht.
        val rad = Math.toRadians(frame.degrees.toDouble())
        val cos = cos(rad)
        val sin = sin(rad)
        val icons = IntArray(candidates.size)
        var iconCount = 0
        for (i in candidates) {
            val item = items[i]
            if (!frame.contains(item.x, item.y)) continue
            if (item.symbol !in bitmaps) continue
            if (!item.selected) drawIcon(canvas, frame, item)
            icons[iconCount++] = i
        }
        val placed = LabelGrid()
        val labels = IntArray(iconCount)
        val widths = FloatArray(iconCount)
        var labelCount = 0
        for (k in iconCount - 1 downTo 0) { // der neueste zuerst: Sein Name hat Vorrang
            val item = items[icons[k]]
            if (item.name.isEmpty()) continue
            if (item.labelWidth < 0) item.labelWidth = label.fill.measureText(item.name)
            val sx = frame.sx(item.x)
            val sy = frame.sy(item.y)
            val rx = sx * cos - sy * sin
            val ry = sx * sin + sy * cos
            val box = MapHitTest.labelBox(item.labelWidth.toDouble(), labelOffset, label.height.toDouble(), haloPx)
            if (!placed.add(rx + box.left, ry + box.top, rx + box.right, ry + box.bottom)) continue
            canvas.upright(frame, sx, sy) { label.draw(canvas, item.name, sx, sy + labelOffset.toFloat()) }
            labels[labelCount] = icons[k]
            widths[labelCount] = item.labelWidth
            labelCount++
        }
        if (iconCount > 0) items[icons[iconCount - 1]].takeIf { it.selected }?.let { drawIcon(canvas, frame, it) }
        drawn = Drawn(items, icons.copyOf(iconCount), labels.copyOf(labelCount), widths.copyOf(labelCount))
    }

    private fun drawIcon(canvas: AndroidCanvas, frame: Frame, item: Item) {
        val bitmap = bitmaps[item.symbol] ?: return
        val sx = frame.sx(item.x)
        val sy = frame.sy(item.y)
        canvas.upright(frame, sx, sy) { canvas.drawBitmap(bitmap, sx - iconSizePx / 2f, sy - iconSizePx / 2f, null) }
    }

    /** Vertreter je Viertel-Symbol-Zelle für diese Zoomstufe; einmal je Liste und Zoomstufe gerechnet. */
    private fun candidates(items: List<Item>, frame: Frame): IntArray {
        if (cellsOf !== items) {
            cellsOf = items
            cellsByZoom.fill(null)
        }
        if (frame.zoom !in cellsByZoom.indices) return IntArray(items.size) { it }
        cellsByZoom[frame.zoom]?.let { return it }
        val cell = iconSizePx / 4.0 / frame.mapSize
        val xs = DoubleArray(items.size) { items[it].x }
        val ys = DoubleArray(items.size) { items[it].y }
        return IconCells.lastPerCell(xs, ys, cell).also { cellsByZoom[frame.zoom] = it }
    }

    /**
     * Id des Punkts unter der getippten Stelle ([tapX], [tapY] in Weltbildpunkten bei Weltgröße [mapSizePx], Bild um
     * [degrees] gedreht) wie MapLibre `queryRenderedFeatures` auf der Symbol-Ebene: das Symbol-Quadrat eines gezeichneten
     * Punkts, sonst ein gezeichneter Name; bei mehreren der nächste, das Symbol des gewählten aber vor allen, denn es
     * liegt oben. Läuft im UI-Thread.
     */
    fun idAt(tapX: Double, tapY: Double, mapSizePx: Double, degrees: Double): Long? {
        val d = drawn
        d.icons.lastOrNull()?.let { d.items[it] }?.takeIf {
            it.selected && MapHitTest.inScreenBox(tapX - it.x * mapSizePx, tapY - it.y * mapSizePx, degrees, iconBox)
        }?.let { return it.id }
        val icon = MapHitTest.nearestInBox(
            tapX, tapY,
            xs = DoubleArray(d.icons.size) { d.items[d.icons[it]].x * mapSizePx },
            ys = DoubleArray(d.icons.size) { d.items[d.icons[it]].y * mapSizePx },
            degrees = degrees,
        ) { iconBox }
        if (icon != null) return d.items[d.icons[icon]].id
        val name = MapHitTest.nearestInBox(
            tapX, tapY,
            xs = DoubleArray(d.labels.size) { d.items[d.labels[it]].x * mapSizePx },
            ys = DoubleArray(d.labels.size) { d.items[d.labels[it]].y * mapSizePx },
            degrees = degrees,
        ) { MapHitTest.labelBox(d.widths[it].toDouble(), labelOffset, label.height.toDouble(), haloPx) }
        return name?.let { d.items[d.labels[it]].id }
    }

    private companion object {
        /** Rand (dp) für Namen, die von außen ins Bild ragen. */
        const val MAX_LABEL_HALF_WIDTH_DP = 120.0
        const val MAX_ZOOM = 22
    }
}
