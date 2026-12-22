package de.ctreitges.locuscraft.map

import java.io.File

/** Wofür die OpenAndroMaps-Karte gezeichnet wird: Wanderwege oder Radwege im Vordergrund. */
enum class MapViewMode {
    HIKING,
    CYCLING,
    ;

    companion object {
        fun fromName(name: String?): MapViewMode = entries.find { it.name == name } ?: HIKING
    }
}

/** Höhendaten für den Bergschatten: Ordner und die darin geladenen Gebiete (`N50E006`). */
data class Relief(val dir: File, val areas: List<String>)

/**
 * Aussehen der OpenAndroMaps-Karte (TF-MAPVIEW). Teil von [MapSource.OpenAndroMaps]: Ändert es sich, ist es eine andere
 * Karte, und sie wird neu gezeichnet. [relief] = null: ohne Bergschatten.
 */
data class MapLook(
    val mode: MapViewMode = MapViewMode.HIKING,
    /** Markierte Wege breiter und farbiger zeichnen (nur mit Elevate). */
    val strongRoutes: Boolean = false,
    val relief: Relief? = null,
) {
    companion object {
        /** Bergschatten gibt es nur, wenn er eingeschaltet ist und wenigstens ein Gebiet geladen ist. */
        fun of(mode: MapViewMode, strongRoutes: Boolean, shade: Boolean, demDir: File, demAreas: List<String>): MapLook =
            MapLook(mode, strongRoutes, if (shade && demAreas.isNotEmpty()) Relief(demDir, demAreas.sorted()) else null)
    }
}
