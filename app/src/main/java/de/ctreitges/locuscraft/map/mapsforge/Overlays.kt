package de.ctreitges.locuscraft.map.mapsforge

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Canvas as AndroidCanvas
import de.ctreitges.locuscraft.map.LineShape
import de.ctreitges.locuscraft.map.OverlayStyle
import de.ctreitges.locuscraft.map.WebMercator
import org.mapsforge.core.graphics.Canvas
import org.mapsforge.core.model.BoundingBox
import org.mapsforge.core.model.Point
import org.mapsforge.core.model.Rotation
import org.mapsforge.core.util.MercatorProjection
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.layer.Layer

/**
 * Ausschnitt, den Mapsforge gerade zeichnet: Zoomstufe, Weltgröße und linke obere Ecke in Bildpunkten, Drehung des
 * fertigen Bildes und das sichtbare Rechteck in Weltkoordinaten (0…1, [WebMercator]) samt Rand.
 */
internal class Frame(
    val zoom: Int,
    val mapSize: Double,
    private val left: Double,
    private val top: Double,
    val degrees: Float,
    val minX: Double,
    val minY: Double,
    val maxX: Double,
    val maxY: Double,
) {
    fun sx(x: Double) = (x * mapSize - left).toFloat()
    fun sy(y: Double) = (y * mapSize - top).toFloat()
    fun contains(x: Double, y: Double) = x in minX..maxX && y in minY..maxY
}

/**
 * Eigene Ebene auf der Mapsforge-Karte. Mapsforge ruft [draw] im eigenen Zeichen-Thread mit ungedrehtem Canvas in
 * Weltbildpunkten; das fertige Bild dreht die MapView (Parameters.ROTATION_MATRIX). Daten wechseln darum nur als
 * ganze, unveränderliche Stände (@Volatile), danach [requestRedraw].
 */
// Context7: Mapsforge (/mapsforge/mapsforge) — LabelLayer.md (Beschriftung aufrecht, Karte gedreht); Signaturen aus
// mapsforge-map/-core 0.25.0-sources.jar: Layer.draw(BoundingBox, byte, Canvas, Point, Rotation), Layer.requestRedraw,
// MercatorProjection.getMapSize(byte, int), AndroidGraphicFactory.getCanvas; aufrecht wie Marker.draw (billboard).
internal abstract class Overlay : Layer() {
    /** Rand um den sichtbaren Ausschnitt in Bildpunkten (Symbole und Beschriftungen, die hineinragen). */
    protected open val marginPx: Double = 0.0

    protected abstract fun draw(canvas: AndroidCanvas, frame: Frame)

    final override fun draw(boundingBox: BoundingBox, zoomLevel: Byte, canvas: Canvas, topLeftPoint: Point, rotation: Rotation?) {
        val mapSize = MercatorProjection.getMapSize(zoomLevel, displayModel.tileSize).toDouble()
        val margin = marginPx / mapSize
        val frame = Frame(
            zoom = zoomLevel.toInt(),
            mapSize = mapSize,
            left = topLeftPoint.x,
            top = topLeftPoint.y,
            degrees = rotation?.degrees ?: 0f,
            minX = WebMercator.x(boundingBox.minLongitude) - margin,
            minY = WebMercator.y(boundingBox.maxLatitude) - margin,
            maxX = WebMercator.x(boundingBox.maxLongitude) + margin,
            maxY = WebMercator.y(boundingBox.minLatitude) + margin,
        )
        draw(AndroidGraphicFactory.getCanvas(canvas), frame)
    }
}

/** Zeichnet [block] an der Stelle ([x], [y]) aufrecht zum Bildschirm, obwohl die Karte gedreht ist. */
internal inline fun AndroidCanvas.upright(frame: Frame, x: Float, y: Float, block: () -> Unit) {
    if (frame.degrees == 0f) return block()
    save()
    rotate(-frame.degrees, x, y)
    block()
    restore()
}

