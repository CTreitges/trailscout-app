package de.ctreitges.locuscraft.elevation.files

import android.content.res.Resources
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.elevation.DemTile
import kotlin.math.abs

/** Höhengebiete in Worten: im Westen Deutschlands bekannte Orte, sonst die Gradangabe (wie `RoutingAreas`). */
object ElevationAreas {
    /** Gebiet → Orte; `ElevationAreasTest` prüft jeden Ort gegen das Gebiet. */
    val NAMES: Map<String, Int> = mapOf(
        "N49E006" to R.string.view_area_n49e006,
        "N49E007" to R.string.view_area_n49e007,
        "N49E008" to R.string.view_area_n49e008,
        "N49E009" to R.string.view_area_n49e009,
        "N50E005" to R.string.view_area_n50e005,
        "N50E006" to R.string.view_area_n50e006,
        "N50E007" to R.string.view_area_n50e007,
        "N50E008" to R.string.view_area_n50e008,
        "N50E009" to R.string.view_area_n50e009,
        "N51E006" to R.string.view_area_n51e006,
        "N51E007" to R.string.view_area_n51e007,
        "N51E008" to R.string.view_area_n51e008,
        "N51E009" to R.string.view_area_n51e009,
    )

    fun text(resources: Resources, name: String): String {
        NAMES[name]?.let { return resources.getString(it) }
        val area = DemTile.area(name) ?: return name
        val lat = degrees(area.south)
        val lon = degrees(area.west)
        return resources.getString(
            R.string.routing_area,
            resources.getString(if (area.south < 0) R.string.routing_south else R.string.routing_north, lat.first, lat.last),
            resources.getString(if (area.west < 0) R.string.routing_west else R.string.routing_east, lon.first, lon.last),
        )
    }

    /** Ein Grad ab [from] ohne Vorzeichen, kleinere Zahl zuerst. */
    private fun degrees(from: Int): IntRange = minOf(abs(from), abs(from + 1)).let { it..it + 1 }
}
