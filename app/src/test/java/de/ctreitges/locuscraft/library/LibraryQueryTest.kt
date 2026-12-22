package de.ctreitges.locuscraft.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sortieren, Filtern und Suchen der Bibliothek (M3a Teil 2) ohne Android. */
class LibraryQueryTest {
    private val eifel = FolderEntity(id = 1, name = "Eifel")
    private val mosel = FolderEntity(id = 2, name = "Mosel", visible = false)
    private val leer = FolderEntity(id = 3, name = "Leer")

    private fun track(id: Long, name: String, folderId: Long?, start: Long, activity: TrackActivity = TrackActivity.WALK, visible: Boolean = true, description: String = "") =
        TrackEntity(id = id, name = name, startedAtMillis = start, folderId = folderId, activity = activity, visible = visible, description = description)

    private fun point(id: Long, name: String, folderId: Long?, created: Long = 0, visible: Boolean = true, note: String = "") =
        PointEntity(id = id, name = name, lat = 0.0, lon = 0.0, symbol = "PIN", folderId = folderId, visible = visible, createdAtMillis = created, note = note)

    private val tracks = listOf(
        track(10, "Zollweg", 1, start = 300),
        track(11, "ahrsteig", 1, start = 100, activity = TrackActivity.BIKE),
        track(12, "Höhenweg", 1, start = 200, visible = false, description = "Aussicht am Kreuz"),
        track(13, "Moselrunde", 2, start = 400, activity = TrackActivity.BIKE),
        track(14, "Lose", null, start = 50),
    )
    private val points = listOf(
        point(20, "Quelle", 1, created = 5, note = "kaltes Wasser"),
        point(21, "Bank", 1, created = 9, visible = false),
        point(22, "Parkplatz", 2, created = 1),
    )
    private val groups = Library.groups(listOf(eifel, mosel, leer), tracks, points)
    private val lengths = mapOf(
        10L to TrackSummary(lengthM = 1_000.0, durationMillis = 0),
        11L to TrackSummary(lengthM = 9_000.0, durationMillis = 0),
        13L to TrackSummary(lengthM = 5_000.0, durationMillis = 0),
        14L to TrackSummary(lengthM = 2_000.0, durationMillis = 0),
        // 12 noch nicht berechnet
    )

    private fun ids(result: List<FolderGroup>) = result.associate { (it.folder?.name ?: "-") to it.tracks.map { t -> t.id } }

    @Test
    fun defaultSortIsNewestFirstAndKeepsEmptyFolders() {
        val result = LibraryView.apply(groups, lengths, LibraryQuery())
        assertEquals(mapOf("Eifel" to listOf(10L, 12L, 11L), "Mosel" to listOf(13L), "Leer" to emptyList(), "-" to listOf(14L)), ids(result))
        // Punkte nach Datum: neueste zuerst
        assertEquals(listOf(21L, 20L), result[0].points.map { it.id })
    }

    @Test
    fun sortByNameIgnoresCaseAndTreatsUmlautLikeBaseLetter() {
        val result = LibraryView.apply(groups, lengths, LibraryQuery(sort = TrackSort.NAME))
        // „ahrsteig“ klein geschrieben trotzdem vorn, „Höhenweg“ zwischen A und Z
        assertEquals(listOf(11L, 12L, 10L), result[0].tracks.map { it.id })
        assertEquals(listOf("Bank", "Quelle"), result[0].points.map { it.name })
    }

    @Test
    fun sortByLengthLongestFirstUnknownLast() {
        val result = LibraryView.apply(groups, lengths, LibraryQuery(sort = TrackSort.LENGTH))
        assertEquals(listOf(11L, 10L, 12L), result[0].tracks.map { it.id })
    }

    @Test
    fun activityFilterShowsOnlyThoseTracksAndNoPoints() {
        val result = LibraryView.apply(groups, lengths, LibraryQuery(activity = TrackActivity.BIKE))
        assertEquals(mapOf("Eifel" to listOf(11L), "Mosel" to listOf(13L)), ids(result))
        assertTrue(result.all { it.points.isEmpty() })
    }

    @Test
    fun onlyVisibleUsesTheMapRule() {
        val result = LibraryView.apply(groups, lengths, LibraryQuery(onlyVisible = true))
        // Höhenweg ausgeblendet, Mosel-Ordner ausgeblendet (samt Inhalt), Bank ausgeblendet
        assertEquals(mapOf("Eifel" to listOf(10L, 11L), "-" to listOf(14L)), ids(result))
        assertEquals(listOf(20L), result[0].points.map { it.id })
    }

    @Test
    fun searchFindsNameDescriptionNoteAndFolderIgnoringCaseAndUmlauts() {
        fun search(text: String) = LibraryView.apply(groups, lengths, LibraryQuery(text = text))
        assertEquals(mapOf("Eifel" to listOf(12L)), ids(search("hohen")))
        assertEquals(mapOf("Eifel" to listOf(12L)), ids(search("  KREUZ ")))
        assertEquals(listOf(20L), search("wasser").single().points.map { it.id })
        // Ordnername passt → ganzer Ordner
        val mosel = search("mosel")
        assertEquals(mapOf("Mosel" to listOf(13L)), ids(mosel))
        assertEquals(listOf(22L), mosel.single().points.map { it.id })
    }

    @Test
    fun noHitsGivesEmptyListAndClearedKeepsSort() {
        val q = LibraryQuery(sort = TrackSort.LENGTH, activity = TrackActivity.WALK, onlyVisible = true, text = "gibtsnicht")
        assertEquals(emptyList<FolderGroup>(), LibraryView.apply(groups, lengths, q))
        assertTrue(q.isFiltered)
        assertEquals(LibraryQuery(sort = TrackSort.LENGTH), q.cleared())
        assertFalse(q.cleared().isFiltered)
        assertFalse(LibraryQuery(sort = TrackSort.NAME).isFiltered)
    }

    @Test
    fun filteringNeverChangesTheEntities() {
        val result = LibraryView.apply(groups, lengths, LibraryQuery(sort = TrackSort.NAME, text = "e"))
        val all = tracks.associateBy { it.id }
        result.flatMap { it.tracks }.forEach { assertEquals(all.getValue(it.id), it) }
    }

    @Test
    fun normalizeLowersAndDropsAccents() {
        assertEquals("hohe strasse", LibraryView.normalize("HÖHE Strasse"))
        assertEquals("cafe", LibraryView.normalize("Café"))
    }
}
