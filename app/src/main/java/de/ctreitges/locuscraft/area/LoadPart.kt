package de.ctreitges.locuscraft.area

import de.ctreitges.locuscraft.elevation.DemTile
import de.ctreitges.locuscraft.routing.TileName

/** Datenart eines Teils; die Reihenfolge hier ist die Reihenfolge beim Laden, das Kleinste zuerst. */
enum class PartKind { ELEVATION, ROUTING, MAP }

/** Ein Teil der Schlange: ein Höhengebiet (`N50E006`), eine Routing-Kachel (`E5_N50`) oder eine Karte (Name in [MapPart]). */
data class LoadPart(val kind: PartKind, val name: String) {
    val isValid: Boolean
        get() = when (kind) {
            PartKind.ELEVATION -> DemTile.isValid(name)
            PartKind.ROUTING -> TileName.isValid(name)
            PartKind.MAP -> MapPart.entries.any { it.name == name }
        }

    /** Nur dieser Teil, für [LoadPlan.size] und [LoadPlan.spaceBytes]. */
    internal fun asPlan() = LoadPlan(
        elevation = listOf(name).filter { kind == PartKind.ELEVATION },
        routing = listOf(name).filter { kind == PartKind.ROUTING },
        map = if (kind == PartKind.MAP) MapPart.valueOf(name) else null,
    )
}

/** Die Teile eines Plans in Ladereihenfolge. */
fun LoadPlan.parts(): List<LoadPart> = elevation.map { LoadPart(PartKind.ELEVATION, it) } +
    routing.map { LoadPart(PartKind.ROUTING, it) } + listOfNotNull(map?.let { LoadPart(PartKind.MAP, it.name) })

internal fun Collection<LoadPart>.size(): LoadSize = fold(LoadSize.NONE) { sum, part -> sum + part.asPlan().size }

/** Platz für alle Teile zusammen; die Reserve steckt in jedem [LoadPlan.spaceBytes] und zählt hier nur einmal. */
internal fun Collection<LoadPart>.spaceBytes(): Long {
    val reserve = LoadPlan(emptyList(), emptyList(), null).spaceBytes
    return reserve + sumOf { it.asPlan().spaceBytes - reserve }
}
