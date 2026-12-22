package de.ctreitges.locuscraft.navigation

import de.ctreitges.locuscraft.routing.TurnHint
import de.ctreitges.locuscraft.track.GeoPoint

/** Standort-Fix für die Führung, unabhängig von Android; [accuracyM] = Genauigkeit laut GPS, falls bekannt. */
data class NavFix(val lat: Double, val lon: Double, val accuracyM: Double? = null) {
    val point: GeoPoint get() = GeoPoint(lat, lon)
}

/** Ansage für die Sprachausgabe; [hintIndex] = Index in `Route.hints`, falls sie zu einer Abbiegung gehört. */
data class Announcement(val kind: Kind, val text: String, val hintIndex: Int? = null) {
    enum class Kind {
        START, PRE, NOW, DESTINATION_AHEAD, ARRIVAL, OFF_ROUTE, BACK_ON_ROUTE,

        /** [GuidanceSession]: Neuberechnung beginnt bzw. ist nicht möglich. */
        REROUTING, REROUTE_FAILED,
    }
}

/**
 * Fortschritt auf einer Linie: [alongM] Laufmeter ab Start, [remainingM] bis zum Ende, [remainingS] Restzeit (null,
 * wenn die Linie keine Zeiten hat), [offsetM] Abstand des Standorts zur Linie, [snapped] nächster Punkt der Linie
 * (Ziel der Luftlinien-Führung, wenn keine Neuberechnung möglich ist).
 */
data class Progress(
    val alongM: Double,
    val remainingM: Double,
    val remainingS: Double?,
    val offsetM: Double,
    val snapped: GeoPoint,
)

/** Nächste Abbiegung für die große Anzeige: [label] ohne Entfernung, z. B. „Links abbiegen“. */
data class UpcomingTurn(val hintIndex: Int, val hint: TurnHint, val distanceM: Double, val label: String)

/** Ergebnis eines Fixes bei der Routen-Navigation. */
data class NavUpdate(
    val progress: Progress,
    val nextTurn: UpcomingTurn?,
    val offRoute: Boolean,
    val arrived: Boolean,
    val announcements: List<Announcement>,
)

/** Ergebnis eines Fixes beim Track folgen. */
data class TrackUpdate(
    val progress: Progress,
    val offTrack: Boolean,
    val finished: Boolean,
    val announcements: List<Announcement>,
)
