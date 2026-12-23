package de.ctreitges.locuscraft.area

import de.ctreitges.locuscraft.map.MapBounds
import de.ctreitges.locuscraft.track.GeoPoint

/**
 * Grober, selbst gezeichneter Umriss von Deutschland samt Deutscher Bucht und Ostseeküste, auf etwa 10 km genau. Er
 * entscheidet nur, ob die App für eine fehlende Karte einen der drei Teile vorschlägt, nie den Stand einer vorhandenen
 * (`docs/design/data-and-guides.md` A.5).
 */
internal object GermanyOutline {
    /** Länge, Breite im Uhrzeigersinn, je Zeile ein Stück der Grenze. */
    private val corners = listOf(
        6.3, 53.6, 6.3, 54.6, 7.8, 55.1, 8.6, 55.1, // Nordsee
        8.7, 54.92, 9.42, 54.85, 10.0, 54.88, 11.0, 54.62, 12.2, 54.6, 13.4, 54.78, 14.0, 54.4, 14.24, 53.93, // Dänemark, Ostsee
        14.26, 53.72, 14.35, 53.45, 14.44, 53.25, 14.37, 53.05, 14.15, 52.85, 14.64, 52.58, 14.57, 52.33, 14.74, 52.08, // Oder
        14.65, 51.8, 14.75, 51.52, 15.03, 51.28, 14.98, 51.0, 14.83, 50.87, // Neiße
        14.6, 50.92, 14.32, 51.03, 14.3, 50.9, 13.9, 50.78, 13.45, 50.6, 13.0, 50.41, 12.5, 50.38, 12.3, 50.2, 12.1, 50.3, // Erzgebirge
        12.2, 50.1, 12.5, 49.93, 12.42, 49.72, 12.67, 49.42, 13.03, 49.28, 13.4, 48.98, 13.84, 48.77, // Bayerischer Wald
        13.5, 48.55, 13.42, 48.38, 13.03, 48.25, 12.77, 48.12, 13.0, 47.85, 13.09, 47.62, 13.03, 47.47, 12.78, 47.66, 12.2, 47.6, // Inn, Salzach
        11.6, 47.57, 11.4, 47.43, 11.0, 47.39, 10.45, 47.54, 10.45, 47.38, 10.2, 47.27, 9.97, 47.5, 9.72, 47.53, // Alpen
        9.25, 47.66, 8.85, 47.65, 8.6, 47.8, 8.4, 47.57, 7.6, 47.58, // Bodensee, Hochrhein
        7.55, 47.75, 7.58, 48.05, 7.79, 48.5, 7.8, 48.62, 8.23, 48.97, // Oberrhein
        7.4, 49.17, 7.0, 49.12, 6.7, 49.2, 6.37, 49.47, 6.52, 49.72, 6.2, 49.95, 6.13, 50.14, // Pfalz, Saar, Mosel, Our
        6.38, 50.35, 6.2, 50.55, 6.02, 50.75, 5.87, 51.03, 6.1, 51.2, 6.22, 51.45, 5.96, 51.82, // Eifel, Niederrhein
        6.4, 51.86, 6.75, 51.92, 7.05, 52.25, 6.7, 52.5, 6.72, 52.64, 7.05, 52.65, 7.2, 53.2, 6.9, 53.35, // Westfalen, Ems
    ).chunked(2) { (lon, lat) -> GeoPoint(lat, lon) }

    /** Zählt, wie oft der Umriss östlich von [point] seine Breite kreuzt: bei ungerader Zahl liegt er innen. */
    fun contains(point: GeoPoint): Boolean = corners.indices.count { i ->
        val a = corners[i]
        val b = corners[(i + 1) % corners.size]
        (a.lat > point.lat) != (b.lat > point.lat) && point.lon < a.lon + (point.lat - a.lat) / (b.lat - a.lat) * (b.lon - a.lon)
    } % 2 == 1
}

/** Liegt [point] in diesem Rechteck? Ost westlich von West heißt: über 180°. */
internal fun MapBounds.contains(point: GeoPoint): Boolean =
    point.lat in south..north && if (east < west) point.lon >= west || point.lon <= east else point.lon in west..east
