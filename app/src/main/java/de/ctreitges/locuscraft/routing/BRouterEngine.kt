package de.ctreitges.locuscraft.routing

import btools.router.LcHintAccess
import btools.router.OsmNodeNamed
import btools.router.OsmTrack
import btools.router.RoutingContext
import btools.router.RoutingEngine
import de.ctreitges.locuscraft.track.GeoPoint
import java.io.File
import kotlin.math.abs

/**
 * Offline-Routing mit BRouter 1.7.10 (eingebettet, ADR 0003 R1). Reines Kotlin/Java ohne Android: rechnet aus Punkten
 * und Profil eine Route aus lokalen Kacheln. Blockiert — Aufrufer rechnen im Hintergrund (Bedrohungsmodell R6).
 *
 * @param segmentDir Ordner mit den `.rd5`-Kacheln
 * @param profileDir Ordner mit den `.brf`-Profilen und `lookups.dat`
 *
 * Quelle: BRouter 1.7.10, `btools.router.RoutingEngine` (Konstruktor, `doRun(maxRunningTime)`, `quite`,
 * `getErrorMessage`, `getFoundTrack`), `btools.router.RoutingContext` (`localFunction`, `turnInstructionMode`) und
 * `btools.server.RouteServer` (gleiche Nutzung ohne Ausgabedatei).
 */
