package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.track.GeoPoint
import kotlin.math.cos
import kotlin.math.sin

/**
 * Treffer-Test für eigene Ebenen ohne Kartenbibliothek (Mapsforge, Goal 2026-12-08-trailscout-mapsforge Teil 3): Was
 * liegt unter der getippten Stelle? Gerechnet wird in Weltbildpunkten der aktuellen Zoomstufe, also nur mit Abständen —
 * damit ist das Ergebnis unabhängig von der Drehung der Karte (Drehen ändert keine Abstände). Die getippte Stelle muss
 * schon drehkorrigiert sein (Mapsforge liefert sie so).
 */
object MapHitTest {
    /**
     * Index des Ziels, dessen Mitte der Stelle ([tapX], [tapY]) am nächsten liegt, sofern der Abstand höchstens sein
     * Radius ([radii], Bildpunkte) ist; sonst null. Alle Koordinaten in Weltbildpunkten.
     */
    fun nearest(tapX: Double, tapY: Double, xs: DoubleArray, ys: DoubleArray, radii: DoubleArray): Int? {
        var best: Int? = null
        var bestD2 = Double.MAX_VALUE
        for (i in xs.indices) {
            val dx = xs[i] - tapX
            val dy = ys[i] - tapY
            val d2 = dx * dx + dy * dy
            if (d2 <= radii[i] * radii[i] && d2 < bestD2) {
                best = i
                bestD2 = d2
            }
        }
        return best
    }

    /** Rechteck relativ zur Stelle eines Ziels in Bildpunkten (y nach unten), aufrecht zum Bildschirm. */
    class Box(val left: Double, val top: Double, val right: Double, val bottom: Double)

    /** Symbol-Quadrat mit Kantenlänge [sizePx] mittig auf der Stelle (MapLibre trifft auch die durchsichtigen Ecken). */
    fun iconBox(sizePx: Double) = Box(-sizePx / 2, -sizePx / 2, sizePx / 2, sizePx / 2)

    /** Name unter der Stelle: [widthPx] breit und mittig, Oberkante [offsetPx] unter der Stelle, [heightPx] hoch, rundum [haloPx]. */
    fun labelBox(widthPx: Double, offsetPx: Double, heightPx: Double, haloPx: Double) =
        Box(-widthPx / 2 - haloPx, offsetPx - haloPx, widthPx / 2 + haloPx, offsetPx + heightPx + haloPx)

    /**
     * Liegt die getippte Stelle im Rechteck [box] um ein Ziel (Symbol, Beschriftung)? [dx], [dy] = getippte Stelle minus
     * Ziel in Weltbildpunkten; [degrees] = Drehung des Kartenbilds im Uhrzeigersinn (Mapsforge `Rotation.degrees`,
     * Peilung = −degrees). Symbole und Namen stehen aufrecht, darum wird der Abstand in Bildschirmrichtung gedreht.
     */
    fun inScreenBox(dx: Double, dy: Double, degrees: Double, box: Box): Boolean {
        val a = Math.toRadians(degrees)
        val sx = dx * cos(a) - dy * sin(a)
        val sy = dx * sin(a) + dy * cos(a)
        return sx in box.left..box.right && sy in box.top..box.bottom
    }

    /**
     * Index des Ziels ([xs], [ys] in Weltbildpunkten), dessen Rechteck ([boxes] je Index) die Stelle ([tapX], [tapY])
     * enthält; bei mehreren das mit der nächsten Mitte, sonst null.
     */
    fun nearestInBox(tapX: Double, tapY: Double, xs: DoubleArray, ys: DoubleArray, degrees: Double, boxes: (Int) -> Box): Int? {
        var best: Int? = null
        var bestD2 = Double.MAX_VALUE
        for (i in xs.indices) {
            val dx = tapX - xs[i]
            val dy = tapY - ys[i]
            val d2 = dx * dx + dy * dy
            if (d2 < bestD2 && inScreenBox(dx, dy, degrees, boxes(i))) {
                best = i
                bestD2 = d2
            }
        }
        return best
    }

    /**
     * Wie [nearest], mit der getippten Stelle [tap] und Zielen in Weltkoordinaten 0…1 ([xs], [ys], [WebMercator]);
     * [mapSizePx] = Weltgröße in Bildpunkten bei der aktuellen Zoomstufe.
     */
    fun nearest(tap: GeoPoint, xs: DoubleArray, ys: DoubleArray, radiiPx: DoubleArray, mapSizePx: Double): Int? =
        nearest(
            tapX = WebMercator.x(tap.lon) * mapSizePx,
            tapY = WebMercator.y(tap.lat) * mapSizePx,
            xs = DoubleArray(xs.size) { xs[it] * mapSizePx },
            ys = DoubleArray(ys.size) { ys[it] * mapSizePx },
            radii = radiiPx,
        )
}
