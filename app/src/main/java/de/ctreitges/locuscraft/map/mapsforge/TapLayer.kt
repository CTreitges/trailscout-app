package de.ctreitges.locuscraft.map.mapsforge

import de.ctreitges.locuscraft.track.GeoPoint
import org.mapsforge.core.graphics.Canvas
import org.mapsforge.core.model.BoundingBox
import org.mapsforge.core.model.LatLong
import org.mapsforge.core.model.Point
import org.mapsforge.core.model.Rotation
import org.mapsforge.map.layer.Layer

/**
 * Oberste Ebene ohne Zeichnung: Tippen und langes Tippen gehen an die App (Stelle schon drehkorrigiert, siehe
 * `TouchGestureHandler`). [onTap]/[onLongPress] geben true zurück, wenn das Ereignis verbraucht ist.
 */
internal class TapLayer(
    private val onTap: (GeoPoint) -> Boolean,
    private val onLongPress: (GeoPoint) -> Boolean,
) : Layer() {
    override fun draw(boundingBox: BoundingBox, zoomLevel: Byte, canvas: Canvas, topLeftPoint: Point, rotation: Rotation?) = Unit

    // layerXY ist null für Ebenen ohne Position (Mapsforge toPixels(null)) — nicht-null hier beendete die App.
    override fun onTap(tapLatLong: LatLong, layerXY: Point?, tapXY: Point?): Boolean =
        onTap(GeoPoint(tapLatLong.latitude, tapLatLong.longitude))

    override fun onLongPress(tapLatLong: LatLong, layerXY: Point?, tapXY: Point?): Boolean =
        onLongPress(GeoPoint(tapLatLong.latitude, tapLatLong.longitude))
}
