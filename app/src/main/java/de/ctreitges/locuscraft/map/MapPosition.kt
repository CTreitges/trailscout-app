package de.ctreitges.locuscraft.map

import de.ctreitges.locuscraft.track.GeoPoint

/** Mitte (null = unbekannt), Zoom und Drehung (Grad, 0 = Norden oben) der Kartenansicht. */
data class MapPosition(val center: GeoPoint?, val zoom: Double, val bearing: Double = 0.0)
