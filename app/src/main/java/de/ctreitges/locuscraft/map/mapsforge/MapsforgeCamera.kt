package de.ctreitges.locuscraft.map.mapsforge

import org.mapsforge.core.model.LatLong
import org.mapsforge.map.model.MapViewPosition

/** Um [steps] ganze Stufen zoomen, in den Grenzen der Ansicht; die Mitte bleibt, darum auch das Folgen. */
internal fun MapViewPosition.zoomBy(steps: Int) {
    val target = (zoomLevel + steps).coerceIn(zoomLevelMin.toInt(), zoomLevelMax.toInt()).toByte()
    if (target != zoomLevel) setZoomLevel(target, true)
}

/**
 * Zu [target] mit Mapsforge-Zoomstufe [zoom] gleiten (Koordinaten, Suchtreffer, Track ins Bild). Zoom zuerst:
 * Mapsforge rechnet das Ziel der Gleitbewegung in Bildpunkten der Zoomstufe beim Start (`Animator.startAnimationMove`,
 * 0.25.0); erst gleiten, dann zoomen ließ die Karte weit neben dem Ziel landen (Container 08.12., MapsforgeCameraTest).
 * Die Zoomstufe wechselt sofort, nur die Vergrößerung wird animiert.
 */
internal fun MapViewPosition.easeTo(target: LatLong, zoom: Byte) {
    setZoomLevel(zoom, true)
    animateTo(target)
}
