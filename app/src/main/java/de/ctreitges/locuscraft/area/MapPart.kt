package de.ctreitges.locuscraft.area

import de.ctreitges.locuscraft.map.MapBounds
import de.ctreitges.locuscraft.map.MapFiles

/**
 * Die drei OpenAndroMaps-Karten für Deutschland, die die App anbietet (`docs/design/data-and-guides.md` A.5).
 * [bounds] = Gebiet laut Datei-Kopf, [zipBytes] = Größe zum Laden, [mapBytes] = entpackte Karte; gemessen am
 * 22.12.2026. Eingebaut, damit vor dem Tipp nichts ins Netz geht.
 */
enum class MapPart(val fileName: String, val bounds: MapBounds, val zipBytes: Long, val mapBytes: Long) {
    NORTH("Germany-North", MapBounds(west = 5.70, south = 50.11, east = 15.20, north = 55.15), 1_900_667_249, 2_515_000_000),
    MID("Germany-Mid", MapBounds(west = 5.58, south = 49.00, east = 15.20, north = 51.77), 1_635_730_571, 2_155_000_000),
    SOUTH("Germany-South", MapBounds(west = 5.58, south = 47.20, east = 14.20, north = 50.50), 1_541_611_892, 2_023_000_000);

    companion object {
        private const val NORTH_FROM = 51.2
        private const val MID_FROM = 49.6

        /** Der Teil für eine Kartenmitte auf [lat]. Die Teile überlappen: Ein Ausschnitt bis 1,0 Grad liegt ganz in ihm. */
        fun forCenter(lat: Double): MapPart = when {
            lat >= NORTH_FROM -> NORTH
            lat >= MID_FROM -> MID
            else -> SOUTH
        }

        /** Der Teil hinter einer Kartendatei im App-Ordner („Germany-Mid.map“), sonst null. */
        fun ofFile(name: String): MapPart? = entries.firstOrNull { (it.fileName + MapFiles.OAM_EXTENSION).equals(name, ignoreCase = true) }
    }
}
