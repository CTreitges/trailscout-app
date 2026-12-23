package de.ctreitges.locuscraft.ui

import de.ctreitges.locuscraft.location.LocationController
import de.ctreitges.locuscraft.location.LocationState
import de.ctreitges.locuscraft.location.PointHere

/**
 * „Punkt hier“ getippt; [saidM] = „Trotzdem speichern“ in der Meldung, die diese Genauigkeit nannte. Beide prüfen die
 * Position in dem Moment neu: Eine inzwischen alte speichert auch der zweite Knopf nicht, und ist sie deutlich gröber
 * als genannt, fragt die Meldung mit dem neuen Wert noch einmal.
 */
internal fun pointHere(
    location: LocationController,
    messages: MapMessages,
    askPermission: () -> Unit,
    saidM: Float? = null,
    save: (lat: Double, lon: Double) -> Unit,
) {
    val here = location.lastFix()
    val answer = LocationState.pointHere(location.access, location.fix, location.locationOn, here?.accuracyM)
    when {
        answer == PointHere.ASK_PERMISSION -> askPermission()
        answer == PointHere.SAVE || (answer == PointHere.TOO_INEXACT && LocationState.stillAgreed(saidM, here?.accuracyM)) ->
            if (here != null) save(here.point.lat, here.point.lon) else messages.sayPointHere(PointHere.NO_FIX)
        else -> messages.sayPointHere(answer, here?.accuracyM)
    }
}
