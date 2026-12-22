package de.ctreitges.locuscraft.navigation

import de.ctreitges.locuscraft.track.GeoPoint
import kotlin.math.max

/**
 * Führung entlang eines gespeicherten Tracks ohne Neuberechnung: Warnung beim Verlassen (mit Abstand), Entwarnung bei
 * Rückkehr, Ansage am Ende. Gleiche Hysterese wie bei der Route ([DeviationDetector]); reine Logik ohne Android.
 */
class TrackGuide(points: List<GeoPoint>, val rules: GuidanceRules = GuidanceRules.FOOT) {
    private val line = RouteLine(points)
    private val deviation = DeviationDetector(rules)
    private val tracker = LineTracker(line, rules)
    private var started = false
    private var finished = false

    val lengthM: Double get() = line.lengthM

    fun update(fix: NavFix): TrackUpdate {
        val located = tracker.locate(fix)
        val projection = located.projection
        val remainingM = max(0.0, line.lengthM - located.alongM)
        val out = mutableListOf<Announcement>()

        if (!finished) {
            if (!started) {
                started = true
                out += Announcement(Announcement.Kind.START, AnnouncementTexts.trackStart(line.lengthM))
            }
            when (deviation.update(projection.offsetM, fix.accuracyM)) {
                DeviationDetector.Change.LEFT ->
                    out += Announcement(Announcement.Kind.OFF_ROUTE, AnnouncementTexts.trackLeft(projection.offsetM))
                DeviationDetector.Change.RETURNED ->
                    out += Announcement(Announcement.Kind.BACK_ON_ROUTE, AnnouncementTexts.TRACK_BACK)
                null -> Unit
            }
            if (!deviation.isOff && remainingM <= rules.arrivalM) {
                finished = true
                out += Announcement(Announcement.Kind.ARRIVAL, AnnouncementTexts.TRACK_END)
            }
        }

        return TrackUpdate(
            progress = Progress(located.alongM, remainingM, null, projection.offsetM, projection.point),
            offTrack = deviation.isOff,
            finished = finished,
            announcements = out,
        )
    }
}
