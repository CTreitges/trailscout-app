package de.ctreitges.locuscraft.backup

import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.library.TrackEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/** Aufbau der Sicherungs-ZIP: Namen, Pfade je Ordner, Eindeutigkeit, `info.txt`. */
class BackupLayoutTest {
    private fun track(id: Long, name: String, folderId: Long? = null) = TrackEntity(id = id, name = name, startedAtMillis = id, folderId = folderId)

    private fun point(id: Long, name: String, folderId: Long? = null) =
        PointEntity(id = id, name = name, lat = 50.0, lon = 7.0, symbol = "PIN", folderId = folderId, createdAtMillis = 1)

    @Test
    fun fileNameHasTimestampToTheSecond() {
        val name = BackupLayout.fileName(1_764_659_712_000, ZoneId.of("Europe/Berlin"))
        assertEquals("TrailScout-Sicherung-2025-12-02_081512.zip", name)
        assertEquals("$name.part", BackupLayout.partName(name))
    }

    @Test
    fun secondBackupInTheSameMinuteGetsAnotherName() {
        val zone = ZoneId.of("UTC")
        assertTrue(BackupLayout.fileName(1_000, zone) != BackupLayout.fileName(2_000, zone))
    }

    @Test
    fun everyTrackAndPointGetsAFileInItsFolder() {
        val folders = listOf(FolderEntity(id = 1, name = "Eifel Touren"), FolderEntity(id = 2, name = "Leer"))
        val tracks = listOf(track(10, "Runde", 1), track(11, "Lose"), track(12, "Verwaist", folderId = 99))
        val points = listOf(point(20, "Quelle", 1), point(21, "Bank"))
        val entries = BackupLayout.entries(folders, tracks, points)
        assertEquals(
            listOf(
                "gpx/Eifel_Touren/Punkte.gpx",
                "gpx/Eifel_Touren/Runde.gpx",
                "gpx/Ohne_Ordner/Punkte.gpx",
                "gpx/Ohne_Ordner/Lose.gpx",
                "gpx/Ohne_Ordner/Verwaist.gpx",
            ),
            entries.map { it.path },
        )
        assertEquals(3, entries.filterIsInstance<GpxEntry.Track>().size)
        assertEquals(2, entries.filterIsInstance<GpxEntry.Points>().sumOf { it.points.size })
        // Leerer Ordner „Leer“: keine Datei (steht im Datenbank-Abzug).
        assertTrue(entries.none { it.path.contains("Leer") })
    }

    @Test
    fun duplicateNamesBecomeUniqueIgnoringCase() {
        val folders = listOf(FolderEntity(id = 1, name = "Tour!"), FolderEntity(id = 2, name = "tour?"))
        val tracks = listOf(track(1, "Runde", 1), track(2, "runde", 1), track(3, "Runde", 1), track(4, "Punkte", 1), track(5, "x", 2))
        val entries = BackupLayout.entries(folders, tracks, listOf(point(9, "P", 1)))
        val paths = entries.map { it.path }
        assertEquals(
            listOf("gpx/Tour/Punkte.gpx", "gpx/Tour/Runde.gpx", "gpx/Tour/runde_2.gpx", "gpx/Tour/Runde_3.gpx", "gpx/Tour/Punkte_2.gpx", "gpx/tour_2/x.gpx"),
            paths,
        )
        assertEquals(paths.size, paths.map { it.lowercase() }.toSet().size)
    }

    @Test
    fun namesAreSafeAndTransliterated() {
        val folders = listOf(FolderEntity(id = 1, name = "../Höhen/Wege"))
        val tracks = listOf(track(1, "Über den Grat", 1), track(2, "///", 1))
        val paths = BackupLayout.entries(folders, tracks, emptyList()).map { it.path }
        assertEquals(listOf("gpx/Hoehen_Wege/Ueber_den_Grat.gpx", "gpx/Hoehen_Wege/Track.gpx"), paths)
        assertTrue(paths.all { p -> p.split('/').none { it == ".." || it.isEmpty() } })
    }

    @Test
    fun emptyLibraryHasNoGpxFiles() {
        assertEquals(emptyList<GpxEntry>(), BackupLayout.entries(emptyList(), emptyList(), emptyList()))
    }

    @Test
    fun infoListsCountsAndVersions() {
        val info = BackupLayout.info(0, "0.1.0", 4, BackupLayout.Counts(tracks = 11, trackPoints = 100_000, points = 4012, folders = 6))
        val map = info.lines().filter { it.isNotEmpty() }.associate { it.substringBefore('=') to it.substringAfter('=') }
        assertEquals("trailscout-backup-1", map["format"])
        assertEquals("1970-01-01T00:00:00Z", map["created"])
        assertEquals("4", map["db_schema"])
        assertEquals("11", map["tracks"])
        assertEquals("100000", map["track_points"])
        assertEquals("4012", map["points"])
        assertEquals("6", map["folders"])
    }
}
