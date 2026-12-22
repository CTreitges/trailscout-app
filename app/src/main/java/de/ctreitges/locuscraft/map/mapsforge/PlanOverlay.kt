package de.ctreitges.locuscraft.map.mapsforge

import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Canvas as AndroidCanvas
import de.ctreitges.locuscraft.map.LineShape
import de.ctreitges.locuscraft.map.OverlayStyle

/**
 * Routenplaner auf der Mapsforge-Karte wie bei MapLibre (PlannerLayer), von unten nach oben: weißer Rand der Linie,
 * Linie, gestrichelte Luftlinien, Planerpunkte (Kreis mit „S“, Zahl, „Z“; gewählter Punkt größer mit gelbem Rand).
 */
internal class PlanOverlay(private val density: Float) : Overlay() {
    /** Ein Planerpunkt in Weltkoordinaten mit Beschriftung und Farbe (#RRGGBB). */
    class PlanPoint(val index: Int, val x: Double, val y: Double, val label: String, val color: String, val selected: Boolean)

    class State(val route: LineShape, val offRoad: LineShape, val points: List<PlanPoint>)

    @Volatile
    var state = State(LineShape.EMPTY, LineShape.EMPTY, emptyList())
        set(value) {
            field = value
            requestRedraw()
        }

    private val painter = LinePainter()
    private val casing = linePaint(OverlayStyle.PLAN_POINT_STROKE_COLOR, OverlayStyle.PLAN_CASING_WIDTH_DP, density)
    private val line = linePaint(OverlayStyle.NAVIGATION_COLOR, OverlayStyle.PLAN_LINE_WIDTH_DP, density)
    private val offRoad = linePaint(OverlayStyle.NAVIGATION_COLOR, OverlayStyle.OFF_ROAD_WIDTH_DP, density).apply {
        strokeCap = Paint.Cap.BUTT
        val dash = OverlayStyle.OFF_ROAD_DASH * strokeWidth
        pathEffect = DashPathEffect(floatArrayOf(dash, dash), 0f)
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = OverlayStyle.PLAN_POINT_STROKE_DP * density
    }
    private val label = LabelPaint(OverlayStyle.PLAN_LABEL_COLOR, density, halo = false)

    override val marginPx: Double get() = (OverlayStyle.PLAN_POINT_SELECTED_RADIUS_DP + OverlayStyle.PLAN_POINT_STROKE_DP) * density.toDouble()

    override fun draw(canvas: AndroidCanvas, frame: Frame) {
        val state = state
        val route = listOf(state.route)
        painter.draw(canvas, frame, route, casing)
        painter.draw(canvas, frame, route, line)
        painter.draw(canvas, frame, listOf(state.offRoad), offRoad)
        val visible = state.points.filter { frame.contains(it.x, it.y) }
        for (p in visible) {
            val sx = frame.sx(p.x)
            val sy = frame.sy(p.y)
            val r = OverlayStyle.planPointRadiusDp(p.selected) * density
            fill.color = Color.parseColor(p.color)
            stroke.color = Color.parseColor(
                if (p.selected) OverlayStyle.PLAN_POINT_SELECTED_STROKE_COLOR else OverlayStyle.PLAN_POINT_STROKE_COLOR,
            )
            canvas.drawCircle(sx, sy, r, fill)
            canvas.drawCircle(sx, sy, r + stroke.strokeWidth / 2, stroke) // Rand außen wie MapLibre
        }
        // Beschriftungen über allen Kreisen (bei MapLibre eine eigene Symbol-Ebene darüber, /code-review PR #41).
        for (p in visible) {
            val sx = frame.sx(p.x)
            val sy = frame.sy(p.y)
            canvas.upright(frame, sx, sy) { label.draw(canvas, p.label, sx, sy - label.height / 2) }
        }
    }
}
