package de.ctreitges.locuscraft.track

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Höhenprofil (M3a Teil 3, H2) ohne Android: Glättung, Auf-/Abstieg mit Schwelle, höchster/tiefster Punkt, Pausen,
 * fehlende Höhen, Antippen (nächste Stelle) und Ausdünnen zum Zeichnen — dazu der Testtrack aus
 * `test/resources/elevation/testtrack.gpx` (Kreis 6 km, Höhen 300 → 520 → 410 → 480 → 300 m, ±4 m Rauschen).
 * Die Sollwerte des Testtracks hat ein unabhängiges Python-Nachrechnen derselben Regeln ergeben (Arbeitsordner
 * `make_testtrack.py`): Aufstieg 284,875 m, Abstieg 283,45 m, höchster 520,74 m, tiefster 300,525 m.
 */
class ElevationProfileTest {
    /** Punkte nach Norden im Abstand [stepM], Höhen aus [heights]. */
    private fun line(heights: List<Double?>, stepM: Double = 10.0, segment: Int = 0, startIndex: Int = 0) =
        heights.mapIndexed { i, h -> ElevationSample(lat = 50.0 + (startIndex + i) * stepM / 111_195.0, lon = 7.0, altitudeM = h, segment = segment) }

    private fun testtrack(): List<ElevationSample> {
        val text = javaClass.classLoader!!.getResource("elevation/testtrack.gpx")!!.readText()
        val rx = Regex("""lat="([^"]+)" lon="([^"]+)"><ele>([^<]+)</ele>""")
        return rx.findAll(text).map { m ->
            val (lat, lon, ele) = m.destructured
            ElevationSample(lat.toDouble(), lon.toDouble(), ele.toDouble())
        }.toList()
    }

    @Test
    fun testtrackSmoothedClimbMatchesIndependentCalculation() {
        val samples = testtrack()
        assertEquals(751, samples.size)
        val p = Elevation.profile(samples)!!
        val raw = samples.zipWithNext { a, b -> (b.altitudeM!! - a.altitudeM!!).coerceAtLeast(0.0) }.sum()
        assertEquals(284.875, p.ascentM, 0.01)
        assertEquals(283.45, p.descentM, 0.01)
        assertEquals(520.74, p.highest.altitudeM, 0.01)
        assertEquals(300.525, p.lowest.altitudeM, 0.01)
        assertEquals(6000.0, p.lengthM, 1.0)
        // Wahrer Aufstieg der Kurve ohne Rauschen: 220 + 70 = 290 m; ungeglättet zählt das Rauschen fast das Vierfache.
        assertEquals(290.0, p.ascentM, 10.0)
        assertTrue("ungeglättet $raw", raw > 1000)
        // Höchster Punkt liegt am ersten Gipfel (2,5 km), tiefster am Start oder Ende.
        assertEquals(2500.0, p.highest.distanceM, 60.0)
        println(
            "H2 Höhenprofil Testtrack: Aufstieg geglättet ${p.ascentM.roundToInt()} m (ungeglättet ${raw.roundToInt()} m), " +
                "Abstieg ${p.descentM.roundToInt()} m, höchster ${p.highest.altitudeM.roundToInt()} m, " +
                "tiefster ${p.lowest.altitudeM.roundToInt()} m, ${samples.size} Punkte",
        )
    }

    @Test
    fun withoutHeightsThereIsNoProfile() {
        assertNull(Elevation.profile(emptyList()))
        assertNull(Elevation.profile(line(listOf(null, null, null))))
        assertNull(Elevation.profile(line(listOf(null, 412.0, null))))
    }

    @Test
    fun pointsWithoutHeightAreSkippedButTheirWayCounts() {
        val p = Elevation.profile(line(listOf(100.0, null, null, null, 100.0)))!!
        assertEquals(2, p.points.size)
        assertEquals(40.0, p.points[1].distanceM, 0.1)
        assertEquals(40.0, p.lengthM, 0.1)
    }

    @Test
    fun noiseBelowThresholdIsNoClimb() {
        // Flach mit ±1,5 m Zittern: geglättet und unter der Schwelle → 0 m.
        val heights = (0 until 200).map { 400.0 + if (it % 2 == 0) 1.5 else -1.5 }
        val p = Elevation.profile(line(heights))!!
        assertEquals(0.0, p.ascentM, 0.0)
        assertEquals(0.0, p.descentM, 0.0)
    }

    @Test
    fun steadyClimbCountsWithinThreshold() {
        // 100 m gleichmäßig über 1 km. Am Rand mittelt die Glättung nur einseitig (Start 201 m, Ende 299 m), danach
        // zählt die Schwelle in 3-m-Schritten von 201 bis 297 m; der Rest unter 3 m fehlt: 96 m.
        val heights = (0..100).map { 200.0 + it }
        val p = Elevation.profile(line(heights))!!
        assertEquals(96.0, p.ascentM, 0.01)
        assertEquals(0.0, p.descentM, 0.0)
    }

