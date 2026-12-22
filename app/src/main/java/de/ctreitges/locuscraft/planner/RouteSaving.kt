package de.ctreitges.locuscraft.planner

import de.ctreitges.locuscraft.library.TrackActivity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackKind
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.library.TrackState
import de.ctreitges.locuscraft.recording.SaveForm
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.track.GeoPoint

/** Geplante Route als Track der Bibliothek (Art ROUTE): Zeile und Linienpunkte; Ordner setzt die Datenbank. */
object RouteSaving {
    fun activity(profile: RoutingProfile): TrackActivity = when (profile) {
        RoutingProfile.HIKING -> TrackActivity.WALK
        RoutingProfile.BIKE -> TrackActivity.BIKE
    }

    /** Vorbelegung des Speichern-Formulars: Aktivität aus dem Profil, Ordner [folder] (z. B. „Routen“). */
    fun form(state: PlanState.Ready, name: String, folder: String) =
        SaveForm(name = name, description = "", activity = activity(state.route.profile), folder = folder)

    /**
     * Track und Punkte zum Einfügen; leerer Name → [fallbackName]. Linienpunkte ohne Zeit (0 = unbekannt), Höhe aus der
     * Kachel; abseits liegender Start/Ziel als Luftlinie dabei ([Planner.linePoints]).
     */
    fun track(state: PlanState.Ready, form: SaveForm, fallbackName: String, nowMillis: Long): Pair<TrackEntity, List<TrackPointEntity>> {
        val route = state.route
        val track = TrackEntity(
            name = form.name.trim().ifEmpty { fallbackName },
            startedAtMillis = nowMillis,
            description = form.description.trim(),
            activity = form.activity,
            state = TrackState.SAVED,
            kind = TrackKind.ROUTE,
            plannedDurationS = route.durationS,
            plannedAscentM = route.ascentM,
        )
        val elevation = route.points.associate { GeoPoint(it.lat, it.lon) to it.elevationM }
        val points = Planner.linePoints(state).map { p ->
            TrackPointEntity(trackId = 0, lat = p.lat, lon = p.lon, timeMillis = 0, altitudeM = elevation[p])
        }
        return track to points
    }
}
