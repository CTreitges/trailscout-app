package de.ctreitges.locuscraft.navigation

import de.ctreitges.locuscraft.navigation.Announcement.Kind
import de.ctreitges.locuscraft.navigation.DeviationDetector.Change
import de.ctreitges.locuscraft.navigation.NavFixtures.offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Abweichungserkennung mit Hysterese, für sich und in der Navigation. */
class DeviationTest {
    private fun detector(rules: GuidanceRules = GuidanceRules.FOOT) = DeviationDetector(rules)

    @Test
    fun leavesAfterAtMostThreeFixesOverThreshold() { // Pflicht „messkriterium“
        val d = detector()
        assertNull(d.update(41.0, 5.0))
        assertNull(d.update(45.0, 5.0))
        assertEquals(Change.LEFT, d.update(50.0, 5.0))
        assertTrue(d.isOff)
        assertNull("nur einmal melden", d.update(60.0, 5.0))
    }

    @Test
    fun singleOutliersGiveNoAlarm() {
        val d = detector()
        repeat(10) {
            assertNull(d.update(80.0, 5.0))
            assertNull(d.update(80.0, 5.0))
            assertNull(d.update(10.0, 5.0)) // zwei Ausreißer, dann wieder auf dem Weg
        }
        assertFalse(d.isOff)
    }

    @Test
    fun hysteresisKeepsStateBetweenThresholds() {
        val d = detector()
        repeat(3) { d.update(45.0, 5.0) }
        assertTrue(d.isOff)
        repeat(5) { assertNull("zwischen 25 und 40 m bleibt „daneben“", d.update(30.0, 5.0)) }
        assertNull(d.update(24.0, 5.0))
        assertEquals(Change.RETURNED, d.update(20.0, 5.0))
        assertFalse(d.isOff)
        repeat(5) { assertNull("zwischen 25 und 40 m bleibt „auf der Route“", d.update(39.0, 5.0)) }
    }

    @Test
    fun inaccurateFixesDoNotCount() {
        val d = detector()
        repeat(5) { assertNull(d.update(100.0, 80.0)) } // Wald, Genauigkeit 80 m
        assertFalse(d.isOff)
        assertNull(d.update(100.0, null)) // unbekannte Genauigkeit zählt
        assertNull(d.update(100.0, 10.0))
        assertEquals(Change.LEFT, d.update(100.0, 10.0))
    }

    @Test
    fun bikeHasWiderThreshold() {
        val d = detector(GuidanceRules.BIKE)
        repeat(5) { assertNull(d.update(55.0, 5.0)) }
        assertNull(d.update(61.0, 5.0))
        assertNull(d.update(61.0, 5.0))
        assertEquals(Change.LEFT, d.update(61.0, 5.0))
    }

    @Test
    fun rulesNeedRealHysteresis() {
        val bad = runCatching { GuidanceRules.FOOT.copy(backOnRouteM = 40.0) }
        assertTrue(bad.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun navigatorReportsOffRouteOnceSilencesTurnsAndWelcomesBack() {
        val navigator = Navigator(NavFixtures.lRoute())
        NavFixtures.walk(navigator, stepM = 5.0, toM = 600.0)
        // vom Weg nach Süden weg, 2 m je Fix, bis 100 m Abstand
        val away = (1..50).map { i -> navigator.update(fixAt(600.0, -2.0 * i)) }
        val offIndex = away.indexOfFirst { u -> u.announcements.any { it.kind == Kind.OFF_ROUTE } }
        assertEquals(1, away.count { u -> u.announcements.any { it.kind == Kind.OFF_ROUTE } })
        val detectedAt = away[offIndex].progress.offsetM
        assertTrue("erkannt bei $detectedAt m", detectedAt > 40.0 && detectedAt <= 46.0 + 0.5)
        assertEquals(AnnouncementTexts.OFF_ROUTE, away[offIndex].announcements.single().text)
        assertTrue(away.drop(offIndex).all { it.offRoute })
        // abseits keine Abbiege-Ansagen, auch wenn die Projektion an der Abbiegung vorbei läuft
        val sideways = (0..60).map { i -> navigator.update(fixAt(600.0 + 10.0 * i, -100.0)) }
        assertTrue(sideways.flatMap { it.announcements }.isEmpty())
        // zurück auf den Weg
        val back = listOf(navigator.update(fixAt(700.0, -10.0)), navigator.update(fixAt(705.0, -5.0)))
        assertEquals(listOf(Kind.BACK_ON_ROUTE), back.flatMap { it.announcements }.map { it.kind })
        assertFalse(back.last().offRoute)
    }

    @Test
    fun noTurnAnnouncementsInTheHysteresisBand() {
        val navigator = Navigator(NavFixtures.lRoute())
        NavFixtures.walk(navigator, stepM = 5.0, toM = 600.0)
        repeat(3) { navigator.update(fixAt(600.0, -60.0)) } // Route verlassen
        // 30 m neben der Route (zwischen 25 und 40 m: bleibt „daneben“) an der Abbiegung vorbei
        val beside = (0..40).map { i -> navigator.update(fixAt(600.0 + 10.0 * i, -30.0)) }
        assertTrue(beside.all { it.offRoute })
        assertTrue(beside.flatMap { it.announcements }.toString(), beside.flatMap { it.announcements }.isEmpty())
    }

    private fun fixAt(eastM: Double, northM: Double) = offset(NavFixtures.origin, eastM, northM).let { NavFix(it.lat, it.lon, 5.0) }
}
