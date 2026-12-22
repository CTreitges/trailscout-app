package de.ctreitges.locuscraft.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.library.AppDatabase
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.LibraryDao
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.library.TrackActivity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackKind
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.library.TrackState
import de.ctreitges.locuscraft.points.PhotoRules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.time.ZoneId
import kotlin.time.Duration.Companion.minutes

/**
 * Einspielen mit echten Room-Datenbanken: `old` = altes Handy (dort entsteht die Sicherung mit [BackupMaker]),
 * `new` = neues Handy. Geprüft wird, was danach in der Bibliothek steht.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class BackupRestoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val root = File(context.cacheDir, "restore-test")
    private val oldPhotos = File(root, "old-photos")
    private val newPhotos = File(root, "new-photos")
    private val work = File(root, "work")
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1, 2, 3)
    private lateinit var old: AppDatabase
    private lateinit var new: AppDatabase
    private val oldLib: LibraryDao get() = old.libraryDao()
    private val newLib: LibraryDao get() = new.libraryDao()

    @Before
    fun open() {
        root.deleteRecursively()
        oldPhotos.mkdirs()
        newPhotos.mkdirs()
        listOf(OLD, NEW).forEach { context.deleteDatabase(it) }
        old = AppDatabase.build(context, OLD)
        new = AppDatabase.build(context, NEW)
    }

    @After
    fun close() {
        old.close()
        new.close()
        listOf(OLD, NEW).forEach { context.deleteDatabase(it) }
        root.deleteRecursively()
    }

    private fun restorer(photoFile: (String) -> File? = { File(newPhotos, it) }) =
        BackupRestore(context, new, work, photoFile, freeSpace = { Long.MAX_VALUE })

    private fun line(trackId: Long, n: Int) = List(n) {
        TrackPointEntity(trackId = trackId, lat = 50.0 + it * 1e-4, lon = 7.0, timeMillis = 1_000L * (it + 1), altitudeM = if (it == 0) null else 400.0, segment = it / 3)
    }

    /** Ausgeblendeter Ordner, leerer Ordner, Route mit Planwerten, verwaister Track, laufende Aufzeichnung, Punkte mit Foto. */
    private suspend fun fillOld() {
        val eifel = oldLib.insertFolder(FolderEntity(name = "Eifel", visible = false))
        oldLib.insertFolder(FolderEntity(name = "Leer"))
        val a = oldLib.insertTrack(
            TrackEntity(
                name = "Runde", startedAtMillis = 1, folderId = eifel, description = "schön", activity = TrackActivity.BIKE,
                activeMillis = 9, endedAtMillis = 10, visible = false, kind = TrackKind.ROUTE, plannedDurationS = 60, plannedAscentM = 5,
            ),
        )
        oldLib.insertTrackPoints(line(a, 7))
        val b = oldLib.insertTrack(TrackEntity(name = "Verwaist", startedAtMillis = 2, folderId = 99))
        oldLib.insertTrackPoints(line(b, 2))
        val running = oldLib.insertTrack(TrackEntity(name = "Läuft", startedAtMillis = 3, state = TrackState.RECORDING))
        oldLib.insertTrackPoints(line(running, 4))
        File(oldPhotos, PHOTO).writeBytes(jpeg)
        oldLib.insertPoint(PointEntity(name = "Quelle", lat = 50.0, lon = 7.0, symbol = "WATER", note = "kalt", folderId = eifel, createdAtMillis = 1, photo = PHOTO))
        oldLib.insertPoint(PointEntity(name = "Bank", lat = 50.2, lon = 7.2, symbol = "PIN", createdAtMillis = 2, visible = false))
    }

    private suspend fun backupOfOld(): File =
        BackupMaker(old, File(root, "maker"), "test", { File(oldPhotos, it) }).build(1_000, ZoneId.of("UTC")).file

    private suspend fun BackupRestore.ready(file: File): OpenedBackup = (open { file.inputStream() } as RestoreOpen.Ready).backup

    private suspend fun BackupRestore.errorOf(file: File): RestoreError = (open { file.inputStream() } as RestoreOpen.Failed).error

    /** Inhalt ohne Ids und Fotonamen: so sieht ihn der Nutzer. */
    private suspend fun content(lib: LibraryDao): List<Any?> {
        val folders = lib.allFolders()
        val names = folders.associate { it.id to it.name }
        return folders.map { it.copy(id = 0) } +
            lib.allSavedTracks().map { t ->
                Triple(t.copy(id = 0, folderId = null), names[t.folderId], lib.trackPoints(t.id).map { it.copy(id = 0, trackId = 0) })
            } +
            lib.allPoints().map { Triple(it.copy(id = 0, folderId = null, photo = null), names[it.folderId], it.photo != null) }
    }

    @Test
    fun roundTripIntoEmptyDatabase() = runTest {
        fillOld()
        val restore = restorer()
        val opened = restore.ready(backupOfOld())
        val expected = RestorePreview(tracks = 2, points = 2, newTracks = 2, newPoints = 2, newFolders = 2, unreadable = 0, unsaved = 1)
        assertEquals(expected, opened.preview)
        assertEquals("1970-01-01T00:00:01Z", opened.created)
        assertEquals("die Vorschau ändert nichts", emptyList<Any?>(), content(newLib))

        assertEquals(RestoreResult.Done(expected), restore.restore(opened))
        assertEquals(content(oldLib), content(newLib))
        assertNull("keine zweite Aufzeichnung", new.trackDao().activeTrack())
        restore.discard()
        assertFalse(work.exists())
    }

    @Test
    fun secondRunAddsNothing() = runTest {
        fillOld()
        val file = backupOfOld()
        val restore = restorer()
        restore.restore(restore.ready(file))
        val before = newLib.stock()
        val opened = restore.ready(file)
        assertTrue(opened.preview.toString(), opened.preview.nothingNew)
        restore.restore(opened)
        assertEquals(before, newLib.stock())
        assertEquals("kein zweites Foto", 1, newPhotos.list()!!.size)
    }

    @Test
    fun existingLibraryStaysUnchanged() = runTest {
        fillOld()
        val mine = newLib.insertFolder(FolderEntity(name = "EIFEL", visible = true))
        val track = newLib.insertTrack(TrackEntity(name = "Runde", startedAtMillis = 1, folderId = mine, description = "meine"))
        newLib.insertTrackPoints(line(track, 7)) // gleicher Schlüssel wie in der Sicherung
        val running = newLib.insertTrack(TrackEntity(name = "Läuft hier", startedAtMillis = 8, state = TrackState.PAUSED))
        newLib.insertTrackPoints(line(running, 3))
        newLib.insertPoint(PointEntity(name = "Zuhause", lat = 51.0, lon = 6.0, symbol = "PIN", createdAtMillis = 5))
        val before = newLib.stock()
        val linesBefore = listOf(track, running).map { newLib.trackPoints(it) }
        val activeBefore = new.trackDao().activeTrack()

        val restore = restorer()
        val result = restore.restore(restore.ready(backupOfOld()))

        assertEquals(RestoreResult.Done(RestorePreview(2, 2, newTracks = 1, newPoints = 2, newFolders = 1, unreadable = 0, unsaved = 1)), result)
        val after = newLib.stock()
        assertEquals(before.folders, after.folders.filter { it in before.folders })
        assertEquals(before.tracks, after.tracks.filter { it in before.tracks })
        assertEquals(before.points, after.points.filter { it in before.points })
        assertEquals(linesBefore, listOf(track, running).map { newLib.trackPoints(it) })
        assertEquals(activeBefore, new.trackDao().activeTrack())
        assertEquals(mine, after.points.single { it.name == "Quelle" }.folderId)
    }

    /** Fehler nach Ordnern, Tracks und dem ersten Foto: nichts bleibt, der zweite Versuch gelingt. */
    @Test
    fun failureHalfwayRollsEverythingBack() = runTest {
        fillOld()
        val second = "pt-ffffffffffffffffffffffffffffffff.jpg"
        File(oldPhotos, second).writeBytes(jpeg)
        oldLib.insertPoint(PointEntity(name = "Burg", lat = 50.3, lon = 7.3, symbol = "PIN", createdAtMillis = 3, photo = second))
        val file = backupOfOld()
        val before = newLib.stock()
        var calls = 0
        val failing = restorer { if (++calls == 2) throw IOException("Speicher voll") else File(newPhotos, it) }
        assertEquals(RestoreResult.Failed(RestoreError.WRITE_FAILED), failing.restore(failing.ready(file)))
        assertEquals(2, calls)
        assertEquals(before, newLib.stock())
        assertEquals(emptyList<String>(), newPhotos.list()!!.toList())

        val restore = restorer()
        restore.restore(restore.ready(file))
        assertEquals(content(oldLib), content(newLib))
    }

    @Test
    fun cancelHalfwayRollsEverythingBack() = runTest {
        fillOld()
        val file = backupOfOld()
        val before = newLib.stock()
        val opened = restorer().ready(file)
        val run = async {
            val scope = this
            restorer { name -> File(newPhotos, name).also { scope.cancel() } }.restore(opened.withTwoPhotos())
        }
        val error = runCatching { run.await() }.exceptionOrNull()
        assertTrue("$error", error is CancellationException)
        assertEquals(before, newLib.stock())
        assertEquals(emptyList<String>(), newPhotos.list()!!.toList())
    }

    /** Zweiter Punkt mit eigenem Foto, damit nach dem Abbruch beim ersten noch ein Prüfpunkt kommt. */
    private fun OpenedBackup.withTwoPhotos(): OpenedBackup {
        val extra = "pt-eeeeeeeeeeeeeeeeeeeeeeeeeeeeeeee.jpg"
        val point = stock.points.first { it.photo != null }.copy(name = "Zweiter", photo = extra)
        return OpenedBackup(preview, created, database, photos + (extra to photos.values.first()), stock.copy(points = stock.points + point))
    }

    @Test
    fun photosComeBackOnlyForNewPoints() = runTest {
        fillOld()
        // Datei mit falschem Inhalt und fehlende Datei: Punkt kommt ohne Foto.
        val text = "pt-ffffffffffffffffffffffffffffffff.jpg"
        File(oldPhotos, text).writeText("kein Bild")
        oldLib.insertPoint(PointEntity(name = "Text", lat = 50.3, lon = 7.3, symbol = "PIN", createdAtMillis = 3, photo = text))
        oldLib.insertPoint(PointEntity(name = "Weg", lat = 50.4, lon = 7.4, symbol = "PIN", createdAtMillis = 4, photo = "pt-dddddddddddddddddddddddddddddddd.jpg"))
        // „Quelle“ gibt es schon, ohne Foto: bleibt so.
        newLib.insertPoint(PointEntity(name = "Quelle", lat = 50.0, lon = 7.0, symbol = "WATER", createdAtMillis = 1))
        val file = backupOfOld()
        val restore = restorer()
        restore.restore(restore.ready(file))
        assertEquals(mapOf("Quelle" to null, "Bank" to null, "Text" to null, "Weg" to null), newLib.allPoints().associate { it.name to it.photo })
        assertEquals(0, newPhotos.list()!!.size)

        newLib.deletePoint(newLib.allPoints().single { it.name == "Quelle" }.id)
        restore.restore(restore.ready(file))
        val photo = newLib.allPoints().single { it.name == "Quelle" }.photo!!
        assertTrue(photo, PhotoRules.isOwnName(photo))
        assertNotEquals("immer ein neuer Name", PHOTO, photo)
        assertArrayEquals(jpeg, File(newPhotos, photo).readBytes())
    }

    /** ZIP wie von der App, aber mit eigener Datenbank-Datei; [photos] = Fotos des alten Handys, die mit hineinkommen. */
    private fun zipWith(database: File, schema: Int, photos: List<String> = emptyList()): File = File(root, "eigene.zip").also { target ->
        target.outputStream().use { out ->
            val zip = BackupZipWriter(out)
            zip.entry(BackupLayout.DB_ENTRY) { o -> database.inputStream().use { it.copyTo(o) } }
            photos.forEach { name -> zip.entry(BackupLayout.photoEntry(name)) { o -> File(oldPhotos, name).inputStream().use { it.copyTo(o) } } }
            zip.entry(BackupLayout.INFO_ENTRY) { it.write(BackupLayout.info(1_000, "test", schema, BackupLayout.Counts(0, 0, 0, 0)).toByteArray()) }
            zip.finish()
        }
    }

    /** Datenbank-Kopie der alten Bibliothek, mit SQL verändert. */
    private suspend fun changedDump(vararg sql: String): File {
        val file = File(root, "changed.db")
        java.util.zip.ZipInputStream(backupOfOld().inputStream()).use { z ->
            z.nextEntry // die Datenbank ist der erste Eintrag
            file.outputStream().use { z.copyTo(it) }
        }
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { d -> sql.forEach(d::execSQL) }
        return file
    }

    /** Sicherung aus Schema 1 (Tabellen laut app/schemas/…/1.json): wird auf der Kopie migriert und eingespielt. */
    @Test
    fun olderSchemaIsMigratedOnTheCopy() = runTest {
        val file = File(root, "v1.db")
        SQLiteDatabase.openOrCreateDatabase(file, null).use { d ->
            d.execSQL("CREATE TABLE `track` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `startedAtMillis` INTEGER NOT NULL)")
            d.execSQL(
                "CREATE TABLE `track_point` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `trackId` INTEGER NOT NULL, `lat` REAL NOT NULL, " +
                    "`lon` REAL NOT NULL, `timeMillis` INTEGER NOT NULL, `altitudeM` REAL, " +
                    "FOREIGN KEY(`trackId`) REFERENCES `track`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            d.execSQL("CREATE INDEX `index_track_point_trackId` ON `track_point` (`trackId`)")
            d.execSQL("INSERT INTO track VALUES (1, 'Alt', 1700000000000)")
            d.execSQL("INSERT INTO track_point VALUES (1, 1, 50.1, 6.9, 1700000001000, NULL)")
            d.version = 1
        }
        val restore = restorer()
        val result = restore.restore(restore.ready(zipWith(file, 1)))
        assertEquals(RestoreResult.Done(RestorePreview(1, 0, 1, 0, 0, 0)), result)
        val track = newLib.allSavedTracks().single()
        assertEquals("Alt", track.name)
        assertEquals(50.1, newLib.trackPoints(track.id).single().lat, 0.0)
    }

    @Test
    fun newerDatabaseIsRejectedEvenIfTheInfoLies() = runTest {
        fillOld()
        val file = zipWith(changedDump("PRAGMA user_version = ${BackupMaker.SCHEMA_VERSION + 1}"), BackupMaker.SCHEMA_VERSION)
        assertEquals(RestoreError.NEWER_VERSION, restorer().errorOf(file))
        assertFalse("nichts bleibt im Cache", work.exists())
    }

    @Test
    fun databaseWithTriggerIsRejected() = runTest {
        fillOld()
        val trigger = "CREATE TRIGGER boese AFTER INSERT ON track BEGIN DELETE FROM point; END"
        assertEquals(RestoreError.BROKEN, restorer().errorOf(zipWith(changedDump(trigger), BackupMaker.SCHEMA_VERSION)))
        val view = "CREATE VIEW boese AS SELECT * FROM track"
        assertEquals(RestoreError.BROKEN, restorer().errorOf(zipWith(changedDump(view), BackupMaker.SCHEMA_VERSION)))
        val unknown = "UPDATE track SET activity = 'FLIEGEN'"
        assertEquals(RestoreError.BROKEN, restorer().errorOf(zipWith(changedDump(unknown), BackupMaker.SCHEMA_VERSION)))
        assertEquals(emptyList<Any?>(), content(newLib))
    }

    /** Ein Tabulator statt des Leerzeichens genügte, um eine virtuelle Tabelle an der alten Sperre vorbeizubringen. */
    @Test
    fun virtualTableIsRejected() = runTest {
        fillOld()
        val hidden = changedDump("CREATE VIRTUAL TABLE boese USING fts4(a)")
        val text = hidden.readText(Charsets.ISO_8859_1)
        assertTrue("CREATE VIRTUAL TABLE" in text)
        hidden.writeText(text.replace("CREATE VIRTUAL TABLE", "CREATE\tVIRTUAL TABLE"), Charsets.ISO_8859_1)
        assertEquals(RestoreError.BROKEN, restorer().errorOf(zipWith(hidden, BackupMaker.SCHEMA_VERSION)))
        assertEquals(RestoreError.BROKEN, restorer().errorOf(zipWith(changedDump("CREATE TABLE boese (a)"), BackupMaker.SCHEMA_VERSION)))
    }

    /** Baut [table] der Sicherung mit anderer Definition neu; Inhalt, Indizes, Version und Room-Hash bleiben. */
    private suspend fun dumpWithTable(table: String, vararg more: String, change: (String) -> String): File {
        val file = changedDump()
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { d ->
            fun definitions(type: String) =
                d.rawQuery("SELECT sql FROM sqlite_master WHERE type = '$type' AND tbl_name = '$table'", null).use { c ->
                    buildList { while (c.moveToNext()) add(c.getString(0)) }
                }
            val sql = definitions("table").single()
            val changed = change(sql)
            assertNotEquals(sql, changed)
            val indexes = definitions("index")
            d.execSQL("CREATE TABLE rest AS SELECT * FROM `$table`")
            d.execSQL("DROP TABLE `$table`")
            d.execSQL(changed)
            d.execSQL("INSERT INTO `$table` SELECT * FROM rest")
            d.execSQL("DROP TABLE rest")
            indexes.forEach(d::execSQL)
            more.forEach(d::execSQL)
        }
        return file
    }

    /** Ohne Primärschlüssel gibt es doppelte Track-Ids: 200 Tracks bekämen alle dieselben Punkte. */
    @Test
    fun ownTablesWithoutPrimaryKeyAreRejected() = runTest {
        fillOld()
        val key = "INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL"
        val copies = "WITH RECURSIVE c(n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM c WHERE n < 200) INSERT INTO track SELECT track.* FROM track, c WHERE id = 1"
        val doubled = dumpWithTable("track", copies) { it.replace(key, "INTEGER NOT NULL") }
        assertEquals(RestoreError.BROKEN, restorer().errorOf(zipWith(doubled, BackupMaker.SCHEMA_VERSION)))
        for (table in listOf("folder", "track", "track_point", "point")) {
            val noKey = dumpWithTable(table) { it.replace(key, "INTEGER NOT NULL") }
            assertEquals(table, RestoreError.BROKEN, restorer().errorOf(zipWith(noKey, BackupMaker.SCHEMA_VERSION)))
            val noRowId = dumpWithTable(table) { it.replace(key, "INTEGER PRIMARY KEY NOT NULL") + " WITHOUT ROWID" }
            assertEquals(table, RestoreError.BROKEN, restorer().errorOf(zipWith(noRowId, BackupMaker.SCHEMA_VERSION)))
        }
        assertEquals(emptyList<Any?>(), content(newLib))
    }

    /** Auch wer die Prüfung der Datei umgeht, schreibt nichts: `restoreAll` prüft die Summe selbst. */
    @Test
    fun restoreAllRejectsDoubledTracks() = runTest {
        val before = newLib.stock()
        val doubled = List(2) { StockTrack(TrackEntity(id = 1, name = "Doppelt $it", startedAtMillis = 1), 5) }
        val error = runCatching {
            newLib.restoreAll(LibraryStock(emptyList(), doubled, emptyList()), { _, after -> line(1, 5).mapIndexed { i, p -> p.copy(id = i + 1L) }.filter { it.id > after } }, { null })
        }.exceptionOrNull()
        assertEquals(RestoreError.BROKEN, (error as? RestoreException)?.error)
        assertEquals(before, newLib.stock())
    }

    @Test
    fun manyTrackPointsWithoutTrackAreRejected() = runTest {
        fillOld()
        fun orphans(n: Int) = "WITH RECURSIVE c(n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM c WHERE n < $n) " +
            "INSERT INTO track_point (trackId, lat, lon, timeMillis, segment) SELECT 1000 + n, 50.0, 7.0, 1, 0 FROM c"
        assertEquals(RestoreError.BROKEN, restorer().errorOf(zipWith(changedDump(orphans(200_001)), BackupMaker.SCHEMA_VERSION)))
        val restore = restorer()
        // Mit Foto, wie es die App sichert: sonst käme „Quelle“ zu Recht ohne Foto zurück (CI-Lauf 51049039505).
        val file = zipWith(changedDump(orphans(3)), BackupMaker.SCHEMA_VERSION, listOf(PHOTO))
        restore.restore(restore.ready(file))
        assertEquals("einzelne Reste stören nicht", content(oldLib), content(newLib))
    }

    /** 40 Notizen von je 1 MB hinter einem Nullzeichen, an dem `length()` aufhört zu zählen. */
    @Test
    fun hugeTextsAreRejected() = runTest {
        fillOld()
        val note = "CAST(x'00' AS TEXT) || hex(zeroblob(500000))"
        val file = changedDump(
            "WITH RECURSIVE c(n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM c WHERE n < 40) INSERT INTO point " +
                "(name, lat, lon, symbol, note, visible, createdAtMillis) SELECT 'N' || n, 50.0, 7.0, 'PIN', $note, 1, n FROM c",
        )
        assertEquals(RestoreError.TOO_LARGE, restorer().errorOf(zipWith(file, BackupMaker.SCHEMA_VERSION)))
        assertFalse("nichts bleibt im Cache", work.exists())
    }

    /** Index rückwärts sortiert: `quick_check` meldet „ok“, das Blättern fand früher kein Ende. */
    @Test
    fun unsortedIndexIsRejected() = runTest(timeout = 1.minutes) {
        val id = oldLib.insertTrack(TrackEntity(name = "Schleife", startedAtMillis = 1))
        oldLib.insertTrackPoints(line(id, 20))
        val file = changedDump()
        val (root, pageSize) = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { d ->
            fun number(sql: String) = d.rawQuery(sql, null).use { it.moveToFirst(); it.getInt(0) }
            number("SELECT rootpage FROM sqlite_master WHERE name = 'index_track_point_trackId'") to number("PRAGMA page_size")
        }
        val bytes = file.readBytes()
        val page = (root - 1) * pageSize
        assertEquals("Blattseite eines Index", 10, bytes[page].toInt())
        val cells = List(20) { i -> bytes.copyOfRange(page + 8 + 2 * i, page + 10 + 2 * i) }
        cells.reversed().forEachIndexed { i, cell -> cell.copyInto(bytes, page + 8 + 2 * i) }
        file.writeBytes(bytes)

        val before = newLib.stock()
        val restore = restorer()
        val opened = restore.ready(zipWith(file, BackupMaker.SCHEMA_VERSION))
        assertEquals(RestoreResult.Failed(RestoreError.BROKEN), restore.restore(opened))
        assertEquals("alles zurückgerollt", before, newLib.stock())
    }

    /** Das Foto verschwindet vor dem Festschreiben und die Quelle fehlt: der Punkt bleibt, das Ergebnis sagt es. */
    @Test
    fun lostPhotoIsReported() = runTest {
        fillOld()
        oldLib.insertPoint(PointEntity(name = "Ende", lat = 50.3, lon = 7.3, symbol = "PIN", createdAtMillis = 3, photo = SECOND))
        File(oldPhotos, SECOND).writeBytes(jpeg)
        val file = backupOfOld()
        var opened: OpenedBackup? = null
        val restore = restorer { name ->
            // Beim zweiten Foto geht das erste verloren, samt seiner Quelle.
            newPhotos.listFiles()!!.firstOrNull()?.let { first ->
                first.delete()
                opened!!.photos.getValue(PHOTO).delete()
            }
            File(newPhotos, name)
        }
        opened = restore.ready(file)
        val result = restore.restore(opened) as RestoreResult.Done
        assertEquals(1, result.failedPhotos)
        assertEquals(3, result.added.newPoints)
        assertEquals(1, newPhotos.list()!!.size)
    }

    /** Trackpunkte außerhalb der Erde fehlen danach; zweimal einspielen bleibt trotzdem ohne Doppel. */
    @Test
    fun nonsenseTrackPointsAreLeftOut() = runTest {
        fillOld()
        val file = zipWith(changedDump("UPDATE track_point SET lat = 400 WHERE trackId = 1 AND segment = 0"), BackupMaker.SCHEMA_VERSION)
        val restore = restorer()
        restore.restore(restore.ready(file))
        assertEquals(4, newLib.stock().tracks.single { it.track.name == "Runde" }.pointCount)
        assertTrue(restore.ready(file).preview.nothingNew)
    }

    @Test
    fun unreadableFileIsReported() = runTest {
        assertEquals(RestoreOpen.Failed(RestoreError.READ_FAILED), restorer().open { throw IOException("Anbieter weg") })
        assertEquals(RestoreOpen.Failed(RestoreError.READ_FAILED), restorer().open { throw SecurityException("kein Zugriff") })
    }

    /** Bestand wie im Container: 11 Tracks (≈ 100 000 Trackpunkte), 4012 Punkte, 6 Ordner; Ziel ≤ 30 s. */
    @Test
    fun containerSizedLibrary() = runTest(timeout = 5.minutes) {
        val folders = List(6) { oldLib.insertFolder(FolderEntity(name = "Ordner $it")) }
        repeat(11) { i ->
            val id = oldLib.insertTrack(TrackEntity(name = "Tour $i", startedAtMillis = i.toLong(), folderId = folders[i % 6]))
            oldLib.insertTrackPoints(line(id, 9_091))
        }
        oldLib.insertPoints(List(4012) { PointEntity(name = "P $it", lat = 50.0, lon = 7.0, symbol = "PIN", folderId = folders[it % 6], createdAtMillis = 1) })
        val file = backupOfOld()
        val t0 = System.nanoTime()
        val restore = restorer()
        val result = restore.restore(restore.ready(file))
        val ms = (System.nanoTime() - t0) / 1_000_000
        println("MENGENTEST Einspielen: 11 Tracks, 100001 Trackpunkte, 4012 Punkte in $ms ms")
        assertEquals(RestoreResult.Done(RestorePreview(11, 4012, 11, 4012, 6, 0)), result)
        assertEquals(100_001, newLib.stock().tracks.sumOf { it.pointCount })
        assertTrue("Einspielen dauerte $ms ms", ms < 30_000)
    }

    private companion object {
        const val OLD = "restore-old.db"
        const val NEW = "restore-new.db"
        const val PHOTO = "pt-0123456789abcdef0123456789abcdef.jpg"
        const val SECOND = "pt-ffffffffffffffffffffffffffffffff.jpg"
    }
}
