package de.ctreitges.locuscraft.compass

import de.ctreitges.locuscraft.map.MapRotation
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * M3b K2: Richtung und Luftlinie zum Ziel. Referenz = Vincenty-Inverse auf dem WGS84-Ellipsoid (eigene Python-Rechnung,
 * unabhängig von der Kugelformel der App): Daun Marktplatz (50,1986 N, 6,8319 O) → Adenau Markt (50,3837 N, 6,9337 O)
 * 19,370° und 21 830 m, zurück 199,448°. Messkriterium: Peilung ±1°.
 */
class CompassTest {
    private val daun = GeoPoint(50.1986, 6.8319)
    private val adenau = GeoPoint(50.3837, 6.9337)
    private val north = Heading(null, HeadingOrigin.NONE)

    private fun assertAngle(expected: Double, actual: Double, tolerance: Double) {
        val diff = abs(MapRotation.angleDiff(expected, actual))
        assertEquals("Winkel $actual statt $expected", 0.0, diff, tolerance)
    }

    @Test
    fun bearingDaunToAdenauMatchesEllipsoidReference() {
        val d = Compass.direction(daun, adenau, north)
        assertAngle(19.370, d.bearingDeg, 1.0)
        assertEquals(21_830.0, d.distanceM, 21_830.0 * 0.005)
        assertEquals("21,8 km", Compass.distance(d.distanceM))
        assertEquals("19° Nord", Compass.degrees(d.bearingDeg))
        // Für die CI-Zeile K2 (Prüfbefehl im Goal-File).
        println("K2 Peilung Daun→Adenau ${d.bearingDeg.roundToInt()}° und ${Compass.distance(d.distanceM)}")
    }

    @Test
    fun bearingBackIsOppositeWithinOneDegree() {
        val d = Compass.direction(adenau, daun, north)
        assertAngle(199.448, d.bearingDeg, 1.0)
    }

    @Test
    fun arrowWithoutHeadingPointsWithNorthUp() {
        val d = Compass.direction(daun, adenau, north)
        assertEquals(d.bearingDeg, d.arrowDeg, 1e-9)
    }

    @Test
    fun arrowTurnsAgainstHeading() {
        val d = Compass.direction(daun, adenau, Heading(90.0, HeadingOrigin.SENSOR))
        assertAngle(d.bearingDeg - 90.0, d.arrowDeg, 1e-9)
        assertEquals(289.37, d.arrowDeg, 0.5) // Handy zeigt nach Osten, Ziel 19°: Pfeil 71° nach links (289°)
    }

    @Test
    fun arrowWrapsOverNorth() {
        // Ziel genau nördlich (0°), Handy zeigt 350° → Pfeil 10° nach rechts, nicht −350°.
        val d = Compass.direction(GeoPoint(50.0, 7.0), GeoPoint(50.1, 7.0), Heading(350.0, HeadingOrigin.COURSE))
        assertEquals(10.0, d.arrowDeg, 1e-6)
    }

    @Test
    fun targetAheadGivesArrowUp() {
        val d = Compass.direction(daun, adenau, Heading(19.37, HeadingOrigin.SENSOR))
        assertAngle(0.0, d.arrowDeg, 1.0)
    }

    @Test
    fun headingPrefersSensorThenCourse() {
        assertEquals(Heading(45.0, HeadingOrigin.SENSOR), Compass.heading(sensorDeg = 45.0, courseDeg = 200.0))
        assertEquals(Heading(200.0, HeadingOrigin.COURSE), Compass.heading(sensorDeg = null, courseDeg = 200.0))
        assertEquals(Heading(null, HeadingOrigin.NONE), Compass.heading(sensorDeg = null, courseDeg = null))
        assertEquals(Heading(350.0, HeadingOrigin.SENSOR), Compass.heading(sensorDeg = -10.0, courseDeg = null))
    }

