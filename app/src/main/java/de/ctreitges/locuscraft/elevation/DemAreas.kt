package de.ctreitges.locuscraft.elevation

import kotlin.math.floor

/** Welche Höhengebiete der Nutzer zum Laden angeboten bekommt. */
object DemAreas {
    /**
     * Das Gebiet um [lat]/[lon] und die drei, die am nächsten liegen (Seite, Höhe, Ecke): genug für einen Tag draußen
     * in jeder Richtung, ohne eine lange Liste. Das Gebiet selbst steht vorn.
     */
    fun around(lat: Double, lon: Double): List<String> {
        val here = requireNotNull(DemTile.area(DemTile.forPoint(lat, lon)))
        val south = here.south + if (lat - floor(lat) >= HALF) 1 else -1
        val west = here.west + if (lon - floor(lon) >= HALF) 1 else -1
        return listOf(here, DemArea(here.south, west), DemArea(south, here.west), DemArea(south, west))
            .filter { it.south in -90..89 && it.west in -180..179 }
            .map(DemTile::name)
    }

    private const val HALF = 0.5
}
