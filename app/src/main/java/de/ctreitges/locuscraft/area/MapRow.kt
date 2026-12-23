package de.ctreitges.locuscraft.area

import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.track.TrackStats

/** Die neun Fälle der Zeile „Karte“ (`docs/design/data-and-guides.md` A.5, M1 bis M9). */
enum class MapCase {
    /** M1: Die gezeigte Karte zeigt die Kartenmitte. */
    SHOWN,

    /** M2: Nur eine andere Karte auf dem Handy zeigt sie; [MapRow.choice] nennt, welche. */
    NOT_CHOSEN,

    /** M3: Einer der drei Deutschland-Teile ist kaputt, und die Kartenmitte liegt in seinem Gebiet. */
    BROKEN,

    /** M4: Am Rand ist Karte, in der Mitte nicht; [MapRow.part] ergänzt sie. */
    PARTIAL,

    /** M5: wie [PARTIAL], aber die App hat dafür keine Karte. */
    PARTIAL_ONLY,

    /** M6: nirgends Karte, [MapRow.part] fehlt. Nur dieser Fall ist einen Hinweis auf der Karte wert (A.6). */
    MISSING,

    /** M7: nirgends Karte, die Mitte liegt im Ausland; [MapRow.part] gibt es nur für den deutschen Rand. */
    GERMAN_EDGE,

    /** M8: nirgends Karte, alles liegt im Ausland. */
    ABROAD,

    /** M9: nirgends Karte, obwohl der Teil da ist, etwa auf dem Meer. */
    NOTHING_HERE,
}

/** Zeile „Karte“ für eine Gegend. */
data class MapRow(
    val case: MapCase,
    val state: DataState,
    /** Teil, den der Knopf der Zeile holt: „Laden“ oder „Neu laden“; null = kein solcher Knopf. */
    val part: MapPart? = null,
    /** Bei [MapCase.NOT_CHOSEN] die Wahl für „Diese Karte zeigen“. */
    val choice: String? = null,
    /** Bei „alt“: Tag der Herstellung. */
    val sinceMs: Long? = null,
) {
    companion object {
        /**
         * Auswertung von oben nach unten, die erste passende Zeile der Tabelle gilt. Eine kaputte Datei zählt nur als einer
         * der drei Teile, und nur in dessen eingebautem Gebiet; jede andere kaputte Datei ist hier so gut wie nicht da.
         */
        internal fun of(region: AreaRegion, maps: PhoneMaps, nowMs: Long): MapRow {
            val center = GeoPoint(region.centerLat, region.centerLon)
            val nearest = MapPart.forCenter(center.lat)
            val here = maps.files.filter { it.shows(center) }
            val shownHere = here.filter { it.choice == maps.shown }
            if (shownHere.isNotEmpty()) return shown(shownHere, nearest, nowMs)
            here.firstOrNull()?.let { return MapRow(MapCase.NOT_CHOSEN, DataState.PRESENT, choice = it.choice) }

            val broken = maps.files.filter { it.isBroken }.mapNotNull { it.part }.filter { it.bounds.contains(center) }
            if (broken.isNotEmpty()) return MapRow(MapCase.BROKEN, DataState.BROKEN, broken.preferring(nearest))

            val loaded = maps.files.filter { !it.isBroken }.mapNotNull { it.part }
            val inGermany = GermanyOutline.contains(center)
            val points = region.samplePoints
            if (points.any { point -> maps.files.any { it.shows(point) } }) {
                return if (inGermany && nearest !in loaded) MapRow(MapCase.PARTIAL, DataState.PARTIAL, nearest)
                else MapRow(MapCase.PARTIAL_ONLY, DataState.PARTIAL)
            }
            if (inGermany && nearest !in loaded) return MapRow(MapCase.MISSING, DataState.MISSING, nearest)
            val germanEdge = points.filter(GermanyOutline::contains)
            if (!inGermany && germanEdge.isEmpty()) return MapRow(MapCase.ABROAD, DataState.MISSING)
            val edge = germanEdge.filter { MapPart.forCenter(it.lat) !in loaded }.minByOrNull { TrackStats.distanceMeters(center, it) }
            return if (inGermany || edge == null) MapRow(MapCase.NOTHING_HERE, DataState.UNAVAILABLE)
            else MapRow(MapCase.GERMAN_EDGE, DataState.MISSING, MapPart.forCenter(edge.lat))
        }

        /**
         * M1: Alt ist die Karte nur, wenn die jüngste Datei mit Daten in der Mitte alt ist und jeder Tag bekannt ist. Neu
         * laden lässt sich nur einer der drei Teile.
         */
        private fun shown(here: List<PhoneMap>, nearest: MapPart, nowMs: Long): MapRow {
            val youngest = here.maxOf { it.madeMs }
            val isOld = here.all { DataAge.isOld(it.madeMs, DataAge.MAP_MONTHS, nowMs) }
            return if (isOld) MapRow(MapCase.SHOWN, DataState.OLD, here.mapNotNull { it.part }.preferring(nearest), sinceMs = youngest)
            else MapRow(MapCase.SHOWN, DataState.PRESENT)
        }

        /** Sind mehrere Teile gemeint, der nach der Kartenmitte. */
        private fun List<MapPart>.preferring(nearest: MapPart): MapPart? = if (nearest in this) nearest else firstOrNull()
    }
}
