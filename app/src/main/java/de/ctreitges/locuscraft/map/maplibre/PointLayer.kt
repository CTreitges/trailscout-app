package de.ctreitges.locuscraft.map.maplibre

import android.content.Context
import android.graphics.PointF
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.map.MapHitTest
import de.ctreitges.locuscraft.map.OverlayStyle
import de.ctreitges.locuscraft.map.PointGeoJson
import de.ctreitges.locuscraft.track.GeoPoint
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
 * Schrift „Noto Sans Medium“ kommt aus den Offline-Glyphen des Stils (assets/glyphs). Der gewählte Punkt hat eine eigene
 * Ebene darüber: So liegt sein Symbol oben, und sein Name bekommt zuerst Platz.
 */
// Context7: MapLibre Native Android — custom-sprite.md (style.addImage + SymbolLayer iconImage),
// draggable-marker.md (queryRenderedFeatures/-Symbols für Tippen auf ein Symbol).
class PointLayer(private val context: Context, private val iconSizePx: Int) {
    private var source: GeoJsonSource? = null
    private var selectedSource: GeoJsonSource? = null

    /** Inhalt der beiden Ebenen (GeoJSON), auch bevor der Stil geladen ist. */
    internal var shown: String = PointGeoJson.collection(emptyList())
        private set
    internal var shownOnTop: String = shown
        private set
    private var selected: PointEntity? = null
    private val iconBox = MapHitTest.iconBox(iconSizePx.toDouble())
    private val bitmaps by lazy { PointSymbol.entries.associateWith { PointSymbolBitmap.draw(context, it, iconSizePx) } }

    /** [below]: Ebene, unter die diese kommt (Standort-Pfeil); null = obenauf. */
    fun attach(style: Style, below: String? = null) {
        bitmaps.forEach { (symbol, bitmap) -> style.addImage(imageId(symbol), bitmap) }
        source = addLayer(style, LAYER_ID, SOURCE_ID, below).apply { setGeoJson(shown) }
        selectedSource = addLayer(style, SELECTED_LAYER_ID, SELECTED_SOURCE_ID, below).apply { setGeoJson(shownOnTop) }
    }

    private fun addLayer(style: Style, layerId: String, sourceId: String, below: String?): GeoJsonSource {
        val source = GeoJsonSource(sourceId)
        style.addSource(source)
        val layer = SymbolLayer(layerId, sourceId).withProperties(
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
        return source
    }

    /** [selected] = der gewählte Punkt, nicht in [points]. */
    fun show(points: List<PointEntity>, selected: PointEntity?) {
        this.selected = selected
        shown = PointGeoJson.collection(points)
        shownOnTop = PointGeoJson.collection(listOfNotNull(selected))
        source?.setGeoJson(shown)
        selectedSource?.setGeoJson(shownOnTop)
    }

    /** Id des Punkts unter der getippten Stelle, sonst null. */
    fun pointIdAt(map: MapLibreMap, latLng: LatLng): Long? {
        val tap = map.projection.toScreenLocation(latLng)
        return idAt(tap, onScreen = { map.projection.toScreenLocation(LatLng(it.lat, it.lon)) }) { layerId ->
            map.queryRenderedFeatures(tap, layerId).firstNotNullOfOrNull { it.getNumberProperty("id")?.toLong() }
        }
    }

    /** Wie auf der OpenAndroMaps-Karte (PointOverlay.idAt): erst das Symbol des gewählten Punkts, dann die anderen Punkte, zuletzt sein Name. */
    internal fun idAt(tap: PointF, onScreen: (GeoPoint) -> PointF, drawnAt: (layerId: String) -> Long?): Long? {
        selected?.let {
            val at = onScreen(GeoPoint(it.lat, it.lon))
            if (MapHitTest.inScreenBox((tap.x - at.x).toDouble(), (tap.y - at.y).toDouble(), 0.0, iconBox)) return it.id
        }
        return drawnAt(LAYER_ID) ?: drawnAt(SELECTED_LAYER_ID)
    }

    companion object {
        private const val SOURCE_ID = "points-source"
        internal const val LAYER_ID = "points-layer"
        private const val SELECTED_SOURCE_ID = "points-selected-source"
        internal const val SELECTED_LAYER_ID = "points-selected-layer"
        private const val IMAGE_PREFIX = "point-symbol-"

        fun imageId(symbol: PointSymbol) = IMAGE_PREFIX + symbol.name
    }
}
