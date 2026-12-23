package de.ctreitges.locuscraft.guide

import de.ctreitges.locuscraft.navigation.Announcement
import de.ctreitges.locuscraft.navigation.GuidanceView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Zahlen der Navigationsanzeige (M2b Teil 2): gerundet, deutsch, nie „0 m“ vor einer Abbiegung. */
class NavFormatTest {
    @Test
    fun turnDistanceRoundsToTenMetersUnderOneKilometer() {
        assertEquals("10\u00A0m", NavFormat.turnDistance(0.0))
        assertEquals("10\u00A0m", NavFormat.turnDistance(3.0))
        assertEquals("120\u00A0m", NavFormat.turnDistance(118.0))
        assertEquals("990\u00A0m", NavFormat.turnDistance(994.0))
        assertEquals("1,0\u00A0km", NavFormat.turnDistance(996.0))
        assertEquals("2,4\u00A0km", NavFormat.turnDistance(2370.0))
    }

    @Test
    fun remainingShowsTimeOnlyWhenKnown() {
        assertEquals("2,3\u00A0km · 35\u00A0min", NavFormat.remaining(2300.0, 2100.0))
        assertEquals("850\u00A0m", NavFormat.remaining(850.0, null))
        assertEquals("0\u00A0m · 0\u00A0min", NavFormat.remaining(-3.0, -1.0))
    }

    @Test
    fun beelineNamesDistanceAndDirection() {
        assertEquals("80\u00A0m Richtung Nordost", NavFormat.beeline(78.0, 40.0))
    }

    @Test
    fun onlyLeavingATrackBeeps() {
        val off = listOf(Announcement(Announcement.Kind.OFF_ROUTE, "x"))
        val track = view(isTrack = true)
        assertTrue(NavFormat.needsBeep(track, off))
        assertFalse("Route: Neuberechnung statt Ton", NavFormat.needsBeep(view(isTrack = false), off))
        assertFalse(NavFormat.needsBeep(track, listOf(Announcement(Announcement.Kind.BACK_ON_ROUTE, "x"))))
    }

    private fun view(isTrack: Boolean) = GuidanceView(
        isTrack = isTrack, title = null, line = emptyList(), lineVersion = 0, nextTurn = null, remainingM = 0.0,
        remainingS = null, off = true, offsetM = 50.0, rerouting = false, beeline = null, finished = false, waitingForFix = false,
    )
}
