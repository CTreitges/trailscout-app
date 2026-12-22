package de.ctreitges.locuscraft.planner

import de.ctreitges.locuscraft.io.GeoLibrary
import de.ctreitges.locuscraft.library.Library
import de.ctreitges.locuscraft.library.TrackActivity
import de.ctreitges.locuscraft.library.TrackKind
import de.ctreitges.locuscraft.library.TrackState
import de.ctreitges.locuscraft.routing.Route
import de.ctreitges.locuscraft.routing.RoutePoint
import de.ctreitges.locuscraft.routing.RoutingProfile
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Geplante Route → Track der Art ROUTE (Bibliothek) und GPX-Inhalt zum Teilen. */
class RouteSavingTest {
    private val start = GeoPoint(50.0, 7.0)
    private val end = GeoPoint(50.0, 7.01)

    private fun ready(profile: RoutingProfile, offRoadStart: Boolean): PlanState.Ready {
        val line = listOf(RoutePoint(50.001, 7.0, 410.0), RoutePoint(50.001, 7.005, null), RoutePoint(50.0, 7.01, 430.0))
        val route = Route(profile, listOf(start, end), line, lengthM = 800, durationS = 720, ascentM = 25, hints = emptyList())
        return PlanState.Ready(route, if (offRoadStart) Planner.offRoad(route.waypoints, route) else emptyList())
    }

    @Test
    fun routeBecomesSavedTrackOfKindRoute() {
        val state = ready(RoutingProfile.BIKE, offRoadStart = false)
        val form = RouteSaving.form(state, "Route 01.12.2026 18:00", "Routen")
        assertEquals(TrackActivity.BIKE, form.activity)
        assertEquals("Routen", form.folder)
        val (track, points) = RouteSaving.track(state, form.copy(name = "  Runde  "), "Ersatz", nowMillis = 42)
        assertEquals("Runde", track.name)
        assertEquals(TrackKind.ROUTE, track.kind)
        assertEquals(TrackState.SAVED, track.state)
        assertEquals(720, track.plannedDurationS)
        assertEquals(25, track.plannedAscentM)
        assertEquals(42L, track.startedAtMillis)
        assertEquals(0L, track.activeMillis) // keine Aufzeichnung: zählt nicht als „zuletzt aufgezeichnet“
        assertEquals(3, points.size)
        assertTrue(points.all { it.timeMillis == 0L })
        assertEquals(410.0, points[0].altitudeM!!, 0.0)
        assertNull(points[1].altitudeM)
    }

    @Test
    fun emptyNameUsesFallbackAndHikingIsWalk() {
        val state = ready(RoutingProfile.HIKING, offRoadStart = false)
        val form = RouteSaving.form(state, "", "")
        assertEquals(TrackActivity.WALK, form.activity)
        assertEquals("Route 01.12.", RouteSaving.track(state, form, "Route 01.12.", 0).first.name)
    }

    @Test
    fun offRoadStartIsPartOfTheSavedLine() {
        val state = ready(RoutingProfile.HIKING, offRoadStart = true)
        val (_, points) = RouteSaving.track(state, RouteSaving.form(state, "R", ""), "R", 0)
        assertEquals(start.lat, points.first().lat, 0.0) // Luftlinie vom Start zum Weg
        assertEquals(4, points.size) // Ziel liegt auf dem Weg: nichts angehängt
    }

    @Test
    fun libraryShowsPlannedDurationAndGpxHasTheLine() {
        val state = ready(RoutingProfile.HIKING, offRoadStart = false)
        val (track, points) = RouteSaving.track(state, RouteSaving.form(state, "R", ""), "R", 0)
        assertEquals(720_000L, Library.summary(track, points).durationMillis)
        val doc = GeoLibrary.document("R", listOf(track to points), emptyList())
        assertEquals(1, doc.tracks.size)
        assertEquals(3, doc.tracks[0].segments.single().size)
        assertNull("geplante Route hat keine Zeiten", doc.tracks[0].segments.single()[0].timeMillis)
    }

    /**
     * Container-Fund 01.12.: Planer zeigte die Engine-Länge (1,1 km), die Bibliothek danach die Länge der gespeicherten
     * Linie samt Luftlinie (1,2 km). Planer, Speichern-Meldung und Bibliothek nutzen jetzt dieselbe Zahl ([PlanState.Ready.totalM]).
     */
    @Test
    fun plannerShowsTheSameLengthAsTheLibrary() {
        val state = ready(RoutingProfile.HIKING, offRoadStart = true)
        val (track, points) = RouteSaving.track(state, RouteSaving.form(state, "R", ""), "R", 0)
        assertEquals(Library.summary(track, points).lengthM, state.totalM.toDouble(), 1.0)
        assertTrue("Luftlinie zum Start zählt mit", state.totalM > state.copy(offRoad = emptyList()).totalM + 100)
        assertTrue(state.totalM != state.route.lengthM) // Engine-Länge (800) ist nicht die angezeigte
    }
}