class BRouterEngine(
    private val segmentDir: File,
    private val profileDir: File,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
) {
    /** Gerade laufende Berechnung, damit [cancel] sie stoppen kann. */
    @Volatile
    private var running: RoutingEngine? = null

    /**
     * Route über [waypoints]. [alternative] 0 ist die beste Strecke, 1 bis [MAX_ALTERNATIVE] sind Varianten der Engine
     * (`RoutingContext.alternativeIdx`), die auch gleich verlaufen können; siehe [otherRoute].
     */
    fun route(waypoints: List<GeoPoint>, profile: RoutingProfile, alternative: Int = 0, limitMs: Long = timeoutMs): RouteResult {
        require(waypoints.size >= 2) { "Start und Ziel nötig" }
        require(alternative in 0..MAX_ALTERNATIVE) { "Variante $alternative" }
        return calculate(waypoints, profile, RoutingEngine.BROUTER_ENGINEMODE_ROUTING, limitMs) { alternativeIdx = alternative }
    }

    /**
     * Rundkurs-Vorschlag der Engine ab [start]: über Punkte auf einem Halbkreis mit [radiusM] in Richtung
     * [directionDeg] (0 = Norden, 90 = Osten) und zurück. Die Länge ergibt sich aus den Wegen und ist nur grob das
     * Fünf- bis Siebenfache des Radius; auf eine Wunschlänge bringt sie `planner.RoundTrip`.
     *
     * Quelle: BRouter 1.7.10, `RoutingEngine.doRoundTrip()`, `RoutingContext.roundTripDistance` und `startDirection`.
     */
    fun roundTrip(
        start: GeoPoint,
        profile: RoutingProfile,
        radiusM: Int,
        directionDeg: Int,
        limitMs: Long = timeoutMs,
    ): RouteResult {
        require(radiusM > 0) { "Radius $radiusM" }
        return calculate(listOf(start), profile, RoutingEngine.BROUTER_ENGINEMODE_ROUNDTRIP, limitMs) {
            roundTripDistance = radiusM
            startDirection = Math.floorMod(directionDeg, 360)
        }
    }

    /**
     * „Andere Strecke“: die nächste Variante nach [alternative], die sichtbar anders verläuft als die gezeigte Linie
     * [shown]. Nach der letzten Variante geht es wieder mit der besten Strecke weiter. [isCancelled] beendet die Suche
     * auch zwischen zwei Varianten.
     */
    fun otherRoute(
        shown: Route,
        alternative: Int,
        limitMs: Long = timeoutMs,
        isCancelled: () -> Boolean = { false },
    ): OtherRoute {
        val deadline = System.nanoTime() + limitMs * NANOS_PER_MS
        for (step in 1..MAX_ALTERNATIVE) {
            if (isCancelled()) return OtherRoute.Failed(RouteResult.Cancelled)
            val next = (alternative + step) % (MAX_ALTERNATIVE + 1)
            val left = (deadline - System.nanoTime()) / NANOS_PER_MS
            if (left <= 0) return OtherRoute.Failed(RouteResult.Timeout)
            when (val result = route(shown.waypoints, shown.profile, next, left)) {
                is RouteResult.Success ->
                    if (RouteShape.differs(result.route.points, shown.points)) return OtherRoute.Found(result.route, next)
                is RouteResult.NoRoute -> Unit // diese Variante gibt es nicht, die nächste vielleicht
                else -> return OtherRoute.Failed(result)
            }
        }
        return OtherRoute.None
    }

    private fun calculate(
        waypoints: List<GeoPoint>,
        profile: RoutingProfile,
        mode: Int,
        limitMs: Long,
        configure: RoutingContext.() -> Unit,
    ): RouteResult {
        val invalid = waypoints.filterNot(::isValid)
        if (invalid.isNotEmpty()) return RouteResult.Failed("ungültige Koordinaten: $invalid")
        val engine = try {
            RoutingEngine(null, null, segmentDir, toNodes(waypoints), context(profile).apply(configure), mode)
                .apply { quite = true } // sonst schreibt die Engine die Route als GPX nach stdout
        } catch (e: Exception) {
            return RouteResult.Failed("Profil: ${e.message}")
        }
        // Der Rundkurs der Engine rechnet ohne Zeitlimit (doRoundTrip ruft doRouting(0)); hier hält ein Wecker sie an.
        val alarm = if (mode == RoutingEngine.BROUTER_ENGINEMODE_ROUNDTRIP) Alarm(engine, limitMs) else null
        running = engine
        try {
            engine.doRun(limitMs)
        } catch (e: Exception) { // doRun fängt selbst fast alles; das hier ist die letzte Sicherung (R4)
            return RouteResult.Failed(e.message ?: e.toString())
        } catch (e: Error) { // z. B. OutOfMemoryError bei kaputter Kachel
            return RouteResult.Failed(e.toString())
        } finally {
            running = null
            alarm?.stop()
        }
        engine.errorMessage?.let {
            val result = classify(it)
            return if (result == RouteResult.Cancelled && alarm?.fired == true) RouteResult.Timeout else result
        }
        val track = engine.foundTrack
        if (track.nodes.size < 2) {
            return tileWithoutHead()?.let { RouteResult.BrokenTiles("$it too short") } ?: RouteResult.NoRoute("leere Route")
        }
        return RouteResult.Success(toRoute(track, waypoints, profile))
    }

    /**
     * Leere oder winzige Kachel, der schon der Kopf fehlt. Die Engine bricht daran ohne Meldung ab (`EOFException` ohne
     * Text aus `PhysicalFile`), übrig bleibt nur eine leere Route.
     */
    private fun tileWithoutHead(): String? =
        segmentDir.listFiles { f -> f.name.endsWith(".rd5") && f.length() < TILE_HEAD_BYTES }?.firstOrNull()?.name

    /** Hält [engine] nach [limitMs] an, wenn sie bis dahin nicht fertig ist. */
    private class Alarm(engine: RoutingEngine, limitMs: Long) {
        @Volatile
        var fired = false
            private set

        private val thread = Thread {
            try {
                Thread.sleep(limitMs)
                fired = true
                engine.terminate()
            } catch (_: InterruptedException) {
                // rechtzeitig fertig
            }
        }.apply {
            isDaemon = true
            start()
        }

        fun stop() = thread.interrupt()
    }

    private fun context(profile: RoutingProfile) = RoutingContext().apply {
        localFunction = File(profileDir, profile.fileName).path
        // Hinweise berechnen; die Profile setzen „auto“ (1), das übernimmt diese Vorgabe (RoutingContext.readGlobalConfig).
        turnInstructionMode = TURN_INSTRUCTIONS_OSMAND
    }

    /**
     * Stoppt die laufende Berechnung (z. B. Planer verlassen oder neu geplant); [route] liefert dann
     * [RouteResult.Cancelled], ebenso [roundTrip] und [otherRoute]. Quelle: `RoutingEngine.terminate()`.
     */
    fun cancel() {
        running?.terminate()
    }

    private fun isValid(p: GeoPoint) = p.lat.isFinite() && p.lon.isFinite() && p.lat in -90.0..90.0 && p.lon in -180.0..180.0

    private fun toRoute(track: OsmTrack, waypoints: List<GeoPoint>, profile: RoutingProfile): Route {
        val points = track.nodes.map {
            RoutePoint(
                lat = it.iLat / MICRO - 90.0,
                lon = it.iLon / MICRO - 180.0,
                elevationM = if (it.sElev == Short.MIN_VALUE) null else it.elev,
                timeS = it.time.toDouble(), // OsmPathElement.getTime(): Sekunden ab Start
            )
        }
        val hints = LcHintAccess.hints(track).map {
            val angle = LcHintAccess.angle(it)
            TurnHint(
                pointIndex = LcHintAccess.indexInTrack(it),
                command = TurnCommand.fromEngine(LcHintAccess.command(it)),
                angleDeg = if (angle == Float.MAX_VALUE) null else angle.toInt(),
                distanceToNextM = LcHintAccess.distanceToNext(it).toInt(),
                roundaboutExit = roundaboutExit(LcHintAccess.roundaboutExit(it)),
            )
        }
        return Route(profile, waypoints, points, track.distance, track.totalSeconds, track.ascend, hints)
    }

    companion object {
        /** Zeitlimit laut ADR 0003 („≈ 30 s“), danach „Keine Route gefunden“. */
        const val DEFAULT_TIMEOUT_MS = 30_000L

        /** Letzte Variante der Engine (`getAlternativeIdx(0, 3)`). */
        const val MAX_ALTERNATIVE = 3
        private const val NANOS_PER_MS = 1_000_000L

        /** BRouter speichert Koordinaten als Mikrograd mit Versatz 180°/90° (OsmNode.ilon/ilat). */
        private const val MICRO = 1_000_000.0
        private const val TURN_INSTRUCTIONS_OSMAND = 3

        /** So viele Bytes liest `PhysicalFile` als Kopf einer Kachel. */
        private const val TILE_HEAD_BYTES = 200L

        /** „checkum error“ ist ein Tippfehler in BRouter (`OsmFile`, beschädigter Inhalt); eine neue Fassung kann ihn beheben. */
        private val BROKEN_TILE_MESSAGES = listOf(
            "lookup version mismatch", "too short", "checksum error", "checkum error", "old, unsupported data-format",
            "error reading datafile",
        )

        /**
         * Wegpunkte für die Engine: Namen „from“, „via<n>“, „to“ und Mikrograd mit Versatz, gerundet — wie
         * `btools.server.request.ServerHandler` (BRouter prüft Namen per startsWith("via")).
         */
        internal fun toNodes(waypoints: List<GeoPoint>): MutableList<OsmNodeNamed> =
            waypoints.mapIndexed { index, point ->
                OsmNodeNamed().apply {
                    name = when (index) {
                        0 -> "from"
                        waypoints.lastIndex -> "to"
                        else -> "via$index"
                    }
                    ilon = ((point.lon + 180.0) * MICRO + 0.5).toInt()
                    ilat = ((point.lat + 90.0) * MICRO + 0.5).toInt()
                }
            }.toMutableList()

        /**
         * Ausfahrt der Engine → Nummer ab 1, sonst null. BRouter zählt im Uhrzeigersinn negativ (Befehl RNLB, 14;
         * VoiceHint.calcCommand in 1.7.10), die Nummer der Ausfahrt ist der Betrag (Review PR #22).
         */
        internal fun roundaboutExit(raw: Int): Int? = abs(raw).takeIf { it > 0 }

        /**
         * Fehlermeldung der Engine → Ergebnis. Meldungstexte aus BRouter 1.7.10 (RoutingEngine, NodesCache;
         * kaputte Kachel: `btools.mapaccess.PhysicalFile` „lookup version mismatch“, „file of size … too short“,
         * „top index checksum error“, `OsmFile` „checkum error“ und „old, unsupported data-format“, NodesCache
         * „error reading datafile …“).
         */
        internal fun classify(message: String): RouteResult {
            TileName.fromMissingMessage(message)?.let { return RouteResult.MissingTiles(listOf(it)) }
            return when {
                "operation killed" in message -> RouteResult.Cancelled
                "timeout after" in message -> RouteResult.Timeout
                BROKEN_TILE_MESSAGES.any { it in message } -> RouteResult.BrokenTiles(message)
                "not mapped in existing datafile" in message || "no track found" in message ||
                    "island detected" in message -> // Punkt auf einem Wegstück ohne Verbindung zum übrigen Netz
                    RouteResult.NoRoute(message)
                else -> RouteResult.Failed(message)
            }
        }
    }
}
