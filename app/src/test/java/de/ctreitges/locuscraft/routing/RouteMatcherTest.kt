package de.ctreitges.locuscraft.routing

import de.ctreitges.locuscraft.navigation.Announcement.Kind
import de.ctreitges.locuscraft.navigation.GuidanceSession
import de.ctreitges.locuscraft.navigation.GuidanceTarget
import de.ctreitges.locuscraft.navigation.NavFix
import de.ctreitges.locuscraft.navigation.RouteLine
import de.ctreitges.locuscraft.planner.PlanState
import de.ctreitges.locuscraft.planner.Planner
import de.ctreitges.locuscraft.routing.RouteMatch.Reason
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.TrackStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Random
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Gespeicherte Linie → Route mit Ansagen. Die echten Routen brauchen die Kachel E5_N50 in `LC_SEGMENT_DIR` (CI lädt
 * sie; dort wird nie übersprungen). „Gespeichert“ heißt hier: nur die Punkte, wie der Planer sie in die Bibliothek legt.
 */
class RouteMatcherTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val profileDir = File("src/main/assets/brouter/profiles2")
    private val nuerburg = GeoPoint(50.3434, 6.9524)
    private val hoheAcht = GeoPoint(50.3864, 7.0115)

    private fun engine(): BRouterEngine {
        val dir = System.getenv("LC_SEGMENT_DIR")?.let(::File)
        val present = dir != null && File(dir, "E5_N50.rd5").isFile
        if (System.getenv("CI") != null) {
            assertTrue("CI: Kachel E5_N50.rd5 fehlt in LC_SEGMENT_DIR=$dir", present)
        } else {
            assumeTrue("lokal ohne Kachel E5_N50.rd5", present)
        }
        return BRouterEngine(dir!!, profileDir)
    }

    private fun plan(engine: BRouterEngine, waypoints: List<GeoPoint>, profile: RoutingProfile): Route {
        val result = engine.route(waypoints, profile)
        assertTrue("Ergebnis: $result", result is RouteResult.Success)
        return (result as RouteResult.Success).route
    }

    /** Was in der Bibliothek liegt: Linie samt Luftlinie zu abseits liegendem Start/Ziel (`RouteSaving`). */
    private fun saved(route: Route) = Planner.linePoints(PlanState.Ready(route, Planner.offRoad(route.waypoints, route)))

    /** Ohne die Punktliste der Route in der Fehlermeldung. */
    private fun short(match: RouteMatch) = if (match is RouteMatch.Guided) "Guided ${match.route.lengthM} m" else "$match"

    private fun assertRejected(match: RouteMatch) =
        assertEquals(short(RouteMatch.TrackOnly(Reason.DIFFERENT_WAY)), short(match))

    private fun guided(match: RouteMatch): Route {
        assertTrue("Ergebnis: ${short(match)}", match is RouteMatch.Guided)
        return (match as RouteMatch.Guided).route
    }

    /** Gespeicherte Linie abgehen (Schritt [stepM]) und alle Ansagen einsammeln. */
    private fun announcements(route: Route, walked: List<GeoPoint>, stepM: Double = 5.0) =
        GuidanceSession(GuidanceTarget.FollowRoute(route)).let { session ->
            val line = RouteLine(walked)
            generateSequence(0.0) { it + stepM }.takeWhile { it < line.lengthM + stepM }
                .flatMap { m -> line.pointAt(m).let { session.update(NavFix(it.lat, it.lon, 5.0)).announcements } }.toList()
        }

    private fun turnTexts(route: Route, walked: List<GeoPoint>) =
        announcements(route, walked).filter { it.kind == Kind.NOW }.map { it.text }

    /** Aufzeichnung: alle [stepM] ein Punkt, langsam wandernder GPS-Fehler von einigen Metern (fester Startwert). */
    private fun recorded(line: List<GeoPoint>, stepM: Double, seed: Long): List<GeoPoint> {
        val random = Random(seed)
        val route = RouteLine(line)
        var east = 0.0
        var north = 0.0
        return generateSequence(0.0) { it + stepM }.takeWhile { it <= route.lengthM }.map { m ->
            val keep = 1 - stepM / 100
            east = east * keep + random.nextGaussian() * 0.6 * sqrt(stepM)
            north = north * keep + random.nextGaussian() * 0.6 * sqrt(stepM)
            shifted(route.pointAt(m), east, north)
        }.toList()
    }

    private fun shifted(p: GeoPoint, eastM: Double, northM: Double) =
        GeoPoint(p.lat + northM / 111_195.0, p.lon + eastM / (111_195.0 * cos(Math.toRadians(p.lat))))

    // --- echte Kachel ---

    @Test
    fun ownHikingRouteSpeaksTheSameTurnsAgain() {
        val engine = engine()
        val planned = plan(engine, listOf(nuerburg, hoheAcht), RoutingProfile.HIKING)
        val line = saved(planned)
        val route = guided(RouteMatcher(engine::route).match(line, RoutingProfile.HIKING))
        assertTrue("höchstens 20 Stützpunkte: ${route.waypoints.size}", route.waypoints.size <= 20)
        val before = turnTexts(planned, line)
        val again = turnTexts(route, line)
        assertTrue("$before", before.size >= 10 && before.any { "links abbiegen" in it })
        assertEquals("gleiche Abbiege-Ansagen wie direkt nach dem Planen", before, again)
        val all = announcements(route, line)
        assertEquals(Kind.ARRIVAL, all.last().kind)
        assertTrue("$all", all.none { it.kind == Kind.OFF_ROUTE })
    }

    @Test
    fun ownBikeRouteIsRecognised() {
        val engine = engine()
        val planned = plan(engine, listOf(GeoPoint(50.3838, 6.9339), GeoPoint(50.1975, 6.8306)), RoutingProfile.BIKE)
        val line = saved(planned)
        val route = guided(RouteMatcher(engine::route).match(line, RoutingProfile.BIKE))
        assertEquals(turnTexts(planned, line), turnTexts(route, line))
    }

    @Test
    fun ownRouteWithDetourIsRecognisedAndKeepsTheDetour() {
        val engine = engine()
        val waypoints = listOf(nuerburg, GeoPoint(50.3300, 7.0000), GeoPoint(50.3600, 7.0300), hoheAcht)
        val planned = plan(engine, waypoints, RoutingProfile.HIKING)
        val direct = plan(engine, listOf(nuerburg, hoheAcht), RoutingProfile.HIKING)
        assertTrue("Umweg nötig: ${planned.lengthM} m", planned.lengthM > direct.lengthM * 1.2)
        val line = saved(planned)
        val route = guided(RouteMatcher(engine::route).match(line, RoutingProfile.HIKING))
        assertEquals(TrackStats.lengthMeters(line), route.lengthM.toDouble(), TrackStats.lengthMeters(line) * 0.05)
        assertTrue(announcements(route, line).none { it.kind == Kind.OFF_ROUTE })
    }

    @Test
    fun wayThereAndBackOnTheSamePathKeepsBothDirections() {
        val engine = engine()
        val planned = plan(engine, listOf(nuerburg, hoheAcht, nuerburg), RoutingProfile.HIKING)
        val line = saved(planned)
        val route = guided(RouteMatcher(engine::route).match(line, RoutingProfile.HIKING))
        // nicht zum Ziel = Start verkürzt: beide Richtungen sind drin, Ankunft erst nach dem Rückweg
        assertEquals(planned.lengthM.toDouble(), route.lengthM.toDouble(), planned.lengthM * 0.05)
        val session = announcements(route, line)
        assertEquals(1, session.count { it.kind == Kind.ARRIVAL })
        assertEquals(Kind.ARRIVAL, session.last().kind)
        assertTrue("$session", session.none { it.kind == Kind.OFF_ROUTE })
        val half = turnTexts(plan(engine, listOf(nuerburg, hoheAcht), RoutingProfile.HIKING), line.take(line.size / 2)).size
        assertTrue("Ansagen auch auf dem Rückweg", session.count { it.kind == Kind.NOW } > half * 1.5)
    }

    @Test
    fun wayBackIsGuidedInItsOwnDirection() {
        val engine = engine()
        val planned = plan(engine, listOf(nuerburg, hoheAcht), RoutingProfile.HIKING)
        val back = saved(planned).asReversed()
        val route = guided(RouteMatcher(engine::route).match(back, RoutingProfile.HIKING))
        val start = route.points.first()
        assertTrue(TrackStats.distanceMeters(back.first(), GeoPoint(start.lat, start.lon)) < 50)
        assertEquals(Kind.ARRIVAL, announcements(route, back).last().kind)
    }

    @Test
    fun recordedWalkIsGuidedWithoutFalseUTurns() {
        val engine = engine()
        val planned = plan(engine, listOf(nuerburg, hoheAcht), RoutingProfile.HIKING)
        for (seed in 1L..5L) {
            val track = recorded(saved(planned), stepM = 10.0, seed = seed)
            val route = guided(RouteMatcher(engine::route).match(track, RoutingProfile.HIKING))
            val texts = turnTexts(route, track)
            assertTrue("Lauf $seed: $texts", texts.size >= 10 && texts.none { "umkehren" in it })
        }
    }

    @Test
    fun recordingsTurnBackOnlyWhereTheWalkDid() { // Fälle aus der breiten Probe: scharfe Kurven, Abstecher neben einer echten Wende
        val engine = engine()
        val a = GeoPoint(50.51963666308271, 7.0232864187060295)
        val b = GeoPoint(50.65987762481192, 7.2168599345321525)
        val walks = listOf(
            Triple(RoutingProfile.HIKING, 28L, listOf(GeoPoint(50.34886648061647, 6.93753181812386), GeoPoint(50.332418795907174, 6.923848836339262))),
            Triple(RoutingProfile.HIKING, 4L, listOf(GeoPoint(50.662374381627586, 7.2175790018895265), GeoPoint(50.659489948536255, 7.218071434240537))),
            Triple(RoutingProfile.HIKING, 289002L, listOf(GeoPoint(50.15207569605395, 7.172270658597712), GeoPoint(50.147563107112916, 7.169184392322055))), // enge Schleife, Abstecher 24 m
            Triple(RoutingProfile.HIKING, 1L, listOf(a, GeoPoint(50.51746553351066, 7.018836809422232), a)),
            Triple(RoutingProfile.BIKE, 4L, listOf(b, GeoPoint(50.65938604353049, 7.223010274863283), b)), // Engine sagte an der Wende „rechts abbiegen“
        )
        fun turningBack(route: Route, track: List<GeoPoint>): List<GeoPoint> {
            val session = GuidanceSession(GuidanceTarget.FollowRoute(route))
            val line = RouteLine(track)
            return generateSequence(0.0) { it + 5 }.takeWhile { it < line.lengthM }.map { line.pointAt(it) }
                .filter { p -> session.update(NavFix(p.lat, p.lon, 5.0)).announcements.any { it.kind == Kind.NOW && "umkehren" in it.text } }.toList()
        }
        for ((profile, seed, waypoints) in walks) {
            val planned = plan(engine, waypoints, profile)
            val track = recorded(saved(planned), stepM = 5.0, seed = seed)
            val match = RouteMatcher(engine::route).match(track, profile) as? RouteMatch.Guided ?: continue // ohne Ansagen ist erlaubt
            val said = turningBack(match.route, track)
            val real = turningBack(planned, track)
            assertEquals("$profile $seed: $said statt $real", real.size, said.size)
            assertTrue("$profile $seed: $said statt $real", said.zip(real).all { (x, y) -> TrackStats.distanceMeters(x, y) < 60 })
        }
    }

    @Test
    fun crossCountryTrackIsRejected() {
        val engine = engine()
        // schnurgerade über Felder und Wald, alle 20 m ein Punkt
        val straight = RouteLine(listOf(nuerburg, hoheAcht))
        val track = generateSequence(0.0) { it + 20 }.takeWhile { it < straight.lengthM }.map { straight.pointAt(it) }.toList()
        assertRejected(RouteMatcher(engine::route).match(track, RoutingProfile.HIKING))
    }

    @Test
    fun shortCutAcrossAFieldInTheMiddleIsRejected() {
        val engine = engine()
        val line = saved(plan(engine, listOf(nuerburg, hoheAcht), RoutingProfile.HIKING))
        val on = RouteLine(line)
        // ein Stück 1,5 km lang 150 m neben dem Weg
        val track = generateSequence(0.0) { it + 20 }.takeWhile { it < on.lengthM }
            .map { m -> on.pointAt(m).let { if (m in 3_000.0..4_500.0) shifted(it, 110.0, 110.0) else it } }.toList()
        assertRejected(RouteMatcher(engine::route).match(track, RoutingProfile.HIKING))
    }

    @Test
    fun hugeRecordingIsMatchedQuickly() { // Mengentest: 100 000 Punkte in einem Track, echte Kachel
        val engine = engine()
        val line = RouteLine(saved(plan(engine, listOf(nuerburg, hoheAcht), RoutingProfile.HIKING)))
        val track = List(100_000) { line.pointAt(line.lengthM * it / 99_999) }
        var computeMs = 0L
        val start = System.nanoTime()
        val match = RouteMatcher { w, p ->
            val t = System.nanoTime()
            engine.route(w, p).also { computeMs += (System.nanoTime() - t) / 1_000_000 }
        }.match(track, RoutingProfile.HIKING)
        val ownMs = (System.nanoTime() - start) / 1_000_000 - computeMs
        assertTrue(guided(match).hints.size >= 10)
        println("Mengentest: 100000 Punkte, Engine $computeMs ms, Ausdünnen und Vergleich $ownMs ms")
        assertTrue("Ausdünnen und Vergleich: $ownMs ms", ownMs < 3_000)
    }

    @Test
    fun missingTileKeepsFollowingTheTrack() {
        val engine = BRouterEngine(tmp.newFolder("segments"), profileDir)
        val match = RouteMatcher(engine::route).match(listOf(nuerburg, hoheAcht), RoutingProfile.HIKING)
        assertEquals(RouteMatch.TrackOnly(Reason.NO_DATA), match)
    }

    // --- Regeln ohne Kachel: die „Engine“ liefert eine feste Linie ---

    private fun at(eastM: Double, northM: Double) = shifted(nuerburg, eastM, northM)

    private fun route(vararg points: GeoPoint, hints: List<TurnHint> = emptyList()) = Route(
        RoutingProfile.HIKING, listOf(points.first(), points.last()), points.map { RoutePoint(it.lat, it.lon, null) },
        TrackStats.lengthMeters(points.toList()).toInt(), 600, 0, hints,
    )

    private fun matchAgainst(line: List<GeoPoint>, route: Route) =
        RouteMatcher { w, _ -> RouteResult.Success(route.copy(waypoints = w)) }.match(line, RoutingProfile.HIKING)

    @Test
    fun parallelWayIsAcceptedOnlyWhileGuidanceStaysQuiet() { // zu Fuß bis 35 m, mit dem Rad bis 50 m
        val line = listOf(at(0.0, 0.0), at(3_000.0, 0.0))
        fun beside(m: Double, profile: RoutingProfile): RouteMatch {
            val way = route(at(0.0, 0.0), at(300.0, m), at(2_700.0, m), at(3_000.0, 0.0))
            return RouteMatcher { w, _ -> RouteResult.Success(way.copy(waypoints = w, profile = profile)) }.match(line, profile)
        }
        for ((profile, limitM) in listOf(RoutingProfile.HIKING to 35.0, RoutingProfile.BIKE to 50.0)) {
            val near = beside(limitM - 1, profile)
            assertTrue("$profile ${short(near)}", near is RouteMatch.Guided)
            val walked = announcements(guided(near), line)
            assertTrue("$profile $walked", walked.none { it.kind == Kind.OFF_ROUTE })
            assertRejected(beside(limitM + 1, profile))
        }
    }

    @Test
    fun lengthMayDifferByFivePercentOnly() {
        val line = listOf(at(0.0, 0.0), at(2_000.0, 0.0))
        // Zickzack innerhalb von 50 m: überall nah genug, aber zu lang
        fun zigzag(m: Double) = route(*Array(21) { at(it * 100.0, if (it % 2 == 0) 0.0 else m) })
        assertTrue(matchAgainst(line, zigzag(25.0)) is RouteMatch.Guided) // + 3 %
        assertRejected(matchAgainst(line, zigzag(40.0))) // + 7,7 %
    }

    @Test
    fun sameLineInTheOppositeDirectionIsRejected() {
        val line = listOf(at(0.0, 0.0), at(2_000.0, 0.0))
        assertRejected(matchAgainst(line, route(line[1], line[0])))
    }

    @Test
    fun loopInTheWrongDirectionIsRejected() { // Start, Ziel, Länge und jeder Punkt passen — nur die Reihenfolge nicht
        val loop = listOf(at(0.0, 0.0), at(1_000.0, 0.0), at(1_000.0, 1_000.0), at(0.0, 1_000.0), at(0.0, 0.0))
        assertTrue(matchAgainst(loop, route(*loop.toTypedArray())) is RouteMatch.Guided)
        assertRejected(matchAgainst(loop, route(*loop.asReversed().toTypedArray())))
    }

    @Test
    fun falseUTurnIsRejectedButARealOneIsKept() {
        fun uTurn(index: Int) = listOf(TurnHint(index, TurnCommand.U_TURN, 180, 0))
        val line = listOf(at(0.0, 0.0), at(3_000.0, 0.0))
        // Abstecher von 30 m in einen Seitenweg und zurück: nah genug, aber „Jetzt umkehren“ wäre falsch
        val spur = route(at(0.0, 0.0), at(1_500.0, 0.0), at(1_500.0, 30.0), at(1_500.0, 0.0), at(3_000.0, 0.0), hints = uTurn(2))
        assertRejected(matchAgainst(line, spur))
        val thereAndBack = listOf(at(0.0, 0.0), at(1_500.0, 0.0), at(0.0, 0.0))
        assertTrue(matchAgainst(thereAndBack, route(*thereAndBack.toTypedArray(), hints = uTurn(1))) is RouteMatch.Guided)
    }

    /** Hinweise wie von der Engine: „umkehren“ an den Stellen [turns] (Index). */
    private fun uTurns(vararg turns: Int) = turns.map { TurnHint(it, TurnCommand.U_TURN, 180, 0) }

    @Test
    fun falseUTurnAtABendIsRejectedHoweverSharpTheBendIs() {
        fun fromBend(deg: Double, m: Double) =
            at(1_000.0 + m * cos(Math.toRadians(deg)), m * sin(Math.toRadians(deg))) // 0 = geradeaus weiter
        val bend = at(1_000.0, 0.0)
        for (deg in (100..170 step 10).flatMap { listOf(it, -it) }) {
            val line = listOf(at(0.0, 0.0), bend, fromBend(deg.toDouble(), 1_000.0))
            assertTrue("Knick $deg", matchAgainst(line, route(*line.toTypedArray())) is RouteMatch.Guided)
            for (spurDeg in listOf(0.0, 90.0, -90.0)) for (spurM in listOf(6.0, 20.0, 30.0)) for (hints in listOf(uTurns(2), emptyList())) {
                val match = matchAgainst(line, route(line[0], bend, fromBend(spurDeg, spurM), bend, line[2], hints = hints))
                assertTrue("Knick $deg, Abstecher $spurM m nach $spurDeg: ${short(match)}", match is RouteMatch.TrackOnly)
            }
        }
    }

    @Test
    fun falseUTurnInSerpentinesIsRejected() { // Kehren: fünf Stücke von 150 m, je 15 m auseinander
        val line = (0..4).flatMap { i -> (if (i % 2 == 0) listOf(0.0, 150.0) else listOf(150.0, 0.0)).map { at(it, i * 15.0) } }
        assertTrue(matchAgainst(line, route(*line.toTypedArray())) is RouteMatch.Guided)
        for (i in 1 until line.lastIndex) {
            val tip = shifted(line[i], if (i % 4 in 1..2) 12.0 else -12.0, 0.0) // geradeaus über die Kehre hinaus
            val spur = line.take(i + 1) + tip + line.drop(i)
            assertRejected(matchAgainst(line, route(*spur.toTypedArray(), hints = uTurns(i + 1))))
        }
    }

    @Test
    fun falseUTurnNextToARealOneIsRejected() {
        val tip = at(1_500.0, 0.0)
        val line = listOf(at(0.0, 0.0), tip, at(0.0, 0.0))
        for (beforeM in listOf(5.0, 20.0, 45.0)) {
            val fork = at(1_500.0 - beforeM, 0.0)
            val side = at(1_500.0 - beforeM, 12.0)
            assertRejected(matchAgainst(line, route(line[0], fork, side, fork, tip, line[2], hints = uTurns(2, 4))))
            assertRejected(matchAgainst(line, route(line[0], tip, fork, side, fork, line[2], hints = uTurns(1, 3))))
        }
    }

    @Test
    fun realTurnsAreKeptAlsoInARecordingAndWithoutAHint() {
        val way = listOf(at(0.0, 0.0), at(1_500.0, 0.0), at(0.0, 0.0))
        for (hints in listOf(uTurns(1), emptyList())) for (seed in 1L..5L) {
            val match = matchAgainst(recorded(way, stepM = 5.0, seed = seed), route(*way.toTypedArray(), hints = hints))
            assertEquals("Lauf $seed ${short(match)}", hints, guided(match).hints)
        }
    }

    @Test
    fun realTurnAnnouncedAsSomethingElseIsRejected() {
        val way = listOf(at(0.0, 0.0), at(1_500.0, 0.0), at(0.0, 0.0))
        assertRejected(matchAgainst(way, route(*way.toTypedArray(), hints = listOf(TurnHint(1, TurnCommand.RIGHT, 86, 0)))))
    }

    @Test
    fun shortWantedSpurOfAPlannedRouteIsKept() { // z. B. 15 oder 40 m zu einem Aussichtspunkt und zurück
        for (spurM in listOf(15.0, 40.0)) {
            val line = listOf(at(0.0, 0.0), at(1_500.0, 0.0), at(1_500.0, spurM), at(1_500.0, 0.0), at(3_000.0, 0.0))
            assertEquals(uTurns(2), guided(matchAgainst(line, route(*line.toTypedArray(), hints = uTurns(2)))).hints)
        }
    }

    @Test
    fun severalMisleadingSupportPointsAreAllLeftOut() {
        val off = listOf(at(900.0, 8.0), at(2_100.0, 8.0))
        val line = listOf(at(0.0, 0.0), off[0], at(1_500.0, 0.0), off[1], at(3_000.0, 0.0))
        val match = RouteMatcher { w, _ ->
            // je Stützpunkt neben dem Weg ein Abstecher von 20 m
            val spurs = listOf(900.0, 2_100.0).filterIndexed { i, _ -> off[i] in w }.flatMap { listOf(at(it, 0.0), at(it, 20.0), at(it, 0.0)) }
            val turns = List(spurs.size / 3) { 2 + 3 * it }.toIntArray()
            val points = listOf(at(0.0, 0.0)) + spurs + at(3_000.0, 0.0)
            RouteResult.Success(route(*points.toTypedArray(), hints = uTurns(*turns)).copy(waypoints = w))
        }.match(line, RoutingProfile.HIKING)
        assertEquals("ohne Abstecher", 2, guided(match).points.size)
    }

    @Test
    fun supportPointThatLeadsIntoASideWayIsLeftOut() {
        // ein GPS-Punkt liegt 8 m neben dem Weg; wird er Stützpunkt, schickt die Engine in den Seitenweg und zurück
        val line = listOf(at(0.0, 0.0), at(700.0, 0.0), at(1_500.0, 8.0), at(2_300.0, 0.0), at(3_000.0, 0.0))
        val plain = route(at(0.0, 0.0), at(3_000.0, 0.0))
        val spur = route(
            at(0.0, 0.0), at(1_500.0, 0.0), at(1_500.0, 30.0), at(1_500.0, 0.0), at(3_000.0, 0.0),
            hints = listOf(TurnHint(2, TurnCommand.U_TURN, 180, 0)),
        )
        val match = RouteMatcher { w, _ -> RouteResult.Success((if (line[2] in w) spur else plain).copy(waypoints = w)) }
            .match(line, RoutingProfile.HIKING)
        assertTrue("kein falsches „umkehren“", guided(match).hints.isEmpty())
    }

    @Test
    fun destinationAwayFromTheWayIsPartOfTheGuidedLine() {
        val line = listOf(at(-200.0, 0.0), at(0.0, 0.0), at(2_000.0, 0.0), at(2_000.0, 200.0))
        val hint = TurnHint(0, TurnCommand.LEFT, -90, 0)
        val route = guided(matchAgainst(line, route(at(0.0, 0.0), at(2_000.0, 0.0), hints = listOf(hint))))
        assertEquals(line, route.points.map { GeoPoint(it.lat, it.lon) })
        assertEquals("Hinweis bleibt an seiner Kreuzung", 1, route.hints.single().pointIndex)
        assertEquals(2_400.0, route.lengthM.toDouble(), 5.0)
    }

    @Test
    fun supportPointsKeepEndsTurningPointAndCorners() {
        val tip = at(2_000.0, 0.0)
        val line = List(200) { at(it * 10.0, 0.0) } + tip + List(200) { at(1_990.0 - it * 10.0, 0.0) }
        val few = RouteMatcher.supportPoints(line, 5).map { line[it] }
        assertTrue("$few", few.size <= 5 && few.first() == line.first() && few.last() == line.last() && tip in few)
        assertTrue(RouteMatcher.supportPoints(line, 20).size <= 20)
        assertEquals(listOf(0, 1), RouteMatcher.supportPoints(line.take(2), 20))
    }

    @Test
    fun engineProblemsGiveAReasonAndCancelStartsNothing() {
        val line = listOf(at(0.0, 0.0), at(2_000.0, 0.0))
        fun with(result: RouteResult) = RouteMatcher { _, _ -> result }.match(line, RoutingProfile.HIKING)
        assertEquals(RouteMatch.TrackOnly(Reason.NO_DATA), with(RouteResult.BrokenTiles("too short")))
        assertEquals(RouteMatch.TrackOnly(Reason.NOT_COMPUTED), with(RouteResult.Timeout))
        assertEquals(RouteMatch.TrackOnly(Reason.NOT_COMPUTED), with(RouteResult.Failed("x")))
        assertRejected(with(RouteResult.NoRoute("x")))
        assertEquals(RouteMatch.Cancelled, with(RouteResult.Cancelled))
        assertRejected(RouteMatcher { _, _ -> error("nicht rechnen") }.match(List(3) { nuerburg }, RoutingProfile.HIKING))
    }
}
