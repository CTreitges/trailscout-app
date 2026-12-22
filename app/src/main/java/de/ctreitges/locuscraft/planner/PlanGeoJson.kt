package de.ctreitges.locuscraft.planner

import de.ctreitges.locuscraft.track.GeoPoint
import java.util.Locale

/** GeoJSON für die Planer-Ebenen: Linie, gestrichelte Luftlinien und Planerpunkte. */
object PlanGeoJson {
    const val EMPTY = """{"type":"FeatureCollection","features":[]}"""

    /** Farben der Punkte: Start grün, Ziel rot, Zwischenpunkte in der Linienfarbe — Buchstabe/Zahl zusätzlich (nicht nur Farbe). */
    const val START_COLOR = "#1B7F3B"
    const val DESTINATION_COLOR = "#C62828"
    const val VIA_COLOR = "#1A56DB"

    fun line(points: List<GeoPoint>): String =
        if (points.size < 2) EMPTY else collection(listOf(lineFeature(listOf(points))))

    fun offRoad(pieces: List<OffRoad>): String =
        if (pieces.isEmpty()) EMPTY else collection(listOf(lineFeature(pieces.map { listOf(it.from, it.to) })))

    /**
     * Planerpunkte mit `index` (zum Antippen), `label` („S“, „1“ …, „Z“), `color` und `selected`. Ein einzelner Punkt
     * ist der Start.
     */
    fun points(plan: RoutePlan): String = collection(
        plan.points.mapIndexed { i, p ->
            """{"type":"Feature","properties":{"index":$i,"label":"${label(plan, i)}","color":"${color(plan, i)}","selected":${i == plan.selected}},""" +
                """"geometry":{"type":"Point","coordinates":${coordinate(p)}}}"""
        },
    )

    /** Beschriftung des Planerpunkts [i]: „S“, Zahl, „Z“. */
    fun label(plan: RoutePlan, i: Int): String = when (plan.role(i)) {
        PlanRole.START -> "S"
        PlanRole.DESTINATION -> "Z"
        PlanRole.VIA -> i.toString()
    }

    /** Farbe des Planerpunkts [i] (#RRGGBB). */
    fun color(plan: RoutePlan, i: Int): String = when (plan.role(i)) {
        PlanRole.START -> START_COLOR
        PlanRole.DESTINATION -> DESTINATION_COLOR
        PlanRole.VIA -> VIA_COLOR
    }

    private fun collection(features: List<String>) =
        features.joinToString(",", """{"type":"FeatureCollection","features":[""", "]}")

    private fun lineFeature(lines: List<List<GeoPoint>>): String {
        val coordinates = lines.joinToString(",", "[", "]") { line -> line.joinToString(",", "[", "]") { coordinate(it) } }
        return """{"type":"Feature","properties":{},"geometry":{"type":"MultiLineString","coordinates":$coordinates}}"""
    }

    private fun coordinate(p: GeoPoint) = String.format(Locale.ROOT, "[%.7f,%.7f]", p.lon, p.lat)
}
