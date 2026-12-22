package de.ctreitges.locuscraft.map.mapsforge

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Canvas as AndroidCanvas
import de.ctreitges.locuscraft.map.OverlayStyle
import de.ctreitges.locuscraft.map.WebMercator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max

/**
 * Standort auf der OpenAndroMaps-Karte (Goal 2026-12-08-trailscout-mapsforge, Teil 4): Genauigkeitskreis, Punkt mit
 * weißem Rand und — sobald eine Richtung bekannt ist — eine Pfeilspitze in Blickrichtung (Kompass) bzw. Fahrtrichtung;
 * grau und ohne Kreis, wenn die Position veraltet ist. Liegt über allen anderen eigenen Ebenen.
 *
 * Die Pfeilspitze wird in Kartenrichtung gezeichnet (Norden = oben im ungedrehten Bild); dreht die Karte mit der
 * Richtung, zeigt sie auf dem Bildschirm nach oben.
 */
internal class LocationOverlay(private val density: Float) : Overlay() {
    /** Was gezeichnet wird: Stelle, Genauigkeit in Metern, Richtung in Grad (0 = Norden) und ob die Position veraltet ist. */
    data class Marker(val lat: Double, val lon: Double, val accuracyM: Float?, val heading: Float?, val stale: Boolean)

    /** null = kein Standort (ausgeschaltet oder noch keine Position). */
    @Volatile
    var marker: Marker? = null
        set(value) {
            if (field == value) return
            field = value
            requestRedraw()
        }

    private val fresh = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor(OverlayStyle.LOCATION_COLOR) }
    private val stale = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor(OverlayStyle.LOCATION_STALE_COLOR) }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor(OverlayStyle.LOCATION_RIM_COLOR) }
    private val accuracyFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor(OverlayStyle.LOCATION_COLOR)
        alpha = OverlayStyle.LOCATION_ACCURACY_ALPHA
    }
    private val accuracyEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor(OverlayStyle.LOCATION_COLOR)
        style = Paint.Style.STROKE
        strokeWidth = density
    }
    private val arrow = Path()

    override fun draw(canvas: AndroidCanvas, frame: Frame) {
        val m = marker ?: return
        val x = frame.sx(WebMercator.x(m.lon))
        val y = frame.sy(WebMercator.y(m.lat))
        val dot = OverlayStyle.LOCATION_DOT_RADIUS_DP * density
        val outer = dot + OverlayStyle.LOCATION_RIM_WIDTH_DP * density
        val tip = outer + OverlayStyle.LOCATION_ARROW_LENGTH_DP * density
        val accuracy = if (m.stale || m.accuracyM == null) 0f else accuracyRadiusPx(m.accuracyM, m.lat, frame.mapSize)
        // Weit außerhalb des Bildes nichts zeichnen (Bildpunkte in float verlieren dort ihre Genauigkeit).
        val reach = max(accuracy, tip)
        if (x < -reach || y < -reach || x > canvas.width + reach || y > canvas.height + reach) return
        if (accuracy > outer) {
            canvas.drawCircle(x, y, accuracy, accuracyFill)
            canvas.drawCircle(x, y, accuracy, accuracyEdge)
        }
        val fill = if (m.stale) stale else fresh
        m.heading?.let { heading ->
            canvas.save()
            canvas.rotate(heading, x, y)
            drawArrow(canvas, x, y, tip, outer, rim)
            drawArrow(canvas, x, y, tip - OverlayStyle.LOCATION_RIM_WIDTH_DP * density * 1.5f, dot, fill)
            canvas.restore()
        }
        canvas.drawCircle(x, y, outer, rim)
        canvas.drawCircle(x, y, dot, fill)
    }

    /** Dreieck mit der Spitze [tip] über der Mitte; die Grundseite ([halfWidth] nach beiden Seiten) liegt unter dem Punkt. */
    private fun drawArrow(canvas: AndroidCanvas, x: Float, y: Float, tip: Float, halfWidth: Float, paint: Paint) {
        arrow.rewind()
        arrow.moveTo(x, y - tip)
        arrow.lineTo(x - halfWidth, y)
        arrow.lineTo(x + halfWidth, y)
        arrow.close()
        canvas.drawPath(arrow, paint)
    }

    companion object {
        private const val EARTH_CIRCUMFERENCE_M = 40_075_016.686

        /**
         * Radius des Genauigkeitskreises in Bildpunkten: Web-Mercator streckt mit 1 / cos(Breite), [mapSizePx] ist die
         * Weltbreite in Bildpunkten bei der gezeichneten Zoomstufe.
         */
        fun accuracyRadiusPx(accuracyM: Float, lat: Double, mapSizePx: Double): Float =
            (accuracyM * mapSizePx / (EARTH_CIRCUMFERENCE_M * cos(lat * PI / 180.0))).toFloat()
    }
}
