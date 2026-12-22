package de.ctreitges.locuscraft.ui

import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.ctreitges.locuscraft.coordinates.CoordinateGuard
import de.ctreitges.locuscraft.offline.IndexedPlaces
import de.ctreitges.locuscraft.offline.PlaceKind
import de.ctreitges.locuscraft.offline.PlaceSearch
import de.ctreitges.locuscraft.search.Place
import de.ctreitges.locuscraft.search.SearchQuery
import de.ctreitges.locuscraft.search.SearchResult
import de.ctreitges.locuscraft.track.GeoPoint
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

/**
 * Was der Suchbildschirm unter dem Feld zeigt. Erster Schritt, nur auf dem Handy: [READING] (liest die Karte),
 * [NO_MAP], [NO_PLACES] (Karte ohne lesbare Orte), [MAP_EMPTY], [MAP_HITS]. [WITHHELD]: Der Text sieht nach einer
 * Position aus und geht darum nicht ins Internet. Zweiter Schritt, im Internet: ab [LOADING].
 */
enum class SearchStatus {
    IDLE, TOO_SHORT,
    READING, NO_MAP, NO_PLACES, MAP_EMPTY, MAP_HITS, WITHHELD,
    LOADING, NO_CONNECTION, SLOW, FAILED, EMPTY, HITS,
}

/**
 * Orte der Offline-Karte für den ersten Schritt der Suche. [load] ist `PlaceIndex.load`, [here] der eigene Standort: Er
 * ordnet nur die Treffer aus der Karte und geht nie an die Internet-Suche (R9). [kindName] = „Stadt“, „Dorf“ …
 */
class MapPlaces(
    val maps: () -> List<File>,
    val load: (List<File>, (Int) -> Unit) -> IndexedPlaces,
    val kindName: (PlaceKind) -> String,
    val here: () -> GeoPoint?,
)

/**
 * Ortssuche: Bildschirm offen, Eingabe, Stand und Trefferliste. „Suchen“ bzw. Enter fragt nur die Karte auf dem Handy
 * ([submit]); erst „Im Internet suchen“ ([submitOnline]) schickt etwas ab, ab [SearchQuery.MIN_CHARS] Zeichen, nie beim
 * Tippen; dieselbe Suche gleich noch einmal schickt nichts (Bedrohungsmodell R16). Treffer, Meldung und dieser Knopf
 * gelten nur für den Text, für den die Karte gefragt wurde: Neuer Text fängt von vorn an ([edit]).
 *
 * [search] bekommt nur den Suchtext, nie einen Standort (R9). Eine eindeutige Koordinate im Feld zeigt [coordinate] ohne
 * Suche. Unabhängig davon prüft [submitOnline] den Text direkt vor dem Absenden mit [CoordinateGuard]: Was nach einer
 * Position aussieht, auch in unbekannter Schreibweise oder mit Text darum herum, bleibt auf dem Handy.
 *
 * [online] sagt, ob das Gerät gerade geprüftes Internet hat; gefragt wird bei jedem Netzfehler neu. Nur ohne Netz heißt
 * es „Keine Internetverbindung“, sonst liegt es am Suchdienst (zu langsam oder nicht erreichbar, TS-INTERNET).
 * Standard ohne Netzstatus: jeder Netzfehler gilt als „kein Netz“ (wie vor TS-INTERNET).
 */
