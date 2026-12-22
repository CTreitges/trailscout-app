package de.ctreitges.locuscraft.guide

import de.ctreitges.locuscraft.library.TrackActivity
import de.ctreitges.locuscraft.navigation.GuidanceRules
import de.ctreitges.locuscraft.navigation.GuidanceTarget
import de.ctreitges.locuscraft.routing.RouteMatch
import de.ctreitges.locuscraft.routing.RouteResult
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Gespeicherte Linie führen: Richtung, Grund ohne Ansagen, Abbruch auch zwischen zwei Rechnungen. */
class SavedLineGuidanceTest {
    private val line = List(30) { GeoPoint(50.0 + it * 0.001, 7.0 + (it % 3) * 0.0001) }

    private fun prepare(
        points: List<GeoPoint> = line,
        activity: TrackActivity = TrackActivity.WALK,
        reversed: Boolean = false,
        compute: (List<GeoPoint>, RoutingProfile) -> RouteResult,
    ) = SavedLineGuidance(compute) {}.prepare("Runde", points, activity, reversed)

    @Test
    fun withoutRoutingDataTheTrackIsFollowedAndTheReasonIsKnown() {
        val start = prepare(activity = TrackActivity.BIKE) { _, _ -> RouteResult.MissingTiles(listOf("E5_N50")) } as LineStart.Ready
        assertEquals(RouteMatch.Reason.NO_DATA, start.silent)
        assertEquals(GuidanceTarget.FollowTrack("Runde", line, GuidanceRules.BIKE), start.target)
    }

    @Test
    fun reversedStartsAtTheEnd() {
        val asked = mutableListOf<List<GeoPoint>>()
        val start = prepare(reversed = true) { points, _ ->
            asked += points
            RouteResult.MissingTiles(listOf("E5_N50"))
        } as LineStart.Ready
        assertEquals(line.asReversed(), (start.target as GuidanceTarget.FollowTrack).points)
        assertEquals(line.last(), asked.single().first())
        assertEquals(line.first(), asked.single().last())
    }

    @Test
    fun standingStillDoesNotCountAsAPoint() {
        val a = GeoPoint(50.0, 7.0)
        assertEquals(LineStart.TooShort, prepare(points = listOf(a, a, a)) { _, _ -> error("rechnet nicht") })
        assertEquals(LineStart.TooShort, prepare(points = emptyList()) { _, _ -> error("rechnet nicht") })
    }

    /** Die Engine stoppt nur die laufende Rechnung und liefert danach wieder Ergebnisse: Der Versuch muss trotzdem enden. */
    @Test
    fun cancelEndsTheWholeAttemptEvenIfTheEngineAnswers() {
        var calls = 0
        var stopped = 0
        lateinit var guidance: SavedLineGuidance
        guidance = SavedLineGuidance({ _, _ ->
            calls++
            guidance.cancel()
            RouteResult.Failed("falscher Weg")
        }) { stopped++ }
        assertEquals(LineStart.Cancelled, guidance.prepare("Runde", line, TrackActivity.WALK, reversed = false))
        assertEquals(1, calls)
        assertEquals(1, stopped)
    }

    @Test
    fun cancelBeforeTheFirstCalculationComputesNothing() {
        val guidance = SavedLineGuidance({ _, _ -> error("rechnet nicht") }) {}
        guidance.cancel()
        assertEquals(LineStart.Cancelled, guidance.prepare("Runde", line, TrackActivity.WALK, reversed = false))
    }

    @Test
    fun everyReasonHasItsOwnSentence() {
        val texts = RouteMatch.Reason.entries.map { it.text() }
        assertTrue(texts.none { it == 0 })
        assertEquals(texts.size, texts.toSet().size)
    }
}
