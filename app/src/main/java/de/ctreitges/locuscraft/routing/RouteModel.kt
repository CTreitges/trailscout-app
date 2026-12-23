package de.ctreitges.locuscraft.routing

import de.ctreitges.locuscraft.track.GeoPoint

/**
 * Routing-Profile. Die Dateien stammen unverändert aus dem BRouter-Release 1.7.10 (`profiles2/`), nicht aus Locus.
 * Wandern = `hiking-mountain`, Rad = `trekking` (Entscheidungs-Log des Goal-Files M2a).
 */
enum class RoutingProfile(val fileName: String) {
    HIKING("hiking-mountain.brf"),
    BIKE("trekking.brf"),
}

/**
 * Punkt der berechneten Linie; Höhe in Metern, falls die Kachel eine liefert. [timeS] = Sekunden ab Start laut
 * Engine (Grundlage der Restzeit in der Navigation), null bei Linien ohne Zeiten.
 */
data class RoutePoint(val lat: Double, val lon: Double, val elevationM: Double?, val timeS: Double? = null)

/** Art eines Abbiege-Hinweises; Grundlage für die Ansagen in M2b. */
enum class TurnCommand {
    STRAIGHT, LEFT, SLIGHT_LEFT, SHARP_LEFT, RIGHT, SLIGHT_RIGHT, SHARP_RIGHT, KEEP_LEFT, KEEP_RIGHT,
    U_TURN, OFF_ROUTE, ROUNDABOUT, BEELINE, EXIT_LEFT, EXIT_RIGHT, END, OTHER;

    companion object {
        /**
         * Befehlsnummern der Engine.
         * Quelle: BRouter 1.7.10, brouter-core/src/main/java/btools/router/VoiceHint.java (C=1 … ER=18, END=100).
         */
        fun fromEngine(code: Int): TurnCommand = when (code) {
            1 -> STRAIGHT
            2 -> LEFT
            3 -> SLIGHT_LEFT
            4 -> SHARP_LEFT
            5 -> RIGHT
            6 -> SLIGHT_RIGHT
            7 -> SHARP_RIGHT
            8 -> KEEP_LEFT
            9 -> KEEP_RIGHT
            10, 11, 15 -> U_TURN
            12 -> OFF_ROUTE
            13, 14 -> ROUNDABOUT
            16 -> BEELINE
            17 -> EXIT_LEFT
            18 -> EXIT_RIGHT
            100 -> END
            else -> OTHER
        }
    }
}

/**
 * Abbiege-Hinweis an [pointIndex] der Linie, [distanceToNextM] bis zum nächsten Hinweis; [roundaboutExit] = Nummer
 * der Ausfahrt bei [TurnCommand.ROUNDABOUT], sonst null.
 */
data class TurnHint(
    val pointIndex: Int,
    val command: TurnCommand,
    val angleDeg: Int?,
    val distanceToNextM: Int,
    val roundaboutExit: Int? = null,
)

/** Berechnete Route. [waypoints] sind die angefragten Punkte (für die Luftlinie abseits von Wegen, Teil 3). */
data class Route(
    val profile: RoutingProfile,
    val waypoints: List<GeoPoint>,
    val points: List<RoutePoint>,
    val lengthM: Int,
    val durationS: Int,
    val ascentM: Int,
    val hints: List<TurnHint>,
)

/** Ergebnis einer Routenberechnung; Fehler sind Werte, keine Ausnahmen (Bedrohungsmodell R4). */
sealed interface RouteResult {
    data class Success(val route: Route) : RouteResult

    /** Routing-Daten für diese Gebiete fehlen; Namen sind geprüft (Muster `E5_N50`). */
    data class MissingTiles(val tiles: List<String>) : RouteResult

    /**
     * Routing-Daten kaputt oder veraltet (abgeschnitten, falsche Version). [tiles] = was neu zu laden ist; das bestimmt
     * nur `BrokenRouteNotes.Attempt`, damit Vermerk und Angebot nie auseinanderlaufen. Von der Engine kommt es leer.
     */
    data class BrokenTiles(val detail: String, val tiles: List<String> = emptyList()) : RouteResult

    /** Zeitlimit überschritten (Bedrohungsmodell R6). */
    data object Timeout : RouteResult

    /** Per [BRouterEngine.cancel] abgebrochen. */
    data object Cancelled : RouteResult

    /** Kein Weg gefunden (Punkt außerhalb der Daten, Ziel unerreichbar). */
    data class NoRoute(val detail: String) : RouteResult

    /** Sonstiger Fehler der Engine, z. B. kaputte Kachel. */
    data class Failed(val detail: String) : RouteResult
}