class SearchController(
    private val scope: CoroutineScope,
    private val search: (String) -> SearchResult,
    private val online: () -> Boolean = { false },
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val places: MapPlaces,
) {
    var open by mutableStateOf(false)
        private set
    var input by mutableStateOf("")
        private set
    var status by mutableStateOf(SearchStatus.IDLE)
        private set
    var hits by mutableStateOf<List<Place>>(emptyList())
        private set

    /** Koordinate im Suchfeld, sonst null. */
    var coordinate by mutableStateOf<GeoPoint?>(null)
        private set

    /** Aufbau der Ortsliste in Prozent; null, wenn sie schon da ist. */
    var progress by mutableStateOf<Int?>(null)
        private set

    /** Mindestlänge zu [SearchStatus.TOO_SHORT]: Die Karte braucht weniger Zeichen als das Internet. */
    var minChars by mutableIntStateOf(PlaceSearch.MIN_CHARS)
        private set

    /** Ein Teil der Karten ließ sich nicht lesen: Treffer aus der Karte können fehlen. */
    var mapIncomplete by mutableStateOf(false)
        private set

    /** Der Text im Feld sieht nach einer Position aus: „Im Internet suchen“ gibt es dafür nicht. */
    var withheld by mutableStateOf(false)
        private set

    /** „Im Internet suchen“ anbieten: sobald die Karte gefragt wurde und die Internet-Suche nicht schon läuft oder fertig ist. */
    val offersOnline: Boolean get() = !withheld && status in ONLINE_NEXT

    /** Text, für den die Karte gefragt wurde; zu ihm gehören [status] und [hits]. null: noch nicht gefragt. */
    private var asked: String? = null
    private var job: Job? = null

    /** Ortsliste im Speicher, solange dieselben Karten da sind. */
    @Volatile
    private var loaded: Loaded? = null

    private class Loaded(val key: List<Triple<String, Long, Long>>, val search: PlaceSearch?, val incomplete: Boolean)

    fun openSearch() {
        open = true
    }

    /** Schließen (auch nach Wahl eines Treffers) bricht eine laufende Suche ab und trennt die Verbindung; Eingabe und Treffer bleiben. */
    fun close() {
        open = false
        job?.cancel()
        if (status in RUNNING) reset()
    }

    /** Neuer Text: Die laufende Suche endet, Treffer und Meldung zum alten Text verschwinden. Leerzeichen zählen nicht. */
    fun edit(text: String) {
        input = text
        look()
        if (spaced(text) != asked) reset()
    }

    private fun look() {
        coordinate = CoordinateGuard.read(input)
        withheld = CoordinateGuard.mayHoldPosition(input)
    }

    private fun reset() {
        begin(SearchStatus.IDLE)
        asked = null
    }

    /** Erster Schritt: in den Orten der Karte suchen, ohne Internet. */
    fun submit() {
        if (coordinate != null) return
        val text = input
        if (PlaceSearch.normalize(text).count { it != ' ' } < PlaceSearch.MIN_CHARS) return tooShort(PlaceSearch.MIN_CHARS)
        begin(SearchStatus.READING)
        asked = spaced(text)
        val maps = places.maps()
        if (maps.isEmpty()) {
            status = nothingOnTheMap(SearchStatus.NO_MAP)
            return
        }
        val here = places.here()
        job = scope.launch {
            val (list, found) = runInterruptible(io) {
                val list = loadPlaces(maps)
                list to list.search?.search(text, here).orEmpty()
            }
            hits = found.map { Place(it.place.name, places.kindName(it.place.kind), it.place.point, ZOOM.getValue(it.place.kind)) }
            mapIncomplete = list.incomplete
            status = when {
                list.search == null -> nothingOnTheMap(SearchStatus.NO_PLACES)
                hits.isEmpty() -> nothingOnTheMap(SearchStatus.MAP_EMPTY)
                else -> SearchStatus.MAP_HITS
            }
        }
    }

    /** Diese Meldungen verweisen aufs Internet; für eine Position gilt das nicht. */
    private fun nothingOnTheMap(status: SearchStatus) = if (withheld) SearchStatus.WITHHELD else status

    private fun loadPlaces(maps: List<File>): Loaded {
        val key = maps.map { Triple(it.path, it.length(), it.lastModified()) }
        loaded?.takeIf { it.key == key }?.let { return it }
        val index = places.load(maps) { progress = it }
        val search = if (index.places.isEmpty()) null else PlaceSearch(index.places)
        return Loaded(key, search, index.unreadable.isNotEmpty() || index.withoutPlaces.isNotEmpty())
            .also { if (!it.incomplete) loaded = it } // eine unlesbare Karte beim nächsten Mal neu versuchen
    }

    /**
     * Zweiter Schritt: Photon im Internet fragen, nur mit dem Text, für den schon die Karte gefragt wurde. Die Sperre für
     * Positionen (R9) prüft hier selbst, statt sich auf [offersOnline] oder [withheld] zu verlassen.
     */
    fun submitOnline() {
        if (asked == null || spaced(input) != asked || status !in ONLINE_NEXT) return
        val query = SearchQuery.normalize(input) ?: return tooShort(SearchQuery.MIN_CHARS)
        if (CoordinateGuard.mayHoldPosition(input) || CoordinateGuard.mayHoldPosition(query)) {
            begin(SearchStatus.WITHHELD)
            return
        }
        begin(SearchStatus.LOADING)
        job = scope.launch { show(runInterruptible(io) { search(query) }) }
    }

    private fun tooShort(min: Int) {
        reset()
        minChars = min
        status = SearchStatus.TOO_SHORT
    }

    /** Neue Suche: die vorige endet, alte Treffer gehören nicht zum neuen Text (/code-review PR #24). */
    private fun begin(next: SearchStatus) {
        job?.cancel()
        hits = emptyList()
        progress = null
        mapIncomplete = false
        status = next
    }

    private fun show(result: SearchResult) {
        status = when (result) {
            is SearchResult.Hits -> {
                hits = result.places
                if (result.places.isEmpty()) SearchStatus.EMPTY else SearchStatus.HITS
            }
            SearchResult.TooShort -> SearchStatus.TOO_SHORT
            is SearchResult.NoConnection, is SearchResult.Timeout -> when {
                !online() -> SearchStatus.NO_CONNECTION
                result is SearchResult.Timeout -> SearchStatus.SLOW
                else -> SearchStatus.FAILED
            }
            is SearchResult.ServerError, is SearchResult.BadResponse -> SearchStatus.FAILED
        }
        if (status != SearchStatus.HITS) hits = emptyList()
    }

    /** Offen, Eingabe und Treffer überstehen Drehen und Prozessende; eine laufende Suche nicht. */
    fun saveState(out: Bundle) {
        out.putBoolean(KEY_OPEN, open)
        out.putString(KEY_INPUT, input)
        out.putString(KEY_STATUS, (if (status in RUNNING || status == SearchStatus.TOO_SHORT) SearchStatus.IDLE else status).name)
        out.putBoolean(KEY_INCOMPLETE, mapIncomplete)
        out.putStringArray(KEY_NAMES, hits.map { it.name }.toTypedArray())
        out.putStringArray(KEY_AREAS, hits.map { it.area }.toTypedArray())
        out.putDoubleArray(KEY_POINTS, hits.flatMap { listOf(it.point.lat, it.point.lon, it.zoom) }.toDoubleArray())
    }

    fun restoreState(saved: Bundle?) {
        if (saved == null) return
        open = saved.getBoolean(KEY_OPEN)
        input = saved.getString(KEY_INPUT).orEmpty()
        look()
        mapIncomplete = saved.getBoolean(KEY_INCOMPLETE)
        val names = saved.getStringArray(KEY_NAMES).orEmpty()
        val areas = saved.getStringArray(KEY_AREAS).orEmpty()
        val points = saved.getDoubleArray(KEY_POINTS) ?: DoubleArray(0)
        hits = if (areas.size == names.size && points.size == 3 * names.size) {
            names.indices.map { Place(names[it], areas[it], GeoPoint(points[3 * it], points[3 * it + 1]), points[3 * it + 2]) }
        } else {
            emptyList()
        }
        status = SearchStatus.entries.firstOrNull { it.name == saved.getString(KEY_STATUS) } ?: SearchStatus.IDLE
        if (status in WITH_HITS && hits.isEmpty()) status = SearchStatus.IDLE
        asked = if (status == SearchStatus.IDLE) null else spaced(input)
    }

    private companion object {
        val SHOWN = setOf(SearchStatus.HITS, SearchStatus.EMPTY)
        val WITH_HITS = setOf(SearchStatus.HITS, SearchStatus.MAP_HITS)
        val RUNNING = setOf(SearchStatus.READING, SearchStatus.LOADING)
        val ONLINE_NEXT = SearchStatus.entries - SHOWN - setOf(
            SearchStatus.IDLE, SearchStatus.TOO_SHORT, SearchStatus.WITHHELD, SearchStatus.LOADING,
        )

        /** Kartenzoom je Ortsart: eine Stadt weit, ein Weiler nah. */
        val ZOOM = mapOf(
            PlaceKind.CITY to 12.0, PlaceKind.TOWN to 13.0, PlaceKind.VILLAGE to 14.0,
            PlaceKind.SUBURB to 14.0, PlaceKind.QUARTER to 15.0, PlaceKind.HAMLET to 15.0,
        )

        fun spaced(text: String) = text.trim().replace(Regex("\\s+"), " ")

        const val KEY_INCOMPLETE = "search.incomplete"
        const val KEY_OPEN = "search.open"
        const val KEY_INPUT = "search.input"
        const val KEY_STATUS = "search.status"
        const val KEY_NAMES = "search.names"
        const val KEY_AREAS = "search.areas"
        const val KEY_POINTS = "search.points"
    }
}