/**
 * Zeichnet Linien ([LineShape]) als ein Pfad je Aufruf: nur Stücke im Bild, ausgedünnt auf die Zoomstufe, und darin
 * nur Segmente, die das Bild schneiden — die Mengentest-Bahnen sind kilometerlang, und jedes Segment außerhalb kostete
 * beim Software-Zeichnen von Mapsforge (O3: eigene Ebenen 77 ms je Bild mit `drawLines` aller Segmente). Runde Knicke
 * und Enden kommen aus der Paint; ein gestricheltes Muster läuft über Knicke weiter.
 */
internal class LinePainter {
    private val path = Path()

    fun draw(canvas: AndroidCanvas, frame: Frame, shapes: List<LineShape>, paint: Paint) {
        path.rewind()
        for (shape in shapes) {
            for (piece in shape.pieces) {
                if (!piece.intersects(frame.minX, frame.minY, frame.maxX, frame.maxY)) continue
                val xy = piece.at(frame.zoom, frame.mapSize)
                var open = false
                for (i in 1 until xy.size / 2) {
                    val x0 = xy[i * 2 - 2]
                    val y0 = xy[i * 2 - 1]
                    val x1 = xy[i * 2]
                    val y1 = xy[i * 2 + 1]
                    if (!LineShape.segmentIntersects(x0, y0, x1, y1, frame.minX, frame.minY, frame.maxX, frame.maxY)) {
                        open = false
                        continue
                    }
                    if (!open) path.moveTo(frame.sx(x0), frame.sy(y0))
                    path.lineTo(frame.sx(x1), frame.sy(y1))
                    open = true
                }
            }
        }
        if (!path.isEmpty) canvas.drawPath(path, paint)
    }
}

/** Linien einer Ebene (gespeicherte Tracks, Aufzeichnung, geführte Linie) in einer Farbe. */
internal class LineOverlay(private val paint: Paint) : Overlay() {
    private val painter = LinePainter()

    @Volatile
    var shapes: List<LineShape> = emptyList()
        set(value) {
            field = value
            requestRedraw()
        }

    override val marginPx: Double get() = paint.strokeWidth.toDouble()

    override fun draw(canvas: AndroidCanvas, frame: Frame) {
        painter.draw(canvas, frame, shapes, paint)
    }
}

/** Markierung eingegebener Koordinaten als Zielscheibe; Kreisränder außen am Radius wie bei MapLibre. */
internal class TargetOverlay(private val density: Float) : Overlay() {
    /** Weltkoordinaten (x, y) der Markierung; null = keine. */
    @Volatile
    var target: Pair<Double, Double>? = null
        set(value) {
            field = value
            requestRedraw()
        }

    private val outer = ring(Color.WHITE, OverlayStyle.TARGET_OUTER_WIDTH_DP)
    private val inner = ring(Color.BLACK, OverlayStyle.TARGET_INNER_WIDTH_DP)
    private val dotFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val dotStroke = ring(Color.WHITE, OverlayStyle.TARGET_DOT_STROKE_DP)

    private fun ring(color: Int, widthDp: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = widthDp * density
    }

    override val marginPx: Double get() = 30.0 * density

    override fun draw(canvas: AndroidCanvas, frame: Frame) {
        val (x, y) = target ?: return
        if (!frame.contains(x, y)) return
        val sx = frame.sx(x)
        val sy = frame.sy(y)
        val r = OverlayStyle.TARGET_RADIUS_DP * density
        canvas.drawCircle(sx, sy, r + outer.strokeWidth / 2, outer)
        canvas.drawCircle(sx, sy, r + inner.strokeWidth / 2, inner)
        val dot = OverlayStyle.TARGET_DOT_RADIUS_DP * density
        canvas.drawCircle(sx, sy, dot, dotFill)
        canvas.drawCircle(sx, sy, dot + dotStroke.strokeWidth / 2, dotStroke)
    }
}

/** Linien-Farbe als Strich mit runden Enden ([widthDp] in dp). */
internal fun linePaint(color: String, widthDp: Float, density: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    this.color = Color.parseColor(color)
    style = Paint.Style.STROKE
    strokeWidth = widthDp * density
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
}
