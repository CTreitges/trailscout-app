package de.ctreitges.locuscraft.map.maplibre

import android.graphics.RectF
import de.ctreitges.locuscraft.map.OverlayStyle
import de.ctreitges.locuscraft.planner.PlanGeoJson
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource

/**
 * Ebenen des Routenplaners, von unten nach oben: weißer Rand der Linie, Linie (Blau, kräftig), gestrichelte
 * Luftlinien abseits von Wegen, Planerpunkte (Kreis mit „S“, Zahl, „Z“; gewählter Punkt größer mit gelbem Rand).
 */
// Context7: MapLibre Native Android — geojson-guide.md (GeoJsonSource/LineLayer), circle-layer.md (CircleLayer),
// data-driven-style.md (Expression.get/match), PropertyFactory.lineDasharray; Tippen wie draggable-marker.md
// (queryRenderedFeatures mit Rechteck um die Stelle).
class PlannerLayer(private val hitRadiusPx: Float) {
    private val sources = mutableMapOf<String, GeoJsonSource>()
    private val pending = mutableMapOf(LINE to PlanGeoJson.EMPTY, OFF_ROAD to PlanGeoJson.EMPTY, POINTS to PlanGeoJson.EMPTY)

    fun attach(style: Style, below: String? = null) {
        sources.clear()
        pending.forEach { (id, json) ->
            val s = GeoJsonSource("$id-source")
            style.addSource(s)
            s.setGeoJson(json)
            sources[id] = s
        }
        val layers = listOf<Layer>(
            LineLayer("$LINE-casing", "$LINE-source").withProperties(
                PropertyFactory.lineColor(OverlayStyle.PLAN_POINT_STROKE_COLOR),
                PropertyFactory.lineWidth(OverlayStyle.PLAN_CASING_WIDTH_DP),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            ),
            LineLayer("$LINE-line", "$LINE-source").withProperties(
                PropertyFactory.lineColor(PlanGeoJson.VIA_COLOR),
                PropertyFactory.lineWidth(OverlayStyle.PLAN_LINE_WIDTH_DP),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            ),
            LineLayer("$OFF_ROAD-line", "$OFF_ROAD-source").withProperties(
                PropertyFactory.lineColor(PlanGeoJson.VIA_COLOR),
                PropertyFactory.lineWidth(OverlayStyle.OFF_ROAD_WIDTH_DP),
                PropertyFactory.lineDasharray(arrayOf(OverlayStyle.OFF_ROAD_DASH, OverlayStyle.OFF_ROAD_DASH)),
            ),
            CircleLayer(POINT_LAYER, "$POINTS-source").withProperties(
                PropertyFactory.circleColor(Expression.toColor(Expression.get("color"))),
                PropertyFactory.circleRadius(
                    Expression.switchCase(Expression.toBool(Expression.get("selected")), Expression.literal(OverlayStyle.PLAN_POINT_SELECTED_RADIUS_DP), Expression.literal(OverlayStyle.PLAN_POINT_RADIUS_DP)),
                ),
                PropertyFactory.circleStrokeColor(
                    Expression.switchCase(Expression.toBool(Expression.get("selected")), Expression.literal(OverlayStyle.PLAN_POINT_SELECTED_STROKE_COLOR), Expression.literal(OverlayStyle.PLAN_POINT_STROKE_COLOR)),
                ),
                PropertyFactory.circleStrokeWidth(OverlayStyle.PLAN_POINT_STROKE_DP),
            ),
            SymbolLayer("$POINTS-label", "$POINTS-source").withProperties(
                PropertyFactory.textField(Expression.get("label")),
                PropertyFactory.textFont(arrayOf("Noto Sans Medium")),
                PropertyFactory.textSize(OverlayStyle.LABEL_SIZE_DP),
                PropertyFactory.textColor(OverlayStyle.PLAN_LABEL_COLOR),
                PropertyFactory.textAllowOverlap(true),
                PropertyFactory.textIgnorePlacement(true),
            ),
        )
        layers.forEach { if (below != null) style.addLayerBelow(it, below) else style.addLayer(it) }
    }

    /** Linie, Luftlinien und Punkte aus [PlanGeoJson]; leer = [PlanGeoJson.EMPTY]. */
    fun show(line: String, offRoad: String, points: String) {
        set(LINE, line)
        set(OFF_ROAD, offRoad)
        set(POINTS, points)
    }

    private fun set(id: String, json: String) {
        if (pending[id] == json) return
        pending[id] = json
        sources[id]?.setGeoJson(json)
    }

    /** Index des Planerpunkts unter der getippten Stelle (großzügig, für ältere Hände), sonst null. */
    fun pointIndexAt(map: MapLibreMap, latLng: LatLng): Int? {
        val p = map.projection.toScreenLocation(latLng)
        val box = RectF(p.x - hitRadiusPx, p.y - hitRadiusPx, p.x + hitRadiusPx, p.y + hitRadiusPx)
        return map.queryRenderedFeatures(box, POINT_LAYER).firstNotNullOfOrNull { it.getNumberProperty("index")?.toInt() }
    }

    private companion object {
        const val LINE = "planner-route"
        const val OFF_ROAD = "planner-offroad"
        const val POINTS = "planner-points"
        const val POINT_LAYER = "planner-points-circle"
    }
}
