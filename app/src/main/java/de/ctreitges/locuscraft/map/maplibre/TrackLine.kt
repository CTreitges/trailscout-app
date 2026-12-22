package de.ctreitges.locuscraft.map.maplibre

import de.ctreitges.locuscraft.map.OverlayStyle
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.maps.Style

/**
 * Linie(n) auf der Karte: eine GeoJSON-Quelle mit einer Linien-Ebene. Standard = laufende Aufzeichnung;
 * [SAVED] = gespeicherte, sichtbare Tracks der Bibliothek. Vor der Standort-Komponente anhängen, damit der
 * Standort-Pfeil über den Linien liegt.
 */
// Context7: MapLibre Native Android — geojson-guide.md (GeoJsonSource + LineLayer, setGeoJson zum Aktualisieren).
class TrackLine(
    private val id: String = "recording",
    private val color: String = OverlayStyle.RECORDING_COLOR,
    private val widthDp: Float = OverlayStyle.RECORDING_WIDTH_DP,
) {
    private var source: GeoJsonSource? = null
    private var pending: String = EMPTY

    /** Nach jedem Laden eines Stils; übernimmt die zuletzt gesetzte Linie. [below]: Ebene darüber (Standort-Pfeil), null = obenauf. */
    fun attach(style: Style, below: String? = null) {
        val sourceId = "$id-source"
        val s = GeoJsonSource(sourceId)
        style.addSource(s)
        val layer = LineLayer("$id-line", sourceId).withProperties(
            PropertyFactory.lineColor(color),
            PropertyFactory.lineWidth(widthDp),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        )
        if (below != null) style.addLayerBelow(layer, below) else style.addLayer(layer)
        s.setGeoJson(pending)
        source = s
    }

    /** [geoJson] aus `TrackGeoJson`; ohne Linie [EMPTY]. */
    fun show(geoJson: String) {
        pending = geoJson
        source?.setGeoJson(geoJson)
    }

    companion object {
        const val EMPTY = """{"type":"FeatureCollection","features":[]}"""

        val SAVED get() = TrackLine(id = "saved-tracks", color = OverlayStyle.SAVED_TRACK_COLOR, widthDp = OverlayStyle.SAVED_TRACK_WIDTH_DP)

        val NAVIGATION get() = TrackLine(id = "navigation", color = OverlayStyle.NAVIGATION_COLOR, widthDp = OverlayStyle.NAVIGATION_WIDTH_DP)
    }
}
