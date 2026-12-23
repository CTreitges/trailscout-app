package de.ctreitges.locuscraft.library

import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/** Reihenfolge der Tracks in jedem Ordner: Name (A–Z), Datum (neueste zuerst), Länge (längste zuerst). */
enum class TrackSort { NAME, DATE, LENGTH }

/**
 * Was die Bibliothek zeigt. [activity] null = alle Aktivitäten; mit Aktivität zeigt sie nur Tracks (Punkte haben
 * keine Aktivität). [onlyVisible] = nur, was gerade auf der Karte zu sehen ist (Objekt und Ordner sichtbar).
 * [text] sucht in Name und Beschreibung bzw. Notiz und im Ordnernamen.
 */
data class LibraryQuery(
    val sort: TrackSort = TrackSort.DATE,
    val activity: TrackActivity? = null,
    val onlyVisible: Boolean = false,
    val text: String = "",
) {
    /** Blendet etwas aus (Sortieren allein blendet nichts aus). */
    val isFiltered: Boolean get() = activity != null || onlyVisible || text.isNotBlank()

    /** „Alle zeigen“: Suche und Filter weg, Sortierung bleibt. */
    fun cleared(): LibraryQuery = LibraryQuery(sort = sort)
}

/** Sortieren, Filtern und Suchen in der Bibliothek, ohne Android (Unit-Tests). */
object LibraryView {
    private val collator: Collator = Collator.getInstance(Locale.GERMAN).apply { strength = Collator.SECONDARY }
    private val marks = Regex("\\p{Mn}+")

    /**
     * Gruppen nach [query]: je Ordner nur passende Tracks und Punkte, Tracks sortiert. Ordner bleiben in ihrer
     * Reihenfolge; blendet die Abfrage etwas aus, fallen Ordner ohne Treffer weg (sonst bleiben auch leere Ordner).
     * Länge kommt aus [summaries]; noch nicht berechnete Längen stehen beim Sortieren nach Länge hinten.
     */
    fun apply(groups: List<FolderGroup>, summaries: Map<Long, TrackSummary>, query: LibraryQuery): List<FolderGroup> {
        val needle = normalize(query.text.trim())
        val result = groups.map { g ->
            val folderHit = needle.isNotEmpty() && g.folder != null && normalize(g.folder.name).contains(needle)
            val tracks = g.tracks.filter { t ->
                (query.activity == null || t.activity == query.activity) &&
                    (!query.onlyVisible || Library.shownOnMap(t.visible, g.folder)) &&
                    (folderHit || matches(needle, t.name, t.description))
            }
            val points = if (query.activity != null) {
                emptyList()
            } else {
                g.points.filter { p ->
                    (!query.onlyVisible || Library.shownOnMap(p.visible, g.folder)) && (folderHit || matches(needle, p.name, p.note))
                }
            }
            g.copy(tracks = sortTracks(tracks, summaries, query.sort), points = sortPoints(points, query.sort))
        }
        if (!query.isFiltered) return result
        return result.filterNot { it.isEmpty }
    }

    fun sortTracks(tracks: List<TrackEntity>, summaries: Map<Long, TrackSummary>, sort: TrackSort): List<TrackEntity> {
        val newestFirst = compareByDescending<TrackEntity> { it.startedAtMillis }.thenByDescending { it.id }
        return when (sort) {
            TrackSort.DATE -> tracks.sortedWith(newestFirst)
            TrackSort.NAME -> tracks.sortedWith(Comparator<TrackEntity> { a, b -> collator.compare(a.name, b.name) }.then(newestFirst))
            TrackSort.LENGTH -> tracks.sortedWith(
                compareByDescending<TrackEntity> { summaries[it.id]?.lengthM ?: -1.0 }.then(newestFirst),
            )
        }
    }

    /** Punkte haben keine Länge: nach Datum neueste zuerst, sonst nach Name. */
    fun sortPoints(points: List<PointEntity>, sort: TrackSort): List<PointEntity> = when (sort) {
        TrackSort.DATE -> points.sortedWith(compareByDescending<PointEntity> { it.createdAtMillis }.thenByDescending { it.id })
        else -> points.sortedWith(Comparator<PointEntity> { a, b -> collator.compare(a.name, b.name) }.thenBy { it.id })
    }

    /** Leere Suche passt immer; sonst Teiltext in einem der Felder, Groß-/Kleinschreibung und Akzente egal. */
    private fun matches(needle: String, vararg fields: String): Boolean =
        needle.isEmpty() || fields.any { normalize(it).contains(needle) }

    /** „Höhe“ findet „hohe“ und „HÖHE“: klein schreiben, Akzente und Umlaut-Punkte weg (ß bleibt). */
    fun normalize(s: String): String = marks.replace(Normalizer.normalize(s.lowercase(Locale.GERMAN), Normalizer.Form.NFD), "")
}