    @Test
    fun sensorSmoothingGoesOverNorth() {
        val s = Compass.smooth(previous = 350.0, raw = 10.0, alpha = 0.5)
        assertEquals(0.0, s, 1e-9)
        assertEquals(10.0, Compass.smooth(previous = null, raw = 10.0), 1e-9)
        // Viele Messungen ziehen den Wert ganz nach.
        var v: Double? = 300.0
        repeat(40) { v = Compass.smooth(v, 20.0) }
        assertEquals(20.0, v!!, 0.1)
    }

    @Test
    fun degreesRoundAndWrap() {
        assertEquals("0° Nord", Compass.degrees(359.6))
        assertEquals("180° Süd", Compass.degrees(180.2))
        assertEquals("270° West", Compass.degrees(-90.0))
    }

    @Test
    fun distanceSteps() {
        assertEquals("1,0 km", Compass.distance(1000.0))
        assertEquals("460 m", Compass.distance(456.0))
        assertEquals("42 m", Compass.distance(42.4))
    }

    @Test
    fun distanceJustBelowOneKmSwitchesToKm() {
        // Review PR #29: 996 m wurde „1000 m“.
        assertEquals("1,0 km", Compass.distance(996.0))
        assertEquals("990 m", Compass.distance(994.0))
        assertEquals("100 m", Compass.distance(99.6))
    }

    @Test
    fun spokenDirectionIsRoundedToTenDegrees() {
        // Review PR #29: Vorleser sagten sonst bei jedem Grad Zittern neu an.
        assertEquals("180° Süd", Compass.spokenDegrees(184.0))
        assertEquals("20° Nord", Compass.spokenDegrees(19.4))
        assertEquals("0° Nord", Compass.spokenDegrees(356.0))
    }

    @Test
    fun eightDirectionsAt45Degrees() {
        assertEquals("22° Nord", Compass.degrees(22.4))
        assertEquals("23° Nordost", Compass.degrees(23.0))
        assertEquals("19° Nord", Compass.degrees(19.37))
    }

    @Test
    fun valuesUnknownAsNull() {
        assertEquals("412 m", Compass.altitude(411.6))
        assertNull(Compass.altitude(null))
        assertEquals("± 8 m", Compass.accuracy(8.2f))
        assertNull(Compass.accuracy(null))
        assertNull(Compass.accuracy(-1f))
    }
}

/** Ziel des Kompass-Bildschirms: Punkt > markierte Stelle > Navigation > Routenplanung (Entscheidungs-Log 02.12.). */
class CompassTargetsTest {
    private val a = GeoPoint(50.0, 7.0)
    private val b = GeoPoint(50.1, 7.1)
    private val c = GeoPoint(50.2, 7.2)
    private val d = GeoPoint(50.3, 7.3)

    @Test
    fun explicitPointWins() {
        val point = CompassTarget(a, "Hütte", TargetKind.POINT)
        assertEquals(point, CompassTargets.pick(point, b, "Adenau", listOf(c, d), "Track", listOf(c, d)))
    }

    @Test
    fun markedBeforeNavigationAndPlan() {
        assertEquals(CompassTarget(b, "Adenau", TargetKind.MARKED), CompassTargets.pick(null, b, "Adenau", listOf(c, d), null, listOf(a, c)))
    }

    @Test
    fun navigationEndBeforePlan() {
        assertEquals(CompassTarget(d, "Runde", TargetKind.NAVIGATION), CompassTargets.pick(null, null, null, listOf(c, d), "Runde", listOf(a, b)))
    }

    @Test
    fun planEndNeedsTwoPoints() {
        assertEquals(CompassTarget(b, null, TargetKind.PLAN), CompassTargets.pick(null, null, null, null, null, listOf(a, b)))
        assertNull(CompassTargets.pick(null, null, null, emptyList(), null, listOf(a)))
    }

    @Test
    fun noTargetAtAll() {
        assertNull(CompassTargets.pick(null, null, null, null, null, emptyList()))
    }
}
