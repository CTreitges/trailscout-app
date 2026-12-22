package de.ctreitges.locuscraft.planner

import de.ctreitges.locuscraft.routing.Route
import de.ctreitges.locuscraft.track.Elevation
import de.ctreitges.locuscraft.track.ElevationProfile
import de.ctreitges.locuscraft.track.ElevationSample

/** Höhenprofil der geplanten Route aus den Höhen der Routing-Kachel (offline); null, wenn die Kachel keine liefert. */
fun Route.elevationProfile(): ElevationProfile? =
    Elevation.profile(points.map { ElevationSample(it.lat, it.lon, it.elevationM) })
