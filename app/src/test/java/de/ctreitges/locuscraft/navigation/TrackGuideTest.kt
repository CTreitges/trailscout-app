package de.ctreitges.locuscraft.navigation

import de.ctreitges.locuscraft.navigation.Announcement.Kind
import de.ctreitges.locuscraft.navigation.NavFixtures.offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Track folgen: Warnung beim Verlassen, Entwarnung bei Rückkehr, keine Neuberechnung. */
class TrackGuideTest {
    /** Track: 1000 m Ost, 500 m Nord. */
    private val track = NavFixtures.line(1000.0 to 0.0, 0.0 to 500.0)

    private fun at(eastM: Double, northM: Double) =
        offset(NavFixtures.origin, eastM, northM).let { NavFix(it.lat, it.lon, 5.0) }

    private fun TrackGuide.kinds(vararg fixes: NavFix) = fixes.flatMap { update(it).announcements }.map { it.kind }

    @Test
    fun startAnnouncesLength() {
        val guide = TrackGuide(track)
        assertEquals(listOf("Track folgen. 1,5 Kilometer."), guide.update(at(0.0, 0.0)).announcements.map { it.text })
        assertTrue(guide.update(at(10.0, 0.0)).announcements.isEmpty())
    }

    @Test
    fun warningWithDistanceWhenLeaving() {
        val guide = TrackGuide(track)
        (0..40).forEach { guide.update(at(it * 10.0, 0.0)) }
        val away = (1..30).map { guide.update(at(400.0, -2.0 * it)) }
        val warning = away.flatMap { it.announcements }.single()
        assertEquals(Kind.OFF_ROUTE, warning.kind)
        assertEquals("Achtung, Sie haben den Track verlassen. Abstand 50 Meter.", warning.text) // erkannt bei 46 m, auf 10 m gerundet
        assertTrue(away.last().offTrack)
    }

    @Test
    fun allClearWhenBack() {
        val guide = TrackGuide(track)
        guide.kinds(at(0.0, 0.0), at(100.0, -60.0), at(110.0, -60.0), at(120.0, -60.0))
        val back = listOf(guide.update(at(130.0, -5.0)), guide.update(at(140.0, 0.0))).flatMap { it.announcements }
        assertEquals(listOf(Kind.BACK_ON_ROUTE), back.map { it.kind })
        assertEquals("Wieder auf dem Track.", back.single().text)
        assertFalse(guide.update(at(150.0, 0.0)).offTrack)
    }

    @Test
    fun gpsJitterGivesNoWarning() {
        val guide = TrackGuide(track)
        val kinds = (0..100).flatMap { i -> guide.kinds(at(i * 10.0, if (i % 2 == 0) 25.0 else -25.0)) }
        assertEquals(listOf(Kind.START), kinds)
    }

    @Test
    fun endOfTrackOnce() {
        val guide = TrackGuide(track)
        val kinds = (0..100).flatMap { guide.kinds(at(it * 10.0, 0.0)) } +
            (0..50).flatMap { guide.kinds(at(1000.0, it * 10.0)) } +
            guide.kinds(at(1000.0, 505.0))
        assertEquals(listOf(Kind.START, Kind.ARRIVAL), kinds)
        assertTrue(guide.update(at(1000.0, 500.0)).finished)
    }

    @Test
    fun endCountsOnlyOnTheTrack() {
        val guide = TrackGuide(track)
        (0..130).forEach { guide.update(at(minOf(it * 10.0, 1000.0), maxOf(0.0, it * 10.0 - 1000.0))) } // bis (1000, 300)
        // 60 m neben dem Track: Warnung; dann 30 m daneben (Hysterese-Band, bleibt „verlassen“) bis auf Höhe des Endes
        val beside = listOf(350.0, 400.0, 450.0).map { guide.update(at(1060.0, it)) } +
            listOf(470.0, 490.0, 500.0).map { guide.update(at(1030.0, it)) }
        assertTrue(beside.last().offTrack)
        assertFalse(beside.any { it.finished })
        val back = listOf(guide.update(at(1000.0, 495.0)), guide.update(at(1000.0, 500.0)))
        assertEquals(listOf(Kind.BACK_ON_ROUTE, Kind.ARRIVAL), back.flatMap { it.announcements }.map { it.kind })
    }

    @Test
    fun joiningInTheMiddleIsNoWarning() {
        val guide = TrackGuide(track)
        val first = guide.update(at(1000.0, 200.0))
        assertEquals(1200.0, first.progress.alongM, 2.0)
        assertEquals(300.0, first.progress.remainingM, 2.0)
        assertNull(first.progress.remainingS)
        assertEquals(emptyList<Kind>(), guide.kinds(at(1000.0, 210.0), at(1000.0, 220.0), at(1000.0, 230.0)))
    }

    @Test
    fun loopTrackIsNotFinishedAtTheStart() {
        val loop = NavFixtures.line(300.0 to 0.0, 0.0 to 300.0, -300.0 to 0.0, 0.0 to -300.0)
        val guide = TrackGuide(loop)
        assertFalse(guide.update(at(0.0, 0.0)).finished)
        assertFalse(guide.update(at(5.0, 0.0)).finished)
    }

    @Test
    fun endNeedsATrustedFixOnTheTrack() { // Review PR #22
        assertFalse(TrackGuide(track).update(at(1000.0, 800.0)).finished) // 300 m hinter dem Ende
        val guide = TrackGuide(track)
        (0..130).forEach { guide.update(at(minOf(it * 10.0, 1000.0), maxOf(0.0, it * 10.0 - 1000.0))) }
        val vague = offset(NavFixtures.origin, 1000.0, 515.0).let { NavFix(it.lat, it.lon, accuracyM = 120.0) }
        assertFalse(guide.update(vague).finished)
    }
}
