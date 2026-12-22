package de.ctreitges.locuscraft.map.maplibre

import de.ctreitges.locuscraft.map.OverlayStyle
import de.ctreitges.locuscraft.track.GeoPoint
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import java.util.Locale

/** GeoJSON der Markierung für eingegebene Koordinaten; null = keine Markierung. */
object TargetGeoJson {
    const val EMPTY = """{"type":"FeatureCollection","features":[]}"""

    fun of(point: GeoPoint?): String = point?.let {
        String.format(Locale.ROOT, """{"type":"Feature","geometry":{"type":"Point","coordinates":[%.7f,%.7f]},"properties":{}}""", it.lon, it.lat)
    } ?: EMPTY
}

/**
 * Markierung der eingegebenen Koordinaten: Zielscheibe aus weißem und schwarzem Ring mit schwarzem Punkt in der Mitte —
 * hebt sich von Planerpunkten (farbige Kreise) und Punkten (Symbole) ab und lässt die Stelle selbst sichtbar.
 */
// Context7: MapLibre Native Android — circle-layer.md (CircleLayer, circleStrokeColor/-Width, circleOpacity),
// geojson-guide.md (GeoJsonSource.setGeoJson).
class TargetLayer {
    private var source: GeoJsonSource? = null
    private var pending = TargetGeoJson.EMPTY

    fun attach(style: Style, below: String? = null) {
        val s = GeoJsonSource(SOURCE)
        style.addSource(s)
        s.setGeoJson(pending)
        source = s
        val layers = listOf(
            ring("$LAYER-outer", "#FFFFFF", OverlayStyle.TARGET_OUTER_WIDTH_DP),
            ring("$LAYER-inner", "#000000", OverlayStyle.TARGET_INNER_WIDTH_DP),
            CircleLayer("$LAYER-dot", SOURCE).withProperties(
                PropertyFactory.circleRadius(OverlayStyle.TARGET_DOT_RADIUS_DP),
                PropertyFactory.circleColor("#000000"),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(OverlayStyle.TARGET_DOT_STROKE_DP),
            ),
        )
        layers.forEach { if (below != null) style.addLayerBelow(it, below) else style.addLayer(it) }
    }

    private fun ring(id: String, color: String, width: Float) = CircleLayer(id, SOURCE).withProperties(
        PropertyFactory.circleRadius(OverlayStyle.TARGET_RADIUS_DP),
        PropertyFactory.circleOpacity(0f),
        PropertyFactory.circleStrokeColor(color),
        PropertyFactory.circleStrokeWidth(width),
    )

    fun show(point: GeoPoint?) {
        val json = TargetGeoJson.of(point)
        if (json == pending) return
        pending = json
        source?.setGeoJson(json)
    }

    private companion object {
        const val SOURCE = "coordinate-target-source"
        const val LAYER = "coordinate-target"
    }
}
