package de.ctreitges.locuscraft.map.mapsforge

import de.ctreitges.locuscraft.map.MapRotation
import org.mapsforge.core.model.LatLong
import org.mapsforge.core.model.Rotation
import org.mapsforge.core.util.MercatorProjection
import org.mapsforge.map.model.MapViewPosition
import kotlin.math.hypot

/**
 * Kamerafahrten fürs Folgen auf der OpenAndroMaps-Karte (Goal 2026-12-08-trailscout-mapsforge, Teil 4): die Mitte
 * gleitet zur neuen Position, die Drehung auf dem kürzeren Weg zur neuen Richtung.
 *
 * Eigene Fahrt statt `MapViewPosition.animateTo`: die lässt sich nicht abbrechen (eine Geste beendet das Folgen
 * sofort), rechnet in Bildpunkten der Zoomstufe beim Start (siehe MapsforgeCamera.kt) und kennt keine Drehung.
 * Ohne Android, damit die Fahrt mit echter [MapViewPosition] im Unit-Test läuft: [now] ist die Uhr in ms,
 * [requestFrame] bestellt den nächsten Aufruf von [onFrame], [onRest] meldet das Ende aller Fahrten.
 */
// Context7: Mapsforge (/mapsforge/mapsforge) — Signaturen aus mapsforge-map/-core 0.25.0-sources.jar:
// MapViewPosition.setCenter(LatLong) (ohne Animation), setRotation(Rotation), getRotation, getCenter, getZoomLevel;
// Rotation(degrees, px, py) dreht das Kartenbild im Uhrzeigersinn; MercatorProjection.getMapSize/longitudeToPixelX.
internal class LocationCamera(
    private val position: MapViewPosition,
    private val tileSize: Int,
    private val pivot: () -> Pair<Float, Float>,
    private val now: () -> Long,
    private val requestFrame: () -> Unit,
    private val onRest: () -> Unit = {},
) {
    private var centerFrom: LatLong? = null
    private var centerTo: LatLong? = null
    private var centerStart = 0L

    private var turning = false
    private var bearingFrom = 0.0
    private var turn = 0.0
    private var turnStart = 0L

    private var framePending = false

    /** Drehung der Karte als Peilung in Grad (0 = Norden oben), 0 … 360. */
    fun bearing(): Double = MapRotation.normalize(-(position.rotation?.degrees ?: 0f).toDouble())

    /** Ziel der laufenden Drehung, sonst die Drehung der Karte. */
    fun bearingTarget(): Double = if (turning) MapRotation.normalize(bearingFrom + turn) else bearing()

    /** Mitte zu [target] gleiten; liegt es weiter als [MAX_GLIDE_PX] entfernt, springt die Karte (kein Flug übers Land). */
    fun glideTo(target: LatLong) {
        val from = position.center
        val distance = distancePx(from, target)
        if (distance < MIN_GLIDE_PX) { // im Stand zittert die Position unter einem Bildpunkt: nicht jedes Mal neu zeichnen
            centerTo = null
            return
        }
        if (distance > MAX_GLIDE_PX) {
            centerTo = null
            position.setCenter(target)
            if (!turning) onRest()
            return
        }
        centerFrom = from
        centerTo = target
        centerStart = now()
        schedule()
    }

    /** Karte auf die Peilung [bearing] drehen, auf dem kürzeren Weg. */
    fun turnTo(bearing: Double) {
        val from = bearing()
        val diff = MapRotation.angleDiff(from, bearing)
        if (diff == 0.0) {
            turning = false
            return
        }
        bearingFrom = from
        turn = diff
        turnStart = now()
        turning = true
        schedule()
    }

    /** Alle Fahrten sofort beenden; die Karte bleibt, wo sie ist. */
    fun cancel() {
        centerTo = null
        turning = false
    }

    /** Nur die Drehung beenden (Zwei-Finger-Drehung: ab jetzt dreht der Nutzer). */
    fun cancelTurn() {
        turning = false
    }

    /** Ein Bild der laufenden Fahrten; bestellt das nächste, solange eine läuft. */
    fun onFrame() {
        framePending = false
        val from = centerFrom
        val to = centerTo
        if ((from == null || to == null) && !turning) return
        val t = now()
        if (from != null && to != null) {
            val f = fraction(t, centerStart, CENTER_MS)
            if (f >= 1.0) {
                position.setCenter(to)
                centerTo = null
            } else {
                position.setCenter(
                    LatLong(from.latitude + (to.latitude - from.latitude) * f, from.longitude + (to.longitude - from.longitude) * f),
                )
            }
        }
        if (turning) {
            val f = fraction(t, turnStart, TURN_MS)
            setBearing(bearingFrom + turn * f)
            if (f >= 1.0) turning = false
        }
        if (centerTo != null || turning) schedule() else onRest()
    }

    private fun setBearing(bearing: Double) {
        val (px, py) = pivot()
        position.setRotation(Rotation((-MapRotation.normalize(bearing)).toFloat(), px, py))
    }

    private fun schedule() {
        if (framePending) return
        framePending = true
        requestFrame()
    }

    private fun distancePx(a: LatLong, b: LatLong): Double {
        val mapSize = MercatorProjection.getMapSize(position.zoomLevel, tileSize)
        return hypot(
            MercatorProjection.longitudeToPixelX(a.longitude, mapSize) - MercatorProjection.longitudeToPixelX(b.longitude, mapSize),
            MercatorProjection.latitudeToPixelY(a.latitude, mapSize) - MercatorProjection.latitudeToPixelY(b.latitude, mapSize),
        )
    }

    companion object {
        /** Dauer des Gleitens zur neuen Position: knapp unter dem GPS-Takt (1 s), dann steht die Karte vor der nächsten. */
        const val CENTER_MS = 800L

        /** Dauer einer Drehung: kurz, damit die Karte dem Kompass ohne sichtbares Nachlaufen folgt. */
        const val TURN_MS = 300L

        /** Abstand zwischen zwei Bildern einer Fahrt (≈ 30 je Sekunde; jedes zeichnet die Karte neu). */
        const val FRAME_MS = 33L

        /** Weiter entfernte Ziele springt die Karte an (etwa zwei Bildschirmhöhen). */
        const val MAX_GLIDE_PX = 5000.0

        /** Näher als das gilt als angekommen. */
        const val MIN_GLIDE_PX = 0.5

        fun fraction(nowMs: Long, startMs: Long, durationMs: Long): Double =
            ((nowMs - startMs).toDouble() / durationMs).coerceIn(0.0, 1.0)
    }
}
