package de.ctreitges.locuscraft.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.io.GeoFileReader
import de.ctreitges.locuscraft.io.GeoRead
import de.ctreitges.locuscraft.library.AppDatabase
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.LibraryDao
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.library.TrackState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.time.ZoneId
import java.util.zip.ZipInputStream
import kotlin.time.Duration.Companion.minutes

/**
 * Sicherung mit echter Room-Datenbank: Abzug und GPX enthalten alles Gespeicherte, Prüfsummen stimmen, die Datenbank
 * bleibt unverändert, im Arbeitsordner bleibt nur die fertige ZIP. Mengentest mit dem Container-Bestand.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class BackupMakerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "backup-test.db"
    private lateinit var db: AppDatabase
    private lateinit var lib: LibraryDao
    private val work = File(context.cacheDir, "backup-test")

    @Before
    fun open() {
        context.deleteDatabase(name)
        db = AppDatabase.build(context, name)
        lib = db.libraryDao()
    }

    @After
    fun close() {
        db.close()
        context.deleteDatabase(name)
        work.deleteRecursively()
    }

    private fun maker() = BackupMaker(db, work, "test")

    private fun line(trackId: Long, n: Int, segmentEvery: Int = Int.MAX_VALUE) = List(n) {
        TrackPointEntity(trackId = trackId, lat = 50.0 + it * 1e-4, lon = 7.0, timeMillis = 1_000L * (it + 1), altitudeM = 400.0 + it % 7, segment = it / segmentEvery)
    }

    /** Ordner „Eifel“ (ausgeblendet), drei gespeicherte Tracks (einer mit verwaister Ordner-Id), laufende Aufzeichnung. */
    private suspend fun fill() {
        val eifel = lib.insertFolder(FolderEntity(name = "Eifel", visible = false))
        val a = lib.insertTrack(TrackEntity(name = "Runde", startedAtMillis = 1, folderId = eifel, description = "<&>"))
        lib.insertTrackPoints(line(a, 5, segmentEvery = 3))
        val b = lib.insertTrack(TrackEntity(name = "Runde", startedAtMillis = 2))
        lib.insertTrackPoints(line(b, 4))
        val c = lib.insertTrack(TrackEntity(name = "Verwaist", startedAtMillis = 3, folderId = 99))
        lib.insertTrackPoints(line(c, 2))
        val rec = lib.insertTrack(TrackEntity(name = "Läuft", startedAtMillis = 4, state = TrackState.RECORDING))
        lib.insertTrackPoints(line(rec, 6))
        lib.insertPoint(PointEntity(name = "Quelle", lat = 50.0, lon = 7.0, symbol = "WATER", folderId = eifel, createdAtMillis = 1))
        lib.insertPoint(PointEntity(name = "Hütte", lat = 50.1, lon = 7.1, symbol = "HUT", folderId = eifel, createdAtMillis = 1))
        lib.insertPoint(PointEntity(name = "Bank", lat = 50.2, lon = 7.2, symbol = "PIN", createdAtMillis = 1))
    }

    private fun unzip(file: File): Map<String, ByteArray> {
        val result = linkedMapOf<String, ByteArray>()
        ZipInputStream(file.inputStream()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                result[e.name] = z.readBytes()
            }
        }
        return result
    }

    /** Zählt Zeilen im Datenbank-Abzug (eigene Datei, nur lesend geöffnet). */
    private fun dumpCounts(bytes: ByteArray): Map<String, Long> {
        val file = File(context.cacheDir, "dump-check.db").apply { writeBytes(bytes) }
        val dump = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
        try {
            fun count(sql: String) = dump.rawQuery(sql, null).use { it.moveToFirst(); it.getLong(0) }
            return mapOf(
                "tracks" to count("SELECT COUNT(*) FROM track"),
                "saved" to count("SELECT COUNT(*) FROM track WHERE state = 'SAVED'"),
                "track_points" to count("SELECT COUNT(*) FROM track_point"),
                "points" to count("SELECT COUNT(*) FROM point"),
                "folders" to count("SELECT COUNT(*) FROM folder"),
                "user_version" to count("PRAGMA user_version"),
            )
        } finally {
            dump.close()
            file.delete()
        }
    }

    private data class GpxCounts(val tracks: Int, val trackPoints: Int, val waypoints: Int)

    private fun gpxCounts(content: Map<String, ByteArray>): GpxCounts {
        var tracks = 0
        var trackPoints = 0
        var waypoints = 0
        for ((path, bytes) in content) {
            if (!path.endsWith(".gpx")) continue
            val doc = (GeoFileReader.read { ByteArrayInputStream(bytes) } as GeoRead.Ok).document
            tracks += doc.tracks.size
            trackPoints += doc.tracks.sumOf { it.pointCount }
            waypoints += doc.waypoints.size
        }
        return GpxCounts(tracks, trackPoints, waypoints)
    }

    @Test
    fun backupHoldsDumpGpxAndValidSums() = runTest {
        fill()
        val built = maker().build(1_000, ZoneId.of("UTC"))
        assertEquals(BackupLayout.Counts(tracks = 3, trackPoints = 11, points = 3, folders = 1), built.counts)
        assertTrue(BackupCheck.verify(built.file.inputStream()).ok)

        val content = unzip(built.file)
        assertEquals(
            listOf(
                "locuscraft.db",
                "gpx/Eifel/Punkte.gpx",
                "gpx/Eifel/Runde.gpx",
                "gpx/Ohne_Ordner/Punkte.gpx",
                // Reihenfolge der Bibliothek: neuester Track zuerst; der Track mit verwaister Ordner-Id gilt als ohne Ordner.
                "gpx/Ohne_Ordner/Verwaist.gpx",
                "gpx/Ohne_Ordner/Runde.gpx",
                "info.txt",
                "SHA256SUMS",
            ),
            content.keys.toList(),
        )
        // Abzug = ganze Datenbank, auch die laufende Aufzeichnung; Schema-Version passt zu SCHEMA_VERSION.
        val dump = dumpCounts(content.getValue("locuscraft.db"))
        assertEquals(mapOf("tracks" to 4L, "saved" to 3L, "track_points" to 17L, "points" to 3L, "folders" to 1L, "user_version" to BackupMaker.SCHEMA_VERSION.toLong()), dump)
        // GPX = alle gespeicherten Tracks und alle Punkte; Abschnitte bleiben getrennt.
        assertEquals(GpxCounts(tracks = 3, trackPoints = 11, waypoints = 3), gpxCounts(content))
        val eifel = content.getValue("gpx/Eifel/Runde.gpx").toString(Charsets.UTF_8)
        assertEquals(2, Regex("<trkseg>").findAll(eifel).count())
        assertTrue(eifel.contains("<desc>&lt;&amp;&gt;</desc>"))
        assertTrue(content.getValue("info.txt").toString(Charsets.UTF_8).contains("tracks=3\n"))
    }

    private data class Snapshot(val folders: Any, val tracks: Any, val trackPoints: Any, val points: Any, val active: Any?)

    private suspend fun snapshot(): Snapshot {
        val tracks = lib.observeSavedTracks().first()
        val active = db.trackDao().activeTrack()
        return Snapshot(
            lib.observeFolders().first(),
            tracks,
            (tracks.map { it.id } + listOfNotNull(active?.id)).associateWith { lib.trackPoints(it) },
            lib.observePoints().first(),
            active,
        )
    }

    @Test
    fun databaseStaysUnchanged() = runTest {
        fill()
        val before = snapshot()
        maker().build(1_000, ZoneId.of("UTC"))
        assertEquals(before, snapshot())
    }

    @Test
    fun workDirHoldsOnlyTheFinishedZip() = runTest {
        fill()
        work.mkdirs()
        File(work, "TrailScout-Sicherung-alt.zip").writeText("Rest einer abgebrochenen Sicherung")
        val built = maker().build(1_000, ZoneId.of("UTC"))
        assertEquals(listOf(built.file.name), work.list()!!.toList())
    }

    /** Review PR #25: zwischen Abzug und GPX gespeichert → einmal neu bauen, Abzug und GPX passen dann zusammen. */
    @Test
    fun changeBetweenDumpAndGpxIsBuiltAgain() = runTest {
        fill()
        var calls = 0
        val maker = BackupMaker(db, work, "test", afterDump = {
            if (calls++ == 0) {
                val id = lib.insertTrack(TrackEntity(name = "Gerade gespeichert", startedAtMillis = 9))
                lib.insertTrackPoints(line(id, 3))
            }
        })
        val built = maker.build(1_000, ZoneId.of("UTC"))
        assertEquals(2, calls)
        assertEquals(BackupLayout.Counts(tracks = 4, trackPoints = 14, points = 3, folders = 1), built.counts)
        val content = unzip(built.file)
        assertEquals(4L, dumpCounts(content.getValue("locuscraft.db"))["saved"])
        assertEquals(GpxCounts(tracks = 4, trackPoints = 14, waypoints = 3), gpxCounts(content))
    }

    @Test
    fun keepsChangingFailsAndLeavesNothing() = runTest {
        fill()
        val maker = BackupMaker(db, work, "test", afterDump = { lib.insertPoint(PointEntity(name = "neu", lat = 1.0, lon = 1.0, symbol = "PIN", createdAtMillis = 1)) })
        try {
            maker.build(1_000, ZoneId.of("UTC"))
            fail("Fehler erwartet")
        } catch (e: BackupMaker.ChangedDuringBackup) {
            // erwartet
        }
        assertEquals(emptyList<String>(), work.list()!!.toList())
    }

    @Test
    fun emptyLibraryGivesDumpInfoAndSums() = runTest {
        val built = maker().build(1_000, ZoneId.of("UTC"))
        assertEquals(BackupLayout.Counts(0, 0, 0, 0), built.counts)
        assertEquals(listOf("locuscraft.db", "info.txt", "SHA256SUMS"), unzip(built.file).keys.toList())
        assertTrue(BackupCheck.verify(built.file.inputStream()).ok)
    }

    /** Bestand wie im Container: 11 Tracks (≈ 100 000 Trackpunkte), 4012 Punkte, 6 Ordner; Ziel ≤ 30 s. */
    @Test
    fun containerSizedLibrary() = runTest(timeout = 5.minutes) {
        val folders = List(6) { lib.insertFolder(FolderEntity(name = "Ordner $it")) }
        repeat(11) { i ->
            val id = lib.insertTrack(TrackEntity(name = "Tour $i", startedAtMillis = i.toLong(), folderId = folders[i % 6]))
            lib.insertTrackPoints(line(id, 9_091))
        }
        lib.insertPoints(List(4012) { PointEntity(name = "P $it", lat = 50.0, lon = 7.0, symbol = "PIN", folderId = folders[it % 6], createdAtMillis = 1) })
        val t0 = System.nanoTime()
        var lastProgress = 0 to 0
        val built = maker().build(1_000, ZoneId.of("UTC")) { done, total -> lastProgress = done to total }
        val ms = (System.nanoTime() - t0) / 1_000_000
        val content = unzip(built.file)
        assertEquals(GpxCounts(tracks = 11, trackPoints = 100_001, waypoints = 4012), gpxCounts(content))
        assertEquals(17 to 17, lastProgress) // 11 Tracks + 6 Punkte-Dateien
        println("MENGENTEST Sicherung: 11 Tracks, 100001 Trackpunkte, 4012 Punkte, ${built.file.length() / 1024} KB ZIP in $ms ms")
        assertTrue("Sicherung dauerte $ms ms", ms < 30_000)
    }

    /**
     * Foto-Punkt (Review PR #33): Fotos kommen als `photos/<name>` in die ZIP, mit Prüfsumme; die Punkte-GPX verweist
     * relativ darauf. Fehlende Datei oder fremder Name: kein Eintrag, Sicherung trotzdem gültig.
     */
    @Test
    fun photosAreBackedUpAndLinked() = runTest {
        val photoDir = File(context.filesDir, "backup-photos").apply { mkdirs() }
        val name = "pt-0123456789abcdef0123456789abcdef.jpg"
        File(photoDir, name).writeBytes(byteArrayOf(1, 2, 3, 4))
        val eifel = lib.insertFolder(FolderEntity(name = "Eifel"))
        lib.insertPoint(PointEntity(name = "Burg", lat = 50.3, lon = 6.9, symbol = "VIEW", folderId = eifel, createdAtMillis = 1, photo = name))
        lib.insertPoint(PointEntity(name = "Weg", lat = 50.4, lon = 6.8, symbol = "PIN", createdAtMillis = 2, photo = "pt-ffffffffffffffffffffffffffffffff.jpg"))
        val maker = BackupMaker(db, work, "test", photoFile = { n -> File(photoDir, n).takeIf { n.startsWith("pt-") } })

        val built = maker.build(1_000, ZoneId.of("UTC"))

        val entries = unzip(built.file)
        assertTrue(entries.keys.toString(), entries["photos/$name"]!!.contentEquals(byteArrayOf(1, 2, 3, 4)))
        assertTrue(entries.keys.toString(), entries.keys.none { it == "photos/pt-ffffffffffffffffffffffffffffffff.jpg" })
        val gpx = entries.getValue("gpx/Eifel/Punkte.gpx").toString(Charsets.UTF_8)
        assertTrue(gpx, gpx.contains("<link href=\"../../photos/$name\">"))
        assertTrue(BackupCheck.verify(ByteArrayInputStream(built.file.readBytes())).ok)
        photoDir.deleteRecursively()
    }
}
