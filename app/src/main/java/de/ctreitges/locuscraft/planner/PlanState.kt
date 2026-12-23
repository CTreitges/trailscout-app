package de.ctreitges.locuscraft.planner

import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.Library
import de.ctreitges.locuscraft.routing.Route
import de.ctreitges.locuscraft.routing.RouteResult
import de.ctreitges.locuscraft.routing.TileName
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.Measure
import de.ctreitges.locuscraft.track.TrackStats
import java.util.Locale
import kotlin.math.roundToInt

/** Stück Luftlinie abseits von Wegen: vom Planerpunkt zum nächsten Punkt der berechneten Linie. */
data class OffRoad(val from: GeoPoint, val to: GeoPoint) {
    val lengthM: Double get() = TrackStats.distanceMeters(from, to)
}

/** Warum keine Route da ist (der Text dazu kommt aus `strings.xml`). */
enum class PlanError { TIMEOUT, NO_ROUTE, FAILED }

/** Zustand der Planer-Leiste; reine Daten, die Oberfläche setzt die Texte. */
sealed interface PlanState {
    /** Noch kein Ziel gesetzt. */
    data object Idle : PlanState

    data object Computing : PlanState

    /** Routing-Daten fehlen ([broken] = vorhanden, aber kaputt/veraltet → neu laden). */
    data class NeedTiles(val tiles: List<String>, val broken: Boolean = false) : PlanState

    data class Ready(val route: Route, val offRoad: List<OffRoad>) : PlanState {
        val offRoadM: Int get() = offRoad.sumOf { it.lengthM }.toInt()

        /** Länge der Linie, wie sie gespeichert wird (mit Luftlinie zu abseits liegendem Start/Ziel) — gleiche Zahl wie in der Bibliothek. */
        val totalM: Int get() = TrackStats.lengthMeters(Planner.linePoints(this)).roundToInt()
    }

    data class Failed(val error: PlanError, val detail: String = "") : PlanState
}

/** Regeln des Planers zwischen Punkten, Kacheln und Engine (ohne Android). */
object Planner {
    /** Ab dieser Entfernung zur Linie zeigt der Planer die gestrichelte Luftlinie (darunter ist es GPS-Ungenauigkeit). */
    const val OFF_ROAD_MIN_M = 15.0

    /** Vor dem Rechnen: welche Kacheln für den Plan fehlen (Luftlinie über Kachelgrenzen mitgezählt). */
    fun missingTiles(plan: RoutePlan, loaded: Set<String>): List<String> =
        if (plan.canRoute) TileName.tilesFor(plan.points).filterNot { it in loaded } else emptyList()

    /**
     * Was „Routing-Daten laden“ nacheinander lädt: bei kaputten Daten alle genannten Kacheln (die Engine nennt die
     * kaputte nicht immer), sonst alle fehlenden (Review PR #15: vorher nur die erste).
     */
    fun tilesToLoad(need: PlanState.NeedTiles, loaded: Set<String>): List<String> =
        if (need.broken) need.tiles else need.tiles.filterNot { it in loaded }

    /** Vorgeschlagener Ordner beim Speichern: [default] („Routen“), außer es gibt ihn als ausgeblendeten Ordner. */
    fun saveFolder(default: String, folders: List<FolderEntity>): String =
        if (Library.isHiddenFolder(default, folders)) "" else default

    /**
     * Ergebnis der Engine → Zustand; `null` bei [RouteResult.Cancelled] (eine neuere Berechnung läuft schon).
     * Bei kaputten Kacheln bietet der Planer die vermerkten zum Neuladen an ([RouteResult.BrokenTiles.tiles]), ohne
     * Vermerk alle Kacheln der Route.
     */
    fun stateOf(result: RouteResult, plan: RoutePlan): PlanState? = when (result) {
        is RouteResult.Success -> PlanState.Ready(result.route, offRoad(result.route.waypoints, result.route))
        is RouteResult.MissingTiles -> PlanState.NeedTiles(result.tiles)
        is RouteResult.BrokenTiles -> PlanState.NeedTiles(result.tiles.ifEmpty { TileName.tilesFor(plan.points) }, broken = true)
        RouteResult.Timeout -> PlanState.Failed(PlanError.TIMEOUT)
        RouteResult.Cancelled -> null
        is RouteResult.NoRoute -> PlanState.Failed(PlanError.NO_ROUTE, result.detail)
        is RouteResult.Failed -> PlanState.Failed(PlanError.FAILED, result.detail)
    }

    /**
     * Gestrichelte Luftlinien: je Planerpunkt, der weiter als [OFF_ROAD_MIN_M] von der Linie liegt, ein Stück zum
     * nächsten Linienpunkt (BRouter beginnt und endet am nächsten Weg).
     */
    fun offRoad(waypoints: List<GeoPoint>, route: Route): List<OffRoad> {
        if (route.points.isEmpty()) return emptyList()
        val line = route.points.map { GeoPoint(it.lat, it.lon) }
        return waypoints.mapNotNull { w ->
            val nearest = line.minBy { TrackStats.distanceMeters(w, it) }
            OffRoad(w, nearest).takeIf { it.lengthM > OFF_ROAD_MIN_M }
        }
    }

    /** Linie zum Speichern/Teilen: abseits liegender Start bzw. Ziel per Luftlinie angehängt, damit man dort ankommt. */
    fun linePoints(state: PlanState.Ready): List<GeoPoint> {
        val line = state.route.points.map { GeoPoint(it.lat, it.lon) }
        val waypoints = state.route.waypoints
        val start = state.offRoad.firstOrNull { it.from == waypoints.first() }?.from
        val end = state.offRoad.lastOrNull { it.from == waypoints.last() }?.from
        return listOfNotNull(start) + line + listOfNotNull(end)
    }
}

/** Anzeige der Routenwerte, deutsch und unabhängig von der Gerätesprache. */
object PlanFormat {
    /** „45 min“ bzw. „3 h 10 min“ (gerundet auf Minuten). */
    fun duration(seconds: Int): String {
        val minutes = (seconds + 30) / 60
        return if (minutes < 60) Measure.of(minutes, "min") else "${Measure.of(minutes / 60, "h")} ${Measure.of(minutes % 60, "min")}"
    }

    /** „850 m“ unter 1 km, sonst „12,3 km“. */
    fun distance(meters: Int): String =
        if (meters < 1000) Measure.of(meters, "m") else Measure.of(String.format(Locale.GERMANY, "%.1f", meters / 1000.0), "km")
}