    @Test
    fun heightChangeDuringPauseIsNotClimbedAndPauseWayNotCounted() {
        // Abschnitt 0 flach auf 300 m, Pause (z. B. Seilbahn), Abschnitt 1 flach auf 900 m, 5 km weiter nördlich.
        val first = line(List(20) { 300.0 }, segment = 0)
        val second = line(List(20) { 900.0 }, segment = 1, startIndex = 500)
        val p = Elevation.profile(first + second)!!
        assertEquals(0.0, p.ascentM, 0.0)
        assertEquals(380.0, p.lengthM, 0.5) // 2 × 19 Abstände à 10 m, ohne den Weg in der Pause
        assertEquals(900.0, p.highest.altitudeM, 0.0)
        assertEquals(300.0, p.lowest.altitudeM, 0.0)
    }

    @Test
    fun climbBelowThresholdIsCarriedOverPauses() {
        // Punkte 100 m auseinander (Glättung mischt nichts). Je Abschnitt +2 m, dazwischen Sprünge von 500 m in der
        // Pause: Sprünge zählen nicht, die 3 × 2 m schon, sobald zusammen ≥ 3 m (Review PR #27) — getrennt gezählt wären
        // es 0 m. Bezug 100 → Abschnitt 2 beginnt auf Bezug 600, 604 zählt +4, Abschnitt 3: 1106 − 1104 = 2 (Rest).
        val a = line(listOf(100.0, 102.0), stepM = 100.0, segment = 0)
        val b = line(listOf(602.0, 604.0), stepM = 100.0, segment = 1, startIndex = 2)
        val c = line(listOf(1104.0, 1106.0), stepM = 100.0, segment = 2, startIndex = 4)
        val p = Elevation.profile(a + b + c)!!
        assertEquals(4.0, p.ascentM, 1e-9)
        assertEquals(0.0, p.descentM, 0.0)
    }

    @Test
    fun nearestFindsClosestSpotAndClampsAtEnds() {
        val p = Elevation.profile(line((0..10).map { 100.0 + it * 10 }, stepM = 100.0))!!
        assertEquals(300.0, p.nearest(320.0).distanceM, 0.5)
        assertEquals(400.0, p.nearest(360.0).distanceM, 0.5)
        assertEquals(0.0, p.nearest(-50.0).distanceM, 0.5)
        assertEquals(1000.0, p.nearest(5_000.0).distanceM, 0.5)
        val spot = p.nearest(320.0)
        assertEquals(50.0 + 300.0 / 111_195.0, spot.position.lat, 1e-9)
    }

    @Test
    fun drawingKeepsPeaksAndValleysInOrder() {
        val heights = (0 until 100_000).map { 400.0 + 50 * sin(it / 3_000.0) }.toMutableList<Double?>()
        heights[31_234] = 900.0 // einzelner Ausreißer: die Glättung (±25 m = ±25 Punkte) dämpft ihn auf rund 10 m
        val p = Elevation.profile(line(heights, stepM = 1.0))!!
        val drawn = p.forDrawing()
        assertTrue("${drawn.size} Punkte", drawn.size <= 2 * ElevationProfile.DRAW_BUCKETS + 2)
        assertEquals(p.points.first(), drawn.first()) // Kurve beginnt am linken Rand …
        assertEquals(p.points.last(), drawn.last()) // … und endet am rechten (Review PR #27)
        assertTrue(drawn.contains(p.highest))
        assertTrue(drawn.contains(p.lowest))
        assertTrue(drawn.zipWithNext().all { (a, b) -> a.distanceM <= b.distanceM })
    }

    @Test
    fun containerSizedProfileIsFast() {
        val heights = (0 until 100_000).map { 400.0 + 30 * sin(it / 500.0) }
        val samples = line(heights, stepM = 2.0)
        Elevation.profile(samples) // Aufwärmen (JIT)
        val started = System.nanoTime()
        val p = Elevation.profile(samples)!!
        val ms = (System.nanoTime() - started) / 1e6
        assertTrue("$ms ms", ms < 1_000)
        println("MENGENTEST Höhenprofil: ${samples.size} Trackpunkte in ${"%.1f".format(ms)} ms, Aufstieg ${p.ascentM.roundToInt()} m")
    }

    @Test
    fun flatTrackGetsMinimumAxisSpan() {
        val p = Elevation.profile(line(List(10) { 412.0 }))!!
        val (low, high) = Elevation.axis(p)
        assertEquals(387.0, low, 0.0)
        assertEquals(437.0, high, 0.0)
    }
}
