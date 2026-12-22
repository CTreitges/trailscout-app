package de.ctreitges.locuscraft.measure

import de.ctreitges.locuscraft.planner.OffRoad
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.TrackStats
import kotlin.math.roundToInt

/**
 * Strecke messen: angetippte Punkte in Reihenfolge, Entfernung als Summe der Luftlinien. Reine Regeln ohne Android;
 * jede Änderung liefert einen neuen Stand.
 */
data class MeasureState(val points: List<GeoPoint> = emptyList()) {
    /** Entfernung in Metern; mit keinem oder einem Punkt 0. Anzeige über `PlanFormat.distance`. */
    val lengthM: Int get() = TrackStats.lengthMeters(points).roundToInt()

    /** Luftlinien zwischen den Punkten für `MapLayers.showPlan`. */
    val lines: List<OffRoad> get() = points.zipWithNext(::OffRoad)

    val canUndo: Boolean get() = points.isNotEmpty()

    fun tap(point: GeoPoint): MeasureState = copy(points = points + point)

    /** Letzten Punkt zurücknehmen; ohne Punkte unverändert. */
    fun undo(): MeasureState = copy(points = points.dropLast(1))
}
