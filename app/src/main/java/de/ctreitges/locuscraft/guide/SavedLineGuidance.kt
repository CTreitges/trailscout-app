package de.ctreitges.locuscraft.guide

import de.ctreitges.locuscraft.library.TrackActivity
import de.ctreitges.locuscraft.navigation.GuidanceRules
import de.ctreitges.locuscraft.navigation.GuidanceTarget
import de.ctreitges.locuscraft.navigation.reverseTrack
import de.ctreitges.locuscraft.routing.RouteMatch
import de.ctreitges.locuscraft.routing.RouteMatcher
import de.ctreitges.locuscraft.routing.RouteResult
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.track.GeoPoint

/** Ergebnis von [SavedLineGuidance.prepare]. */
sealed interface LineStart {
    /** Losgehen; [silent] = warum es keine Abbiege-Ansagen gibt (null = mit Ansagen). */
    data class Ready(val target: GuidanceTarget, val silent: RouteMatch.Reason?) : LineStart
    data object TooShort : LineStart
    data object Cancelled : LineStart
}

/**
 * Macht aus einer gespeicherten Linie ein Ziel für die Führung: möglichst mit Abbiege-Ansagen ([RouteMatcher]), sonst
 * „Track folgen“ mit dem Grund. Für genau einen Versuch; ohne Android. [compute] rechnet (blockierend),
 * [stopCompute] bricht die gerade laufende Rechnung ab.
 */
class SavedLineGuidance(
    private val compute: (List<GeoPoint>, RoutingProfile) -> RouteResult,
    private val stopCompute: () -> Unit,
) {
    @Volatile private var cancelled = false

    /** Von jedem Thread: beendet auch die Rechnungen, die der Matcher sonst noch nachschieben würde. */
    fun cancel() {
        cancelled = true
        stopCompute()
    }

    /** Blockiert, im Hintergrund aufrufen. [reversed] = vom Ende zum Anfang. */
    fun prepare(name: String, points: List<GeoPoint>, activity: TrackActivity, reversed: Boolean): LineStart {
        val back = reverseTrack(points) ?: return LineStart.TooShort
        val line = if (reversed) back else back.asReversed()
        val profile = profileOf(activity)
        return when (val match = RouteMatcher(::computeUnlessCancelled).match(line, profile)) {
            is RouteMatch.Guided -> LineStart.Ready(GuidanceTarget.FollowRoute(match.route), silent = null)
            is RouteMatch.TrackOnly -> LineStart.Ready(GuidanceTarget.FollowTrack(name, line, GuidanceRules.forProfile(profile)), match.reason)
            RouteMatch.Cancelled -> LineStart.Cancelled
        }.let { if (cancelled) LineStart.Cancelled else it }
    }

    private fun computeUnlessCancelled(points: List<GeoPoint>, profile: RoutingProfile): RouteResult {
        if (cancelled) return RouteResult.Cancelled
        val result = compute(points, profile)
        return if (cancelled) RouteResult.Cancelled else result
    }
}

fun profileOf(activity: TrackActivity): RoutingProfile = when (activity) {
    TrackActivity.WALK -> RoutingProfile.HIKING
    TrackActivity.BIKE -> RoutingProfile.BIKE
}
