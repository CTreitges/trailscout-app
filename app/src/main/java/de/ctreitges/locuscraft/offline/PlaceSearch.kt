package de.ctreitges.locuscraft.offline

import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.TrackStats
import java.text.Normalizer
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Ein Treffer; Entfernung und Richtung (Grad, 0 = Nord, 90 = Ost) vom eigenen Standort aus, ohne Standort null. Das
 * Wort zur Richtung („Nordost“) liefert `GuidanceSession.compassWord`.
 */
data class PlaceHit(val place: MapPlace, val distanceM: Double?, val bearingDeg: Double?)

/**
 * Suche in den Orten der Offline-Karte. Groß- und Kleinschreibung, Akzente, Umlaut-Punkte und Bindestriche sind egal,
 * „ss“ findet „ß“, „ue“ auch „ü“, „St.“ auch „Sankt“. Einmal je Ortsliste anlegen: Die Vergleichstexte werden beim Anlegen berechnet.
 */
class PlaceSearch(places: List<MapPlace>) {
    /** [short] ist der Name ohne Zusatz in Klammern: „Neustadt (Wied)“ heißt auch „Neustadt“. */
    private class Entry(val place: MapPlace, val key: String, val short: String)

    private val entries = places.map { Entry(it, normalize(it.name), normalize(it.name.substringBefore('('))) }

    /**
     * Höchstens [limit] Treffer: zuerst der genaue Name (ein Zusatz in Klammern zählt nicht), dann Namen, die so anfangen, dann Namen mit einem solchen
     * Wort, zuletzt Namen, die den Text irgendwo enthalten. In jeder Gruppe das Nächste zuerst, ohne Standort [from]
     * das Größte. Unter [MIN_CHARS] Zeichen gibt es keine Treffer.
     */
    fun search(text: String, from: GeoPoint?, limit: Int = MAX_HITS): List<PlaceHit> {
        val needle = normalize(text)
        if (needle.length < MIN_CHARS) return emptyList()
        val umlauts = UMLAUT_PAIRS.replace(needle) { it.value.take(1) } // „Nuerburg“ → „nurburg“, wie „Nürburg“ ohne Punkte
        val ranked = entries.mapNotNull { e ->
            (rank(e, needle) ?: rank(e, umlauts))?.let { it to PlaceHit(e.place, from?.let { f -> TrackStats.distanceMeters(f, e.place.point) }, null) }
        }.sortedWith(
            compareBy<Pair<Int, PlaceHit>> { it.first }.thenBy { it.second.distanceM ?: 0.0 }
                .thenBy { it.second.place.kind }.thenBy { it.second.place.name },
        )
        val hits = mutableListOf<PlaceHit>()
        for ((_, hit) in ranked) {
            val found = hit.copy(bearingDeg = from?.let { bearing(it, hit.place.point) })
            val known = hits.indexOfFirst { isSame(it.place, hit.place) }
            when {
                known >= 0 -> if (hit.place.kind < hits[known].place.kind) hits[known] = found
                hits.size < limit -> hits += found
            }
        }
        return hits
    }

    private fun rank(e: Entry, needle: String): Int? = when {
        e.key == needle || e.short == needle -> 0
        e.key.startsWith(needle) -> 1
        e.key.contains(" $needle") -> 2
        e.key.contains(needle) -> 3
        else -> null
    }

    /**
     * Derselbe Ort zweimal: in zwei Kartenteilen, die sich am Rand überlappen, oder als Stadt und als ihr Ortsteil
     * gleichen Namens („Siegen“). Der größere bleibt.
     */
    private fun isSame(a: MapPlace, b: MapPlace) = a.name == b.name && TrackStats.distanceMeters(a.point, b.point) < SAME_PLACE_M

    companion object {
        const val MIN_CHARS = 2
        const val MAX_HITS = 20

        /** Karte Rheinland-Pfalz: 25 gleichnamige Paare unter 1 km, von 1 bis 3 km nur noch 6. */
        private const val SAME_PLACE_M = 1000.0
        private val MARKS = Regex("\\p{Mn}+")
        private val SEPARATORS = Regex("[^\\p{L}\\p{N}]+")
        private val UMLAUT_PAIRS = Regex("[aou]e")
        private val SAINT = Regex("\\bst (?=.)")

        /** Wie `LibraryView.normalize`, dazu „ß“ als „ss“ und Bindestrich, Punkt oder Klammer als Leerzeichen, „St. …“ als „Sankt …“. */
        internal fun normalize(s: String): String {
            val plain = MARKS.replace(Normalizer.normalize(s.lowercase(Locale.GERMAN), Normalizer.Form.NFD), "")
            return SAINT.replace(SEPARATORS.replace(plain.replace("ß", "ss"), " ").trim(), "sankt ")
        }

        /** Anfangskurs auf dem Großkreis von [a] nach [b], 0 bis unter 360 Grad. */
        internal fun bearing(a: GeoPoint, b: GeoPoint): Double {
            val lat1 = Math.toRadians(a.lat)
            val lat2 = Math.toRadians(b.lat)
            val dLon = Math.toRadians(b.lon - a.lon)
            val deg = Math.toDegrees(atan2(sin(dLon) * cos(lat2), cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)))
            return (deg + 360.0) % 360.0
        }
    }
}
