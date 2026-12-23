package de.ctreitges.locuscraft.map.mapsforge

import org.mapsforge.core.model.LatLong
import org.mapsforge.core.model.MapPosition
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

/**
 * Die Karte ohne Fahrt auf [target] setzen und dabei beenden, was noch läuft. `setMapPosition` hält den Animator nicht
 * an: Er stellte danach den Maßstab auf sein altes Ziel, Maßstab und Stufe passten nie mehr zusammen, und der
 * `LayerManager` gab kein Bild mehr frei (Karte leer, Abnahme F13, MapRebuildTest). Darum bekommt er hier die gesetzte
 * Stufe als neues Ziel. Das gilt immer, nicht nur bei `animationInProgress()`: Das sieht eine Fahrt nicht, deren
 * Maßstab gerade zur Stufe passt. Läuft der letzte Schritt der alten Fahrt genau jetzt, überschreibt ihn die neue.
 *
 * [gliding] = eine Gleitbewegung aus [easeTo] kann noch laufen; sie endet dann bei [target]. Nur dann, denn 25 Schritte
 * lang zöge sie auch das Folgen dorthin zurück.
 */
// Context7: Mapsforge (/mapsforge/mapsforge) — mapsforge-map 0.25.0-sources.jar: MapViewPosition.Animator.doWorkZoom,
// startAnimationZoom, startAnimationMove; LayerManager.doWork (frameFinished nur ohne animationInProgress).
internal fun MapViewPosition.place(target: MapPosition, gliding: Boolean) {
    setMapPosition(target, false)
    setZoomLevel(zoomLevel, true)
    if (gliding) animateTo(target.latLong)
}
