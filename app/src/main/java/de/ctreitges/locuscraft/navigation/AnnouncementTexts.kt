package de.ctreitges.locuscraft.navigation

import de.ctreitges.locuscraft.routing.TurnCommand
import de.ctreitges.locuscraft.routing.TurnHint
import kotlin.math.roundToLong

/**
 * Eigene deutsche Ansagetexte (nicht aus Locus übernommen) für die Sprachausgabe und die Anzeige. Zahlen so
 * geschrieben, dass eine deutsche TTS-Stimme sie richtig spricht („9,6 Kilometer“, „zweite Ausfahrt“).
 */
object AnnouncementTexts {
    const val ARRIVED = "Sie haben das Ziel erreicht."
    const val OFF_ROUTE = "Sie haben die Route verlassen."
    const val BACK_ON_ROUTE = "Wieder auf der Route."

    /** Für Teil 2: Neuberechnung nach [OFF_ROUTE]; ohne Routing-Daten [NO_ROUTING_DATA]. */
    const val REROUTING = "Route wird neu berechnet."
    const val NO_ROUTING_DATA = "Keine Routing-Daten. Folgen Sie der Richtung zur Route."
    const val NO_NEW_ROUTE = "Keine neue Route gefunden. Folgen Sie der Richtung zur Route."

    const val TRACK_BACK = "Wieder auf dem Track."
    const val TRACK_END = "Ende des Tracks erreicht."

    private val ORDINALS =
        listOf("erste", "zweite", "dritte", "vierte", "fünfte", "sechste", "siebte", "achte", "neunte", "zehnte")

    /** Handlung zu einem Hinweis klein geschrieben („links abbiegen“); null = nicht ansagen (Ziel, unbekannt). */
    fun action(hint: TurnHint): String? = when (hint.command) {
        TurnCommand.STRAIGHT -> "geradeaus weiter"
        TurnCommand.LEFT -> "links abbiegen"
        TurnCommand.SLIGHT_LEFT -> "leicht links abbiegen"
        TurnCommand.SHARP_LEFT -> "scharf links abbiegen"
        TurnCommand.RIGHT -> "rechts abbiegen"
        TurnCommand.SLIGHT_RIGHT -> "leicht rechts abbiegen"
        TurnCommand.SHARP_RIGHT -> "scharf rechts abbiegen"
        TurnCommand.KEEP_LEFT -> "links halten"
        TurnCommand.KEEP_RIGHT -> "rechts halten"
        TurnCommand.U_TURN -> "umkehren"
        TurnCommand.ROUNDABOUT -> roundabout(hint.roundaboutExit)
        TurnCommand.EXIT_LEFT -> "die Ausfahrt links nehmen"
        TurnCommand.EXIT_RIGHT -> "die Ausfahrt rechts nehmen"
        TurnCommand.BEELINE -> "in Luftlinie weiter"
        TurnCommand.OFF_ROUTE, TurnCommand.END, TurnCommand.OTHER -> null
    }

    /** Großgeschrieben für die Anzeige der nächsten Abbiegung. */
    fun label(action: String): String = action.replaceFirstChar { it.uppercase() }

    fun pre(action: String, distanceM: Double): String = "In ${inDistance(distanceM)} $action."

    fun now(action: String, then: String? = null): String =
        if (then == null) "Jetzt $action." else "Jetzt $action, dann $then."

    fun start(remainingM: Double): String = "Navigation gestartet. ${label(length(remainingM))} bis zum Ziel."

    /** Erste Ansage nach einer Neuberechnung (statt [start]). */
    fun newRoute(remainingM: Double): String = "Neue Route. ${label(length(remainingM))} bis zum Ziel."

    fun destinationAhead(distanceM: Double): String = "In ${inDistance(distanceM)} erreichen Sie das Ziel."

    fun trackStart(lengthM: Double): String = "Track folgen. ${label(length(lengthM))}."

    fun trackLeft(offsetM: Double): String = "Achtung, Sie haben den Track verlassen. Abstand ${length(offsetM)}."

    /** Entfernung nach „In“ (Dativ): „120 Metern“, „einem Kilometer“, „1,5 Kilometern“. */
    fun inDistance(meters: Double): String {
        val rounded = roundMeters(meters)
        if (rounded < 1000) return "$rounded Metern"
        val km = kilometers(meters)
        return if (km == "1") "einem Kilometer" else "$km Kilometern"
    }

    /** Länge im Nominativ: „800 Meter“, „ein Kilometer“, „9,6 Kilometer“. */
    fun length(meters: Double): String {
        val rounded = roundMeters(meters)
        if (rounded < 1000) return "$rounded Meter"
        val km = kilometers(meters)
        return if (km == "1") "ein Kilometer" else "$km Kilometer"
    }

    private fun roundaboutExit(exit: Int): String = ORDINALS.getOrNull(exit - 1)?.let { "die $it Ausfahrt" }
        ?: "Ausfahrt $exit"

    private fun roundabout(exit: Int?): String =
        if (exit == null || exit < 1) "in den Kreisverkehr" else "im Kreisverkehr ${roundaboutExit(exit)} nehmen"

    /** Unter 200 m auf 10 m (mindestens 10), sonst auf 50 m — genauer hört niemand hin, GPS ist nicht genauer. */
    private fun roundMeters(meters: Double): Long {
        val m = meters.coerceAtLeast(0.0)
        return if (m < 195) (m / 10).roundToLong().coerceAtLeast(1) * 10 else (m / 50).roundToLong() * 50
    }

    /** Kilometer mit einer Nachkommastelle und Komma, ohne „,0“. */
    private fun kilometers(meters: Double): String {
        val tenths = (meters / 100).roundToLong()
        return if (tenths % 10 == 0L) "${tenths / 10}" else "${tenths / 10},${tenths % 10}"
    }
}
