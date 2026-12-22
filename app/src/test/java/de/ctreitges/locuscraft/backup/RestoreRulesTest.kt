package de.ctreitges.locuscraft.backup

import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackPointEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Regeln gegen präparierte und beschädigte Sicherungen, ohne Android (Bedrohungsmodell S4, S7, S8). */
class RestoreRulesTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun points(ids: Iterable<Long>) = ids.map { TrackPointEntity(id = it, trackId = 1, lat = 50.0, lon = 7.0, timeMillis = it, altitudeM = null) }

    /** Liest wie das Einspielen und liefert die gespeicherten Ids; bricht nach 50 Seiten ab. */
    private fun copy(expected: Int, pageAfter: (Long) -> List<TrackPointEntity>): Pair<List<Long>, RestoreError?> {
        val stored = mutableListOf<Long>()
        var pages = 0
        val error = try {
            runBlocking {
                RestoreRules.copyPages(expected, pageAfter) { page ->
                    if (++pages > 50) throw AssertionError("Endlosschleife: ${stored.size} Punkte gespeichert, erwartet $expected")
                    stored += page.map { it.id }
                }
            }
            null
        } catch (e: RestoreException) {
            e.error
        }
        return stored to error
    }

    @Test
    fun pagingCopiesEveryPointOnce() {
        val all = points(1L..12_345L)
        val (stored, error) = copy(12_345) { after -> all.filter { it.id > after }.take(5_000) }
        assertEquals(null, error)
        assertEquals((1L..12_345L).toList(), stored)
        assertEquals("Track ohne Punkte", emptyList<Long>() to null, copy(0) { emptyList() })
    }

    /** Falsch sortierter Index: dieselbe Seite kommt immer wieder, rückwärts sortiert. */
    @Test
    fun pagingStopsWhenIdsDoNotGrow() {
        assertEquals(emptyList<Long>() to RestoreError.BROKEN, copy(20) { points(20L downTo 1L) })
        val samePage = copy(20) { points(1L..5L) }
        assertEquals(RestoreError.BROKEN, samePage.second)
        assertEquals("die zweite, gleiche Seite wird nicht gespeichert", (1L..5L).toList(), samePage.first)
        assertEquals("doppelte Id in einer Seite", RestoreError.BROKEN, copy(3) { points(listOf(1L, 1L, 2L)) }.second)
    }

    @Test
    fun pagingChecksTheNumberOfPoints() {
        fun pages(n: Long) = { after: Long -> points(1L..n).filter { it.id > after }.take(2) }
        assertEquals("zu wenige: es ginge still etwas verloren", RestoreError.BROKEN, copy(6, pages(5)).second)
        val tooMany = copy(3, pages(9))
        assertEquals(RestoreError.BROKEN, tooMany.second)
        assertEquals("zu viele: Abbruch vor dem Speichern", listOf(1L, 2L), tooMany.first)
    }

    @Test
    fun rowLimitsCoverEveryTable() {
        for (table in listOf("folder", "track", "point")) {
            assertEquals(table, null, RestoreRules.checkRows(table, 200_000))
            assertEquals(table, RestoreError.TOO_LARGE, RestoreRules.checkRows(table, 200_001))
        }
        assertEquals(null, RestoreRules.checkRows("track_point", 5_000_000))
        assertEquals(RestoreError.TOO_LARGE, RestoreRules.checkRows("track_point", 5_000_001))
    }

    @Test
    fun textLimitCountsAllTables() {
        assertEquals(null, RestoreRules.checkTexts(listOf(16_000_000, 16_000_000)))
        assertEquals("zusammen zu groß", RestoreError.TOO_LARGE, RestoreRules.checkTexts(listOf(16_000_000, 16_000_001)))
        assertEquals(null, RestoreRules.checkTexts(emptyList()))
    }

    private data class DbObject(val type: String, val name: String, val sql: String)

    private fun List<DbObject>.names() = mapTo(mutableSetOf()) { it.name }

    /** Von SQLite selbst abgelegte Definitionen: angelegt mit Schema x, migriert auf Schema y (auch nach VACUUM INTO gleich). */
    private val ownSchemas: Map<Pair<Int, Int>, List<DbObject>> =
        File("src/test/java/de/ctreitges/locuscraft/backup/own-schemas.tsv").readLines().map { it.split('\t') }
            .groupBy({ it[0].toInt() to it[1].toInt() }) { DbObject(it[2], it[3], it[4]) }

    @Test
    fun ownSchemasAreAllowed() {
        assertEquals("Schemas 1 bis 5, frisch und migriert", 15, ownSchemas.size)
        for ((path, objects) in ownSchemas) {
            val rejected = objects.filterNot { RestoreRules.isKnownObject(path.second, it.type, it.name, it.sql) }
            assertEquals("eigene Sicherung abgelehnt, Schema $path", emptyList<DbObject>(), rejected)
            assertTrue("Schema $path", RestoreRules.isComplete(path.second, objects.names()))
        }
    }

    /** Wird rot, sobald es ein neues Schema gibt, das [RestoreRules] nicht kennt: Sonst wären neue Sicherungen nicht einspielbar. */
    @Test
    fun everyExportedSchemaIsAllowed() {
        val files = File("schemas").walk().filter { it.extension == "json" }.toList()
        assertTrue("${files.size} Schemas", files.size >= 5)
        for (file in files) {
            val version = file.nameWithoutExtension.toInt()
            var table = ""
            for (line in file.readLines()) {
                Regex("\"tableName\": \"(\\w+)\"").find(line)?.let { table = it.groupValues[1] }
                val create = Regex("\"createSql\": \"(.*)\"").find(line)?.groupValues?.get(1) ?: continue
                val sql = create.replace("\${TABLE_NAME}", table).replace("IF NOT EXISTS ", "")
                val name = sql.substringAfter('`').substringBefore('`')
                val type = if ("INDEX" in sql.substringBefore('`')) "index" else "table"
                assertTrue("Schema $version: $sql", RestoreRules.isKnownObject(version, type, name, sql))
            }
        }
    }

    /** Richtiger Name, aber andere Schlüssel oder Spalten: Damit ließen sich Trackpunkte vervielfachen. */
    @Test
    fun ownTablesWithOtherKeysOrColumnsAreRejected() {
        val key = "INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL"
        val changes = listOf<Pair<String, (String) -> String>>(
            "ohne Primärschlüssel" to { it.replace(key, "INTEGER NOT NULL") },
            "WITHOUT ROWID" to { it.replace(key, "INTEGER NOT NULL").removeSuffix(")") + ", PRIMARY KEY(`name`)) WITHOUT ROWID" },
            "Schlüssel als INT" to { it.replace(key, "INT PRIMARY KEY NOT NULL") },
            "Schlüssel absteigend" to { it.replace(key, "INTEGER PRIMARY KEY DESC NOT NULL") },
            "zusätzliche Spalte" to { it.replace(key, "$key, `boese` BLOB") },
            "Spalte ohne NOT NULL" to { it.replaceFirst("INTEGER NOT NULL", "INTEGER").replaceFirst("TEXT NOT NULL", "TEXT") },
            "eindeutige Spalte" to { it.replaceFirst("TEXT NOT NULL", "TEXT NOT NULL UNIQUE").replaceFirst("`lat` REAL NOT NULL", "`lat` REAL NOT NULL UNIQUE") },
            "Vorgabewert als Ausdruck" to { it.replaceFirst("NOT NULL,", "NOT NULL DEFAULT (randomblob(900000000)),") },
            "STRICT" to { "$it STRICT" },
        )
        val accepted = mutableListOf<String>()
        for ((path, objects) in ownSchemas) {
            for (table in objects.filter { it.name in RestoreRules.COUNTED_TABLES }) {
                for ((label, change) in changes) {
                    val sql = change(table.sql)
                    assertNotEquals("$label ändert nichts an ${table.name}", table.sql, sql)
                    if (RestoreRules.isKnownObject(path.second, "table", table.name, sql)) accepted += "$path ${table.name}: $label"
                }
            }
        }
        assertEquals("fälschlich erlaubt", emptyList<String>(), accepted)
    }

    /** Die Definition muss zur Version der Datei passen; Room vergleicht bei Version 5 nur einen Hash aus der Datei. */
    @Test
    fun definitionsOfOtherVersionsAreRejected() {
        val old = ownSchemas.getValue(1 to 1).single { it.name == "track" }
        val now = ownSchemas.getValue(5 to 5).single { it.name == "track" }
        assertFalse("Schema 1 in Version 5", RestoreRules.isKnownObject(5, "table", "track", old.sql))
        assertFalse("Schema 5 in Version 1", RestoreRules.isKnownObject(1, "table", "track", now.sql))
        assertFalse("point gibt es erst ab 3", RestoreRules.isKnownObject(2, "table", "point", ownSchemas.getValue(3 to 3).single { it.name == "point" }.sql))
    }

    @Test
    fun missingTablesAndIndexesAreRejected() {
        val names = ownSchemas.getValue(5 to 5).names()
        for (name in names - setOf("android_metadata", "sqlite_sequence", "room_master_table")) {
            assertFalse("ohne $name", RestoreRules.isComplete(5, names - name))
        }
        assertFalse(RestoreRules.isComplete(5, emptySet()))
    }

    private fun track(id: Long, points: Int) = StockTrack(TrackEntity(id = id, name = "T", startedAtMillis = id), points)

    /** 5 000 Punkte in der Datei, 200 Tracks mit derselben Id: früher kamen 1 000 000 Punkte in die Bibliothek. */
    @Test
    fun trackPointsAreNotMultiplied() {
        val file = points(1L..5_000L)
        val backup = LibraryStock(emptyList(), List(200) { track(1, 5_000) }, emptyList())
        var stored = 0
        val error = RestoreRules.checkTracks(backup.tracks)
        if (error == null) {
            for (t in RestorePlanner.plan(LibraryStock(emptyList(), emptyList(), emptyList()), backup).newTracks) {
                runBlocking { RestoreRules.copyPages(t.pointCount, { after -> file.filter { it.id > after } }) { stored += it.size } }
            }
        }
        assertEquals("gespeicherte Punkte", 0, stored)
        assertEquals(RestoreError.BROKEN, error)
    }

    @Test
    fun trackPointsAreLimitedOverAllTracks() {
        assertEquals(null, RestoreRules.checkTracks(emptyList()))
        assertEquals(null, RestoreRules.checkTracks(listOf(track(1, 2_500_000), track(2, 2_500_000))))
        assertEquals(RestoreError.TOO_LARGE, RestoreRules.checkTracks(listOf(track(1, 2_500_000), track(2, 2_500_001))))
        assertEquals("kein Überlauf", RestoreError.TOO_LARGE, RestoreRules.checkTracks(listOf(track(1, Int.MAX_VALUE), track(2, Int.MAX_VALUE), track(3, 2))))
    }

    @Test
    fun trackPointsWithoutTrackAreLimited() {
        assertEquals(null, RestoreRules.checkOrphans(0))
        assertEquals("einzelne Reste stören nicht", null, RestoreRules.checkOrphans(200_000))
        assertEquals(RestoreError.BROKEN, RestoreRules.checkOrphans(200_001))
    }

    @Test
    fun onlyOwnTablesAndIndexesAreAllowed() {
        val foreign = listOf(
            Triple("table", "boese", "CREATE  VIRTUAL TABLE boese USING fts4(a)"),
            Triple("table", "boese", "CREATE/**/VIRTUAL TABLE boese USING fts4(a)"),
            Triple("table", "folder", "CREATE VIRTUAL TABLE folder USING fts4(name)"),
            Triple("table", "folder", "create\tvirtual table folder using fts4(name)"),
            Triple("table", "boese", "CREATE TABLE boese (a)"),
            Triple("table", "folder", "CREATE TABLE boese (a)"),
            Triple("table", "FOLDER", "CREATE TABLE FOLDER (a)"),
            Triple("table", "folder", "CREATE VIEW folder AS SELECT 1"),
            Triple("table", "point", "CREATE TABLE `point` (`id` INTEGER, `note` TEXT GENERATED ALWAYS AS (hex(zeroblob(400000000))))"),
            Triple("table", "point", "CREATE TABLE `point` (`id` INTEGER, `note` TEXT as(hex(zeroblob(9))))"),
            Triple("table", "point", "CREATE TABLE `point` (`id` INTEGER, CHECK(randomblob(900000000) > 1))"),
            Triple("trigger", "folder", "CREATE TRIGGER folder AFTER INSERT ON track BEGIN DELETE FROM point; END"),
            Triple("view", "folder", "CREATE VIEW folder AS SELECT 1"),
            Triple("index", "boese", "CREATE INDEX boese ON track (name)"),
            Triple("index", "index_folder_name", "CREATE INDEX index_folder_name ON folder (hex(zeroblob(400000000)))"),
            Triple("index", "index_folder_name", "CREATE INDEX index_folder_name ON folder (name) WHERE id > 5"),
            Triple("index", "sqlite_autoindex_track_1", null),
            Triple("table", "folder", null),
            Triple(null, null, null),
        )
        val accepted = foreign.filter { (type, name, sql) -> (1..5).any { RestoreRules.isKnownObject(it, type, name, sql) } }
        assertEquals("fälschlich erlaubt", emptyList<Any>(), accepted)
    }

    @Test
    fun missingPhotosAreCopiedAgainAndFailuresCounted() {
        val kept = tmp.newFile("kept.jpg").apply { writeText("schon da") }
        val source = tmp.newFile("source.jpg").apply { writeText("Bild") }
        val gone = File(tmp.root, "gone.jpg")
        val lost = File(tmp.root, "lost.jpg")
        val failed = RestoreRules.copyMissingPhotos(
            mapOf("a" to kept, "b" to gone, "c" to lost),
            mapOf("a" to source, "b" to source, "c" to File(tmp.root, "fehlt.jpg")),
        )
        assertEquals("ein Foto ließ sich nicht nachkopieren", 1, failed)
        assertEquals("schon da", kept.readText())
        assertArrayEquals(source.readBytes(), gone.readBytes())
        assertFalse(lost.exists())
    }
}
