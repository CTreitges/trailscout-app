package de.ctreitges.locuscraft.navigation

import de.ctreitges.locuscraft.navigation.Announcement.Kind
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Gegenrichtung und „Zurück zum Start“: Führung auf dem umgedrehten Track. */
class ReverseTrackTest {
    /** Geht [path] in 5-m-Schritten mit GPS-Rauschen ab und liefert jedes Ergebnis. */
    private fun TrackGuide.walk(path: List<GeoPoint>, noiseM: Double = 4.0): List<TrackUpdate> {
        val line = RouteLine(path)
        val random = java.util.Random(7)
        return (0..(line.lengthM / 5).toInt()).map { i ->
            val p = NavFixtures.offset(line.pointAt(i * 5.0), random.nextGaussian() * noiseM, random.nextGaussian() * noiseM)
            update(NavFix(p.lat, p.lon, 5.0))
        }
    }

    private fun List<TrackUpdate>.kinds() = flatMap { it.announcements }.map { it.kind }

    @Test
    fun leadsFromTheEndToTheStart() {
        val track = NavFixtures.line(1000.0 to 0.0, 0.0 to 500.0)
        val back = reverseTrack(track)!!
        assertEquals(track.last(), back.first())
        assertEquals(track.first(), back.last())
        val updates = TrackGuide(back).walk(track.asReversed())
        assertEquals(1500.0, updates.first().progress.remainingM, 15.0)
        assertEquals(listOf(Kind.START, Kind.ARRIVAL), updates.kinds())
        assertTrue(updates.last().finished)
    }

    /**
     * Acht mit dem Start in der Kreuzung: Der Rückweg kommt nach der ersten Schleife am Start vorbei. Dort darf die
     * Führung nicht enden und nicht in die andere Schleife springen.
     */
    @Test
    fun figureEightIsWalkedBackCompletely() {
        for (side in listOf(75.0, 300.0)) { // Schleifen kürzer und länger als das Suchfenster von 500 m
            val eight = NavFixtures.line(
                side to 0.0, 0.0 to side, -side to 0.0, 0.0 to -side, // Schleife nordöstlich
                -side to 0.0, 0.0 to -side, side to 0.0, 0.0 to side, // Schleife südwestlich
            )
            val updates = TrackGuide(reverseTrack(eight)!!).walk(eight.asReversed())
            updates.forEachIndexed { i, u ->
                assertEquals("Seite $side, Schritt $i", i * 5.0, u.progress.alongM, 25.0)
            }
            // An der Kreuzung liegt die zweite Schleife noch vor ihm.
            assertEquals(4 * side, updates[(4 * side / 5).toInt()].progress.remainingM, 25.0)
            assertEquals("Seite $side", listOf(Kind.START, Kind.ARRIVAL), updates.kinds())
            // Der Rückweg beginnt mit der südwestlichen Schleife, die zuletzt gegangen wurde.
            assertTrue(updates[(1.5 * side / 5).toInt()].progress.snapped.lat < NavFixtures.origin.lat)
        }
    }

    /** 1000 m hin, 400 m zurück, dann „Zurück zum Start“ und gleich weiter Richtung Start statt noch einmal zum Wendepunkt. */
    @Test
    fun directWayToTheStartAfterTurningAroundGivesNoWarning() {
        val recorded = NavFixtures.line(1000.0 to 0.0, -400.0 to 0.0)
        val updates = TrackGuide(reverseTrack(recorded)!!).walk(NavFixtures.line(600.0 to 0.0).asReversed())
        assertEquals(listOf(Kind.START, Kind.ARRIVAL), updates.kinds())
        assertFalse(updates.any { it.offTrack })
        assertTrue(updates.last().finished)
    }

    @Test
    fun standingStillCollapsesToOnePoint() {
        val (a, b, c) = NavFixtures.line(20.0 to 0.0)
        assertEquals(listOf(c, b, a), reverseTrack(listOf(a, a, b, b, b, c, c)))
        assertEquals(listOf(a, b, a), reverseTrack(listOf(a, b, a))) // zurückgekehrt ist nicht stehen geblieben
    }

    @Test
    fun tooShortForAWayBack() {
        val a = NavFixtures.origin
        assertNull(reverseTrack(emptyList()))
        assertNull(reverseTrack(listOf(a)))
        assertNull(reverseTrack(listOf(a, a, a)))
    }
}
