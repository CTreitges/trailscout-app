package de.ctreitges.locuscraft.navigation

import de.ctreitges.locuscraft.navigation.NavFixtures.offset
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

/** Projektion auf die Linie, Restdistanz und Restzeit. */
class ProgressTest {
    private val straight = NavFixtures.line(1000.0 to 0.0)

    private fun fix(p: GeoPoint) = NavFix(p.lat, p.lon, 5.0)

    @Test
    fun projectionGivesAlongAndOffset() {
        val line = RouteLine(straight)
        assertEquals(1000.0, line.lengthM, 1.0)
        val p = line.project(offset(NavFixtures.origin, 500.0, 30.0))
        assertEquals(500.0, p.alongM, 1.0)
        assertEquals(30.0, p.offsetM, 0.5)
        // vor dem Start: Fußpunkt ist der Anfang, Abstand bis dorthin
        val before = line.project(offset(NavFixtures.origin, -40.0, 0.0))
        assertEquals(0.0, before.alongM, 0.01)
        assertEquals(40.0, before.offsetM, 0.5)
    }

    @Test
    fun remainingTimeFollowsEngineTimes() {
        // erste Hälfte bergauf (600 s), zweite Hälfte bergab (200 s)
        val times = straight.indices.map { i -> if (i <= 50) i * 12.0 else 600.0 + (i - 50) * 4.0 }
        val navigator = Navigator(NavFixtures.route(straight, timesS = times, durationS = 800))
        val update = navigator.update(fix(offset(NavFixtures.origin, 250.0, 0.0)))
        assertEquals(750.0, update.progress.remainingM, 1.0)
        assertEquals(800.0 - 300.0, update.progress.remainingS!!, 2.0)
        val later = navigator.update(fix(offset(NavFixtures.origin, 750.0, 0.0)))
        assertEquals(100.0, later.progress.remainingS!!, 2.0)
    }

    @Test
    fun remainingTimeWithoutPointTimesIsProportional() {
        val navigator = Navigator(NavFixtures.route(straight, durationS = 1000))
        val update = navigator.update(fix(offset(NavFixtures.origin, 250.0, 0.0)))
        assertEquals(750.0, update.progress.remainingS!!, 2.0)
        assertNull(Navigator(NavFixtures.route(straight)).update(fix(NavFixtures.origin)).progress.remainingS)
    }

    @Test
    fun outAndBackOnSameWayDoesNotJump() {
        // 500 m hin und auf demselben Weg zurück: auf dem Rückweg zählen die Laufmeter weiter
        val navigator = Navigator(NavFixtures.route(NavFixtures.line(500.0 to 0.0, -500.0 to 0.0)))
        val steps = NavFixtures.walk(navigator, stepM = 5.0)
        val onWayBack = steps.first { it.alongM >= 600.0 }
        assertEquals(600.0, onWayBack.update.progress.alongM, 2.0)
        assertEquals(400.0, onWayBack.update.progress.remainingM, 2.0)
        assertFalse(steps.dropLast(5).any { it.update.arrived })
        // Review PR #22: auf dem Hinweg kein Sprung auf den gleich nahen Rückweg (Gleichstand der Abstände)
        val outbound = steps.filter { it.alongM <= 480.0 }
        assertTrue(outbound.all { kotlin.math.abs(it.update.progress.alongM - it.alongM) < 5.0 })
    }

    @Test
    fun outAndBackWithGpsNoiseReachesTheEnd() { // Review PR #22: mit Rauschen fiel die Lage auf den Hinweg zurück
        val navigator = Navigator(NavFixtures.route(NavFixtures.line(500.0 to 0.0, -500.0 to 0.0)))
        val steps = NavFixtures.walk(navigator, stepM = 3.0, noiseM = 3.0)
        val wayBack = steps.filter { it.alongM in 530.0..970.0 }
        val worst = wayBack.maxOf { kotlin.math.abs(it.update.progress.alongM - it.alongM) }
        assertTrue("größte Abweichung der Laufmeter auf dem Rückweg: $worst", worst < 15.0)
        assertTrue(steps.last().update.arrived)
    }

    @Test
    fun shortLoopIsNotArrivedAtTheFirstFix() { // Review PR #22: 4 × 100 m, Fix knapp neben dem Start
        val loop = NavFixtures.line(100.0 to 0.0, 0.0 to 100.0, -100.0 to 0.0, 0.0 to -100.0)
        listOf(-2.0 to 1.0, -3.0 to 4.0).forEach { (east, north) ->
            val first = Navigator(NavFixtures.route(loop)).update(fix(offset(NavFixtures.origin, east, north)))
            assertFalse("Fix ($east, $north): ${first.progress}", first.arrived)
            assertEquals(400.0, first.progress.remainingM, 10.0)
        }
    }

    @Test
    fun roundTripStartsAtTheBeginningNotTheEnd() {
        // Rundweg: Start = Ziel; der erste Fix am Start darf nicht als „Ziel erreicht“ zählen
        val loop = NavFixtures.line(300.0 to 0.0, 0.0 to 300.0, -300.0 to 0.0, 0.0 to -300.0)
        val navigator = Navigator(NavFixtures.route(loop))
        val first = navigator.update(fix(offset(NavFixtures.origin, 0.0, -3.0)))
        assertEquals(0.0, first.progress.alongM, 5.0)
        assertFalse(first.arrived)
        val steps = NavFixtures.walk(navigator, stepM = 5.0, fromM = 5.0)
        assertEquals(1, steps.count { s -> s.update.announcements.any { it.kind == Announcement.Kind.ARRIVAL } })
        assertTrue(steps.last().update.arrived)
    }

    @Test
    fun nextTurnForTheDisplay() {
        val navigator = Navigator(NavFixtures.lRoute())
        val update = navigator.update(fix(offset(NavFixtures.origin, 400.0, 0.0)))
        val next = update.nextTurn!!
        assertEquals("Links abbiegen", next.label)
        assertEquals(600.0, next.distanceM, 1.0)
        assertEquals(0, next.hintIndex)
    }

    @Test
    fun pointAndTimeAreClampedToTheLine() {
        val line = RouteLine(straight, straight.indices.map { it * 10.0 })
        assertEquals(straight.first(), line.pointAt(-5.0))
        assertEquals(straight.last(), line.pointAt(line.lengthM + 10))
        assertEquals(0.0, line.timeAt(-1.0)!!, 0.0)
        assertEquals(1000.0, line.timeAt(line.lengthM + 1)!!, 0.0)
        assertNull(RouteLine(straight).timeAt(10.0))
    }
}
