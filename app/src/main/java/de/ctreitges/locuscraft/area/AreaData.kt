package de.ctreitges.locuscraft.area

import java.io.File

/** Was in einem Rutsch geladen wird, in dieser Reihenfolge: Höhendaten, Offline-Routen, Karte. */
data class LoadPlan(val elevation: List<String>, val routing: List<String>, val map: MapPart?) {
    val isEmpty: Boolean get() = elevation.isEmpty() && routing.isEmpty() && map == null

    /** Was durch das Netz geht, für „Alles laden · etwa 200 MB“. */
    val size: LoadSize get() = AreaSizes.elevation(elevation) + AreaSizes.routing(routing) + LoadSize(map?.zipBytes ?: 0)

    /**
     * Freier Platz, den das Laden braucht, im ungünstigsten Fall und mit Reserve. ZIP und entpackte Karte liegen eine Weile
     * nebeneinander. Für die Anzeige aufrunden, sonst reicht der genannte Platz knapp nicht.
     */
    val spaceBytes: Long
        get() = AreaSizes.elevationOnPhone(elevation) + AreaSizes.routing(routing).maxBytes + (map?.run { zipBytes + mapBytes } ?: 0) + RESERVE_BYTES

    companion object {
        private const val RESERVE_BYTES = 200_000_000L
    }
}

/** Der Satz unter den drei Zeilen, wenn „Alles laden“ nichts mehr zu tun hat (`docs/design/data-and-guides.md` A.5). */
enum class ClosingSentence {
    /** „Für diese Gegend ist alles da.“ */
    ALL_HERE,

    /** „Mehr gibt es für diese Gegend nicht.“ */
    NOTHING_MORE,

    /** Die Karte ist kaputt; nur solange die App Karten nicht selbst lädt. */
    MAP_BROKEN,

    /** „Die Karte zeigt nur einen Teil dieser Gegend. Fehlt dir etwas, tippe bei „Karte“ auf …“ */
    MAP_PARTIAL,

    /** „Die Karte zeigt nur einen Teil dieser Gegend.“ */
    MAP_PARTIAL_ONLY,

    /** „Die Karte fehlt noch.“; nur solange die App Karten nicht selbst lädt. */
    MAP_MISSING,

    /** „Die Karte fehlt noch. Für den deutschen Teil tippe bei „Karte“ auf …“ */
    MAP_GERMAN_EDGE,

    /** „Die Karte fehlt noch. Tippe bei „Karte“ auf „Karte im Browser holen“.“ */
    MAP_ABROAD,
}

/**
 * Schlusssatz als Wert. Bei den Sätzen zur Karte steht davor, was da ist: „Routen und Höhen sind da.“ oder nur eins davon;
 * ist beides false, steht nur [sentence] da.
 */
data class Closing(val sentence: ClosingSentence, val routingIsHere: Boolean = false, val elevationIsHere: Boolean = false)

/** Die drei Zeilen des Blatts „Daten für diese Gegend“ und was daraus folgt. */
data class AreaData(val map: MapRow, val routing: TileRow, val elevation: TileRow) {
    /**
     * „Alles laden“ holt nur, was fehlt oder kaputt ist, nie etwas Altes. [canLoadMaps] = die App lädt Karten selbst
     * (bis MAP-DOWNLOAD false); die Karte gehört nur dazu, wenn hier gar keine zu sehen ist.
     */
    fun loadAll(canLoadMaps: Boolean): LoadPlan = LoadPlan(
        elevation = elevation.missing(),
        routing = routing.missing(),
        map = map.part.takeIf { canLoadMaps && (map.case == MapCase.MISSING || map.case == MapCase.BROKEN) },
    )

    /** Der Satz statt des Knopfs „Alles laden“; null, solange noch etwas zu laden ist. */
    fun closing(canLoadMaps: Boolean): Closing? {
        if (!loadAll(canLoadMaps).isEmpty) return null
        val sentence = when (map.case) {
            MapCase.SHOWN, MapCase.NOT_CHOSEN ->
                return Closing(if (routing.state.isHere && elevation.state.isHere) ClosingSentence.ALL_HERE else ClosingSentence.NOTHING_MORE)
            MapCase.NOTHING_HERE -> return Closing(ClosingSentence.NOTHING_MORE)
            MapCase.BROKEN -> ClosingSentence.MAP_BROKEN
            MapCase.PARTIAL -> ClosingSentence.MAP_PARTIAL
            MapCase.PARTIAL_ONLY -> ClosingSentence.MAP_PARTIAL_ONLY
            MapCase.MISSING -> ClosingSentence.MAP_MISSING
            MapCase.GERMAN_EDGE -> ClosingSentence.MAP_GERMAN_EDGE
            MapCase.ABROAD -> ClosingSentence.MAP_ABROAD
        }
        return Closing(sentence, routing.state.isHere, elevation.state.isHere)
    }

    private fun TileRow.missing() = if (state == DataState.OLD) emptyList() else toLoad

    companion object {
        /**
         * Stand der Gegend; null, wenn sie zu groß ist ([AreaRegion.isTooLarge]). [broken] = [BrokenRouteNotes.broken],
         * [unavailable] = Gebiete beider Arten, die der Server nicht hat. Liest Dateien, nicht auf dem Haupt-Thread aufrufen.
         */
        fun read(
            region: AreaRegion, maps: PhoneMaps, routingDir: File, elevationDir: File,
            broken: Set<String>, unavailable: Set<String>, nowMs: Long,
        ): AreaData? = if (region.isTooLarge) null else AreaData(
            map = MapRow.of(region, maps, nowMs),
            routing = TileRow.routing(region, routingDir, broken, unavailable, nowMs),
            elevation = TileRow.elevation(region, elevationDir, unavailable),
        )
    }
}
