package de.ctreitges.locuscraft.backup

import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackState
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Einspielen einer Sicherung ohne Android: Prüfen und Entpacken der ZIP, Plan „nur ergänzen“, Vorschau-Zahlen. */
class RestorePlanTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val photoName = "pt-0123456789abcdef0123456789abcdef.jpg"
    private val database = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII) + kotlin.random.Random(1).nextBytes(5_000)

    private fun info(format: String = "trailscout-backup-1", schema: String = "5") =
        "format=$format\ncreated=2026-12-22T01:00:00Z\ndb_schema=$schema\ntracks=2\n".toByteArray()

    private fun good() = linkedMapOf(
        "locuscraft.db" to database,
        "gpx/Eifel/Runde.gpx" to "<gpx/>".toByteArray(),
        "photos/$photoName" to byteArrayOf(1, 2, 3),
        "info.txt" to info(),
    )

    /** ZIP wie von der App, mit richtigen Prüfsummen über [files]; [sums] überschreibt die Liste. */
    private fun zip(files: Map<String, ByteArray>, sums: String? = null, withSums: Boolean = true): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((path, bytes) in files) {
                z.putNextEntry(ZipEntry(path))
                z.write(bytes)
            }
            if (withSums) {
                z.putNextEntry(ZipEntry("SHA256SUMS"))
                val lines = files.map { (path, bytes) ->
                    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) } + "  $path\n"
                }
                z.write((sums ?: lines.joinToString("")).toByteArray())
            }
        }
        return out.toByteArray()
    }

    private fun unpack(bytes: ByteArray, limits: RestoreLimits = RestoreLimits(), free: Long = Long.MAX_VALUE) =
        RestoreZip.unpack(ByteArrayInputStream(bytes), workDir(), 5, { free }, limits)

    private fun workDir() = File(tmp.root, "work").apply { mkdirs() }

    private fun errorOf(bytes: ByteArray, limits: RestoreLimits = RestoreLimits(), free: Long = Long.MAX_VALUE): RestoreError =
        try {
            unpack(bytes, limits, free)
            throw AssertionError("RestoreException erwartet")
        } catch (e: RestoreException) {
            e.error
        }

    // --- ZIP prüfen ---

    @Test
    fun goodBackupUnpacksDatabaseAndPhotosUnderOwnNames() {
        val unpacked = unpack(zip(good()))
        assertArrayEquals(database, unpacked.database.readBytes())
        assertEquals(setOf(photoName), unpacked.photos.keys)
        assertArrayEquals(byteArrayOf(1, 2, 3), unpacked.photos.getValue(photoName).readBytes())
        assertEquals("2026-12-22T01:00:00Z", unpacked.info["created"])
        // GPX wird geprüft, aber nicht auf die Platte geschrieben.
        assertEquals(setOf("restore.db", "photo-0"), workDir().list()!!.toSet())
    }

    /** Am PC entpackt und neu gepackt: Ordner-Einträge und andere Reihenfolge stören nicht. */
    @Test
    fun repackedBackupWithFolderEntriesIsAccepted() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("gpx/"))
            java.util.zip.ZipInputStream(ByteArrayInputStream(zip(good()))).use { source ->
                val entries = generateSequence { source.nextEntry?.let { it.name to source.readBytes() } }.toList()
                for ((name, bytes) in entries.reversed()) {
                    z.putNextEntry(ZipEntry(name))
                    z.write(bytes)
                }
            }
        }
        assertArrayEquals(database, unpack(out.toByteArray()).database.readBytes())
    }

    @Test
    fun brokenZipIsRejected() {
        val bytes = zip(good())
        assertEquals("abgeschnitten im Inhalt", RestoreError.BROKEN, errorOf(bytes.copyOf(200)))
        assertEquals("ohne Liste", RestoreError.BROKEN, errorOf(zip(good(), withSums = false)))
        assertEquals("leere Liste", RestoreError.BROKEN, errorOf(zip(good(), sums = "")))
        val sumsOfOther = MessageDigest.getInstance("SHA-256").digest(byteArrayOf(9)).joinToString("") { "%02x".format(it) }
        assertEquals("falsche Summe", RestoreError.BROKEN, errorOf(zip(good(), sums = "$sumsOfOther  locuscraft.db\n")))
        val flipped = bytes.copyOf().also { it[200] = (it[200] + 1).toByte() }
        assertEquals("gekipptes Byte", RestoreError.BROKEN, errorOf(flipped))
        assertEquals("keine SQLite-Datei", RestoreError.BROKEN, errorOf(zip(good() + ("locuscraft.db" to ByteArray(100)))))
        assertEquals("info.txt fehlt", RestoreError.BROKEN, errorOf(zip(good() - "info.txt")))
    }

    @Test
    fun otherFilesAreNotABackup() {
        assertEquals(RestoreError.NOT_A_BACKUP, errorOf("nur Text".toByteArray()))
        assertEquals(RestoreError.NOT_A_BACKUP, errorOf(ByteArray(0)))
        assertEquals(RestoreError.NOT_A_BACKUP, errorOf(zip(mapOf("Eifel.map" to ByteArray(10)), withSums = false)))
        assertEquals(RestoreError.NOT_A_BACKUP, errorOf(zip(good() + ("info.txt" to info(format = "andere-app-1")))))
    }

    @Test
    fun unsafePathsAreRejectedAndWriteNothingOutside() {
        for (path in listOf("../boese.txt", "gpx/../../boese.txt", "/etc/boese", "C:/boese", "gpx\\..\\boese", "gpx//x", "./x", "a\u0000b", "../")) {
            assertEquals(path, RestoreError.UNSAFE, errorOf(zip(linkedMapOf(path to byteArrayOf(1)) + good())))
        }
        assertEquals("nur der Arbeitsordner", listOf("work"), tmp.root.list()!!.toList())
        // Sicherer, aber fremder Fotoname: wird nie als Foto übernommen.
        val unpacked = unpack(zip(good() + ("photos/urlaub.jpg" to byteArrayOf(1))))
        assertEquals(setOf(photoName), unpacked.photos.keys)
    }

    @Test
    fun newerVersionIsRejected() {
        assertEquals(RestoreError.NEWER_VERSION, errorOf(zip(good() + ("info.txt" to info(schema = "6")))))
        assertEquals(RestoreError.NEWER_VERSION, errorOf(zip(good() + ("info.txt" to info(format = "trailscout-backup-2")))))
        assertEquals(RestoreError.BROKEN, errorOf(zip(good() + ("info.txt" to info(schema = "x")))))
        assertEquals(RestoreError.NEWER_VERSION, RestoreZip.checkSchema(6, 5))
        assertEquals(RestoreError.BROKEN, RestoreZip.checkSchema(0, 5))
        for (version in 1L..5L) assertEquals(null, RestoreZip.checkSchema(version, 5))
        unpack(zip(good() + ("info.txt" to info(schema = "1")))) // älter geht
    }

    @Test
    fun sizeLimitsAreEnforced() {
        val bytes = zip(good())
        assertEquals(RestoreError.TOO_LARGE, errorOf(bytes, RestoreLimits(databaseBytes = 5_000)))
        assertEquals(RestoreError.TOO_LARGE, errorOf(bytes, RestoreLimits(photoBytes = 2)))
        assertEquals(RestoreError.TOO_LARGE, errorOf(bytes, RestoreLimits(totalBytes = 5_020)))
        assertEquals(RestoreError.TOO_LARGE, errorOf(bytes, RestoreLimits(entries = 4)))
        // Stark gepackte Nullen: es zählen die entpackten Bytes, nicht die Größe der ZIP.
        val bomb = zip(good() + ("gpx/a.gpx" to ByteArray(3_000_000)))
        assertTrue("${bomb.size}", bomb.size < 20_000)
        assertEquals(RestoreError.TOO_LARGE, errorOf(bomb, RestoreLimits(totalBytes = 1_000_000)))
    }

    @Test
    fun fullStorageIsReported() {
        assertEquals(RestoreError.NO_SPACE, errorOf(zip(good()), free = 200_000_000))
        unpack(zip(good()), free = 200_100_000)
    }

    @Test
    fun cancelStopsUnpacking() {
        class Cancelled : RuntimeException()
        try {
            RestoreZip.unpack(ByteArrayInputStream(zip(good())), workDir(), 5, { Long.MAX_VALUE }) { throw Cancelled() }
            fail("Abbruch erwartet")
        } catch (e: Cancelled) {
            // erwartet
        }
    }

    @Test
    fun unreadableSourceStaysAnIoError() {
        val source = object : java.io.InputStream() {
            override fun read(): Int = throw IOException("Anbieter weg")
        }
        try {
            RestoreZip.unpack(source, workDir(), 5, { Long.MAX_VALUE })
            fail("Fehler erwartet")
        } catch (e: IOException) {
            assertFalse(e is RestoreException)
        }
    }

    // --- Planen ---

    private val empty = LibraryStock(emptyList(), emptyList(), emptyList())

    private fun track(id: Long, name: String, start: Long = id, folder: Long? = null, count: Int = 10, state: TrackState = TrackState.SAVED) =
        StockTrack(TrackEntity(id = id, name = name, startedAtMillis = start, folderId = folder, state = state), count)

    private fun point(id: Long, name: String, lat: Double = 50.0, folder: Long? = null, created: Long = 1) =
        PointEntity(id = id, name = name, lat = lat, lon = 7.0, symbol = "PIN", folderId = folder, createdAtMillis = created)

    private fun backup() = LibraryStock(
        listOf(FolderEntity(1, "Eifel", visible = false), FolderEntity(2, "Leer")),
        listOf(track(1, "Runde", folder = 1), track(2, "Verwaist", folder = 99)),
        listOf(point(1, "Quelle", folder = 1), point(2, "Bank"), point(3, "Bank", lat = 51.0)),
    )

    /** Bibliothek nach dem Einspielen, mit neuen Ids wie in der Datenbank (nur Einfügen, wie LibraryDao.restoreAll). */
    private fun apply(library: LibraryStock, plan: RestorePlan): LibraryStock {
        var id = 1_000L + library.folders.size + library.tracks.size + library.points.size
        val folders = library.folders + plan.newFolders.map { it.copy(id = ++id) }
        fun folder(old: Long?) = plan.folderNames[old]?.let { name -> folders.first { RestorePlanner.folderKey(it.name) == RestorePlanner.folderKey(name) }.id }
        return LibraryStock(
            folders,
            library.tracks + plan.newTracks.map { it.copy(track = it.track.copy(id = ++id, folderId = folder(it.track.folderId))) },
            library.points + plan.newPoints.map { it.copy(id = ++id, folderId = folder(it.folderId)) },
        )
    }

    /** Inhalt ohne Ids: Ordner mit Sichtbarkeit, Tracks und Punkte mit Ordnername. */
    private fun content(s: LibraryStock): List<String> {
        val names = s.folders.associate { it.id to it.name }
        return s.folders.map { "O ${it.name} ${it.visible}" }.sorted() +
            s.tracks.map { "T ${it.track.name} ${it.track.startedAtMillis} ${it.pointCount} ${names[it.track.folderId]}" }.sorted() +
            s.points.map { "P ${it.name} ${it.lat} ${it.createdAtMillis} ${names[it.folderId]}" }.sorted()
    }

    @Test
    fun roundTripIntoEmptyLibrary() {
        val plan = RestorePlanner.plan(empty, backup())
        assertEquals(RestorePreview(tracks = 2, points = 3, newTracks = 2, newPoints = 3, newFolders = 2, unreadable = 0), plan.preview)
        assertEquals(content(backup()), content(apply(empty, plan)))
    }

    @Test
    fun secondRunAddsNothing() {
        val once = apply(empty, RestorePlanner.plan(empty, backup()))
        val again = RestorePlanner.plan(once, backup())
        assertEquals(RestorePreview(2, 3, 0, 0, 0, 0), again.preview)
        assertTrue(again.preview.nothingNew)
        assertEquals(once, apply(once, again))
    }

    @Test
    fun existingLibraryStaysUntouched() {
        val mine = LibraryStock(
            listOf(FolderEntity(7, "EIFEL", visible = true)),
            listOf(track(5, "Runde", start = 1, folder = 7), track(6, "Eigener")),
            listOf(point(9, "Bank", folder = 7)),
        )
        val plan = RestorePlanner.plan(mine, backup())
        assertEquals(RestorePreview(tracks = 2, points = 3, newTracks = 1, newPoints = 2, newFolders = 1, unreadable = 0), plan.preview)
        val after = apply(mine, plan)
        assertEquals(mine.folders, after.folders.take(1)) // Name und Sichtbarkeit wie vorher
        assertEquals(mine.tracks, after.tracks.take(2))
        assertEquals(mine.points, after.points.take(1))
        // „Eifel“ der Sicherung landet im vorhandenen Ordner „EIFEL“.
        assertEquals(7L, after.points.single { it.name == "Quelle" }.folderId)
    }

    @Test
    fun differenceInAnyKeyPartIsNew() {
        val mine = LibraryStock(emptyList(), listOf(track(1, "A", start = 5, count = 10)), listOf(point(1, "P", lat = 50.0, created = 5)))
        fun new(b: LibraryStock) = RestorePlanner.plan(mine, b).preview.let { it.newTracks to it.newPoints }
        assertEquals(0 to 0, new(LibraryStock(emptyList(), listOf(track(3, "A", start = 5, count = 10)), listOf(point(4, "P", lat = 50.0, created = 5)))))
        assertEquals(3 to 0, new(LibraryStock(emptyList(), listOf(track(3, "B", 5), track(4, "A", 6), track(5, "A", 5, count = 11)), emptyList())))
        assertEquals(0 to 3, new(LibraryStock(emptyList(), emptyList(), listOf(point(3, "Q", 50.0, created = 5), point(4, "P", 50.1, created = 5), point(5, "P", 50.0, created = 6)))))
    }

    /** Zwei gleiche in der Sicherung bleiben zwei; ist einer schon da, kommt genau einer dazu. */
    @Test
    fun equalEntriesAreCounted() {
        val twins = LibraryStock(emptyList(), listOf(track(1, "A", 5), track(2, "A", 5)), emptyList())
        assertEquals(2, RestorePlanner.plan(empty, twins).newTracks.size)
        val one = LibraryStock(emptyList(), listOf(track(8, "A", 5)), emptyList())
        assertEquals(1, RestorePlanner.plan(one, twins).newTracks.size)
        assertEquals(0, RestorePlanner.plan(twins, twins).newTracks.size)
    }

    @Test
    fun runningRecordingIsLeftOutAndCounted() {
        val states = listOf(TrackState.RECORDING, TrackState.PAUSED, TrackState.STOPPED)
        val plan = RestorePlanner.plan(empty, LibraryStock(emptyList(), states.mapIndexed { i, s -> track(i + 1L, "Läuft", state = s) }, emptyList()))
        assertEquals(RestorePreview(0, 0, 0, 0, 0, 0, unsaved = 3), plan.preview)
        assertTrue(plan.preview.nothingNew)
        assertEquals("beim Lesen schon ausgelassen", 2, RestorePlanner.plan(empty, backup().copy(unsavedTracks = 2)).preview.unsaved)
    }

    @Test
    fun nonsenseValuesAreLeftOutAndCounted() {
        val bad = LibraryStock(
            listOf(FolderEntity(1, " ")),
            listOf(track(1, "Zeit", start = Long.MAX_VALUE), track(2, "Gut", folder = 1)),
            listOf(point(1, "Pol", lat = 91.0), point(2, "NaN", lat = Double.NaN), point(3, "Zeit", created = Long.MIN_VALUE), point(4, "x".repeat(20_000))),
        )
        val plan = RestorePlanner.plan(empty, bad)
        assertEquals(RestorePreview(tracks = 1, points = 1, newTracks = 1, newPoints = 1, newFolders = 0, unreadable = 4), plan.preview)
        assertEquals(RestorePlanner.MAX_TEXT, plan.newPoints.single().name.length)
        val after = apply(empty, plan)
        assertEquals(null, after.tracks.single().track.folderId) // namenloser Ordner = ohne Ordner
        assertTrue(RestorePlanner.plan(after, bad).preview.nothingNew)
    }

    /** Akzeptanz: 2 000 Tracks und 4 000 Punkte unter 5 s (± 20 %), Hälfte schon vorhanden. */
    @Test
    fun largeLibraryIsPlannedInTime() {
        val folders = List(50) { FolderEntity(it + 1L, "Ordner $it") }
        fun stock(tracks: IntRange, points: IntRange) = LibraryStock(
            folders,
            tracks.map { track(it + 1L, "Tour $it", folder = it % 50 + 1L, count = 500) },
            points.map { point(it + 1L, "Punkt $it", lat = 45 + it * 1e-3, folder = it % 50 + 1L) },
        )
        val t0 = System.nanoTime()
        val plan = RestorePlanner.plan(stock(0 until 1_000, 0 until 2_000), stock(0 until 2_000, 0 until 4_000))
        val ms = (System.nanoTime() - t0) / 1_000_000
        println("MENGENTEST Plan: 2000 Tracks, 4000 Punkte in $ms ms")
        assertEquals(RestorePreview(2_000, 4_000, 1_000, 2_000, 0, 0), plan.preview)
        assertTrue("$ms ms", ms < 5_000)
    }
}
