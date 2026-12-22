package de.ctreitges.locuscraft.routing.files

import android.content.res.Resources
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.routing.TileName

/**
 * Routing-Gebiete in Worten: für die Kacheln in und um Deutschland bekannte Orte („Nordwesten: Eifel, Köln, …“, Audit
 * V22), sonst die Gradangabe. Ein Gebiet ist 5° × 5° groß; der Kachelname nennt seine Südwest-Ecke.
 */
object RoutingAreas {
    /** Kachel → Text; die genannten Orte prüft `RoutingAreasTest` gegen das Gebiet. */
    val NAMES: Map<String, Int> = mapOf(
        "E0_N45" to R.string.set_area_e0_n45,
        "E0_N50" to R.string.set_area_e0_n50,
        "E5_N45" to R.string.set_area_e5_n45,
        "E5_N50" to R.string.set_area_e5_n50,
        "E5_N55" to R.string.set_area_e5_n55,
        "E10_N45" to R.string.set_area_e10_n45,
        "E10_N50" to R.string.set_area_e10_n50,
        "E10_N55" to R.string.set_area_e10_n55,
        "E15_N45" to R.string.set_area_e15_n45,
        "E15_N50" to R.string.set_area_e15_n50,
    )

    fun text(resources: Resources, name: String): String {
        NAMES[name]?.let { return resources.getString(it) }
        val area = TileName.area(name) ?: return name
        val (latFrom, latTo) = RoutingTiles.span(area.south)
        val (lonFrom, lonTo) = RoutingTiles.span(area.west)
        val lat = resources.getString(if (area.south < 0) R.string.routing_south else R.string.routing_north, latFrom, latTo)
        val lon = resources.getString(if (area.west < 0) R.string.routing_west else R.string.routing_east, lonFrom, lonTo)
        return resources.getString(R.string.routing_area, lat, lon)
    }
}
