package de.ctreitges.locuscraft.map

/**
 * Zoom-Grenze der Kartenansicht für beide Kartenmotoren, in MapLibre-Zoom (Welt = 512 dp · 2^z). Grund
 * (Todo 01a25a74-0228): starkes Reinzoomen ruckelte. MapLibre ließ ohne Vorgabe bis 25,5 zoomen — über zehn Stufen
 * über den Daten der PMTiles-Karte —, Mapsforge endete bei Stufe 20. Beide enden jetzt an derselben Stelle.
 */
object MapZoom {
    /** Größte Zoomstufe (≈ 0,1 m je dp); auf OpenAndroMaps Mapsforge-Stufe 20 wie bisher. */
    const val MAX = 19.0
}

/**
 * Ziel der Zoom-Knöpfe Plus/Minus auf einer Karte mit stufenlosem Zoom: ganze Schritte. Tippt der Nutzer weiter, während
 * die Karte noch zoomt ([durationMs]), zählt das vorige Ziel und nicht die Zwischenstellung — dreimal Plus sind drei
 * Stufen. [now] ist die Uhr in ms.
 */
class ZoomSteps(private val durationMs: Long, private val now: () -> Long) {
    private var target = 0.0
    private var until = Long.MIN_VALUE

    fun next(current: Double, steps: Int, min: Double): Double {
        val t = now()
        val from = if (t < until) target else current
        target = (from + steps).coerceIn(min, MapZoom.MAX)
        until = t + durationMs
        return target
    }
}
