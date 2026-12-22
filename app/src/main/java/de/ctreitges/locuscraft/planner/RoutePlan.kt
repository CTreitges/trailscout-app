package de.ctreitges.locuscraft.planner

import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.TrackStats

/** Rolle eines Planerpunkts; ergibt sich aus seiner Stelle in der Liste. */
enum class PlanRole { START, VIA, DESTINATION }

/** Was das nächste Tippen auf die Karte bewirkt (für den Hinweis in der Planer-Leiste). */
enum class NextTap { SET_START, SET_DESTINATION, ADD_VIA, MOVE_SELECTED }

/**
 * Eine geplante Route vor dem Rechnen: Punkte in Reihenfolge (erster = Start, letzter = Ziel, dazwischen
 * Zwischenpunkte), Profil und der zum Verschieben gewählte Punkt. Reine Regeln ohne Android (Garmin-Leitplanke);
 * jede Änderung liefert einen neuen Plan.
 *
 * Bedienung: Tippen setzt erst den Start, dann das Ziel, danach Zwischenpunkte — eingefügt dort, wo sie den kleinsten
 * Umweg (Luftlinie) machen. Tippen auf einen Planerpunkt wählt ihn; das nächste Tippen auf die Karte verschiebt ihn
 * (sichtbare Alternative zum Ziehen, ui-ux-guidelines 3.12).
 */
data class RoutePlan(
    val points: List<GeoPoint> = emptyList(),
    val profile: RoutingProfile = RoutingProfile.HIKING,
    val selected: Int? = null,
    /** Mit „Andere Strecke“ gewählte Variante der Engine; 0 = die beste. Gilt nur für genau diese Punkte. */
    val alternative: Int = 0,
) {
    /** Start und Ziel gesetzt: es lässt sich rechnen. */
    val canRoute: Boolean get() = points.size >= 2

    val nextTap: NextTap
        get() = when {
            selected != null -> NextTap.MOVE_SELECTED
            points.isEmpty() -> NextTap.SET_START
            points.size == 1 -> NextTap.SET_DESTINATION
            else -> NextTap.ADD_VIA
        }

    fun role(index: Int): PlanRole = when {
        index == 0 -> PlanRole.START
        index == points.lastIndex -> PlanRole.DESTINATION
        else -> PlanRole.VIA
    }

    /** Tippen auf die Karte: gewählten Punkt verschieben, sonst Punkt hinzufügen. */
    fun tap(point: GeoPoint): RoutePlan = selected?.let { move(it, point) } ?: add(point)

    /** Start, dann Ziel, danach Zwischenpunkt an der Stelle mit dem kleinsten Umweg (nie vor den Start, nie hinters Ziel). */
    fun add(point: GeoPoint): RoutePlan {
        if (points.size < 2) return copy(points = points + point, selected = null)
        val at = (1..points.lastIndex).minBy { i -> detour(points[i - 1], point, points[i]) }
        return copy(points = points.toMutableList().apply { add(at, point) }, selected = null)
    }

    fun move(index: Int, point: GeoPoint): RoutePlan {
        if (index !in points.indices) return copy(selected = null)
        return copy(points = points.toMutableList().apply { set(index, point) }, selected = null)
    }

    /** Punkt löschen; fällt der Start weg, wird der nächste Punkt zum Start (und entsprechend beim Ziel). */
    fun delete(index: Int): RoutePlan {
        if (index !in points.indices) return copy(selected = null)
        return copy(points = points.filterIndexed { i, _ -> i != index }, selected = null)
    }

    /** Punkt zum Verschieben/Löschen wählen; derselbe Punkt noch einmal hebt die Wahl auf. */
    fun select(index: Int): RoutePlan = copy(selected = if (index == selected || index !in points.indices) null else index)

    /** „Mein Standort als Start“: ersetzt den Start bzw. setzt ihn, wenn noch keiner da ist. */
    fun startAt(point: GeoPoint): RoutePlan =
        copy(points = if (points.isEmpty()) listOf(point) else listOf(point) + points.drop(1), selected = null)

    /**
     * Punkt (z. B. eingegebene Koordinaten) als Ziel: ersetzt das Ziel, hängt es an einen einzelnen Start an; ohne
     * Punkte wird [from] (eigener Standort) der Start. Ohne Punkte und ohne [from] gibt es keinen Start → null.
     */
    fun destinationAt(point: GeoPoint, from: GeoPoint?): RoutePlan? = when {
        points.size >= 2 -> copy(points = points.dropLast(1) + point, selected = null)
        points.size == 1 -> copy(points = points + point, selected = null)
        from != null -> copy(points = listOf(from, point), selected = null)
        else -> null
    }

    /** Umkehren: Ziel wird Start, Start wird Ziel, Zwischenpunkte in umgekehrter Reihenfolge. */
    fun reversed(): RoutePlan = copy(points = points.asReversed().toList(), selected = null)

    /**
     * „Zurück zum Start“: der Start kommt noch einmal ans Ende, das bisherige Ziel wird Zwischenpunkt. Unverändert ohne
     * Ziel und wenn der Plan schon am Start endet.
     */
    fun backToStart(): RoutePlan =
        if (!canRoute || points.first() == points.last()) this else copy(points = points + points.first(), selected = null)

    fun withProfile(profile: RoutingProfile): RoutePlan = copy(profile = profile)

    private fun detour(a: GeoPoint, p: GeoPoint, b: GeoPoint): Double =
        TrackStats.distanceMeters(a, p) + TrackStats.distanceMeters(p, b) - TrackStats.distanceMeters(a, b)
}
