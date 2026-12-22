package de.ctreitges.locuscraft.map.maplibre

import android.content.Context
import de.ctreitges.locuscraft.map.OverlayStyle
import de.ctreitges.locuscraft.points.PointSymbol
import de.ctreitges.locuscraft.points.PointSymbolBitmap
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource

/**
 * Eigene Punkte auf der Karte: Symbol (dunkelgrüner Kreis mit weißem Rand und hellem Material Symbol, zur Laufzeit
 * aus res/drawable gezeichnet — dieselben Symbole wie in Bibliothek und Punkt-Kacheln) und Name darunter.
 * Schrift „Noto Sans Medium“ kommt aus den Offline-Glyphen des Stils (assets/glyphs).
 */
// Context7: MapLibre Native Android — custom-sprite.md (style.addImage + SymbolLayer iconImage),
// draggable-marker.md (queryRenderedFeatures/-Symbols für Tippen auf ein Symbol).
class PointLayer(private val context: Context, private val iconSizePx: Int) {
    private var source: GeoJsonSource? = null
    private var pending: String = TrackLine.EMPTY
    private val bitmaps by lazy { PointSymbol.entries.associateWith { PointSymbolBitmap.draw(context, it, iconSizePx) } }

    /** [below]: Ebene, unter die diese kommt (Standort-Pfeil); null = obenauf. */
    fun attach(style: Style, below: String? = null) {
        bitmaps.forEach { (symbol, bitmap) -> style.addImage(imageId(symbol), bitmap) }
        val s = GeoJsonSource(SOURCE_ID)
        style.addSource(s)
        val layer = SymbolLayer(LAYER_ID, SOURCE_ID).withProperties(
            PropertyFactory.iconImage(Expression.concat(Expression.literal(IMAGE_PREFIX), Expression.get("symbol"))),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true),
            PropertyFactory.textField(Expression.get("name")),
            PropertyFactory.textFont(arrayOf("Noto Sans Medium")),
            PropertyFactory.textSize(OverlayStyle.LABEL_SIZE_DP),
            PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
            PropertyFactory.textOffset(arrayOf(0f, OverlayStyle.POINT_LABEL_OFFSET_EM)),
            PropertyFactory.textColor(OverlayStyle.POINT_LABEL_COLOR),
            PropertyFactory.textHaloColor(OverlayStyle.LABEL_HALO_COLOR),
            PropertyFactory.textHaloWidth(OverlayStyle.LABEL_HALO_WIDTH_DP),
            PropertyFactory.textOptional(true),
        )
        if (below != null) style.addLayerBelow(layer, below) else style.addLayer(layer)
        s.setGeoJson(pending)
        source = s
    }

    /** [geoJson] aus [PointGeoJson.collection]. */
    fun show(geoJson: String) {
        pending = geoJson
        source?.setGeoJson(geoJson)
    }

    /** Id des Punkts unter der getippten Stelle, sonst null. */
    fun pointIdAt(map: MapLibreMap, latLng: LatLng): Long? {
        val screen = map.projection.toScreenLocation(latLng)
        return map.queryRenderedFeatures(screen, LAYER_ID).firstNotNullOfOrNull { it.getNumberProperty("id")?.toLong() }
    }

    companion object {
        private const val SOURCE_ID = "points-source"
        private const val LAYER_ID = "points-layer"
        private const val IMAGE_PREFIX = "point-symbol-"

        fun imageId(symbol: PointSymbol) = IMAGE_PREFIX + symbol.name
    }
}
