package de.ctreitges.locuscraft.backup

import de.ctreitges.locuscraft.library.TrackPointEntity
import java.io.File
import java.io.IOException

/**
 * Regeln für die Datenbank einer fremden Sicherung, ohne Android (Bedrohungsmodell S4, S7, S8). [BackupRestore] fragt
 * die Werte ab und wendet sie an, bevor Room die Datei öffnet.
 */
object RestoreRules {
    const val MAX_ROWS = 200_000L

    /** Über 4 000 Stunden Aufzeichnung: ein Punkt entsteht frühestens alle 2 bis 3 s (RecordingProfile). */
    const val MAX_TRACK_POINTS = 5_000_000L

    /** Alle Texte zusammen; Room hält sie beim Vergleichen gleichzeitig im Speicher. */
    const val MAX_TEXT_BYTES = 32_000_000L

    /** Tabellen mit Mengengrenze; folder und point fehlen in Schema 1. */
    val COUNTED_TABLES = listOf("folder", "track", "point", "track_point")

    /** Textspalten, die Room oder Android ganz in den Speicher lädt; ältere Schemas haben nicht alle. */
    val TEXT_COLUMNS = mapOf(
        "folder" to listOf("name"),
        "track" to listOf("name", "description", "activity", "state", "kind"),
        "point" to listOf("name", "symbol", "note", "photo"),
        "room_master_table" to listOf("identity_hash"),
        "android_metadata" to listOf("locale"),
    )

    /** Spalte wie im Room-Schema, vorhanden ab Schema [since]; eine Migration hängt sie mit Vorgabewert [default] an. */
    private class Column(val sql: String, val since: Int = 1, val default: String? = null)

    private class Table(val name: String, val since: Int, val columns: List<Column>, val foreignKey: String = "") {
        /** Alle Definitionen, die SQLite in [version] ablegt: die Tabelle entstand in einem Schema bis dahin und wurde migriert. */
        fun definitions(version: Int): Set<String> = (since..version).mapTo(mutableSetOf()) { created ->
            columns.filter { it.since <= version }.joinToString(", ", "CREATE TABLE `$name` (", "$foreignKey)") {
                it.sql + if (it.default != null && it.since > created) " DEFAULT ${it.default}" else ""
            }
        }
    }

    private const val ID = "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL"

    private fun foreignKey(column: String, table: String) =
        ", FOREIGN KEY(`$column`) REFERENCES `$table`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE "

    /** Alle Schemas der App (app/schemas, Migrations.kt). Ein neues Schema gehört auch hierher, sonst lehnt die App ihre eigenen Sicherungen ab. */
    private val TABLES = listOf(
        Table("folder", since = 2, listOf(Column(ID), Column("`name` TEXT NOT NULL"), Column("`visible` INTEGER NOT NULL", 3, "1"))),
        Table(
            "track", since = 1,
            listOf(
                Column(ID),
                Column("`name` TEXT NOT NULL"),
                Column("`startedAtMillis` INTEGER NOT NULL"),
                Column("`description` TEXT NOT NULL", 2, "''"),
                Column("`activity` TEXT NOT NULL", 2, "'WALK'"),
                Column("`state` TEXT NOT NULL", 2, "'SAVED'"),
                Column("`folderId` INTEGER", 2),
                Column("`activeMillis` INTEGER NOT NULL", 2, "0"),
                Column("`resumedAtMillis` INTEGER", 2),
                Column("`endedAtMillis` INTEGER", 2),
                Column("`visible` INTEGER NOT NULL", 3, "1"),
                Column("`kind` TEXT NOT NULL", 4, "'TRACK'"),
                Column("`plannedDurationS` INTEGER", 4),
                Column("`plannedAscentM` INTEGER", 4),
            ),
        ),
        Table(
            "track_point", since = 1,
            listOf(
                Column(ID),
                Column("`trackId` INTEGER NOT NULL"),
                Column("`lat` REAL NOT NULL"),
                Column("`lon` REAL NOT NULL"),
                Column("`timeMillis` INTEGER NOT NULL"),
                Column("`altitudeM` REAL"),
                Column("`segment` INTEGER NOT NULL", 2, "0"),
            ),
            foreignKey("trackId", "track"),
        ),
        Table(
            "point", since = 3,
            listOf(
                Column(ID),
                Column("`name` TEXT NOT NULL"),
                Column("`lat` REAL NOT NULL"),
                Column("`lon` REAL NOT NULL"),
                Column("`symbol` TEXT NOT NULL"),
                Column("`note` TEXT NOT NULL"),
                Column("`folderId` INTEGER"),
                Column("`visible` INTEGER NOT NULL"),
                Column("`createdAtMillis` INTEGER NOT NULL"),
                Column("`photo` TEXT", 5),
            ),
            foreignKey("folderId", "folder"),
        ),
    )

    private class Index(val name: String, val since: Int, val sql: String)

    private val INDEXES = listOf(
        Index("index_folder_name", 2, "CREATE UNIQUE INDEX `index_folder_name` ON `folder` (`name`)"),
        Index("index_track_point_trackId", 1, "CREATE INDEX `index_track_point_trackId` ON `track_point` (`trackId`)"),
        Index("index_point_folderId", 3, "CREATE INDEX `index_point_folderId` ON `point` (`folderId`)"),
    )

    /** Verwaltungstabellen von Room, Android und SQLite; sie dürfen fehlen. */
    private val SYSTEM_TABLES = mapOf(
        "room_master_table" to "CREATE TABLE room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)",
        "android_metadata" to "CREATE TABLE android_metadata (locale TEXT)",
        "sqlite_sequence" to "CREATE TABLE sqlite_sequence(name,seq)",
    )

    /**
     * Eine Zeile aus `sqlite_master` einer Datei mit Schema [version]: Die ganze Definition muss Zeichen für Zeichen eine
     * eigene sein. Ohne Primärschlüssel wären z. B. doppelte Track-Ids möglich, und Room merkt das nicht: Es vergleicht
     * bei der heutigen Version nur einen Hash, der in der Datei selbst steht.
     */
    fun isKnownObject(version: Int, type: String?, name: String?, sql: String?): Boolean = when {
        name == null || sql == null -> false
        type == "table" -> sql == SYSTEM_TABLES[name] || TABLES.any { it.name == name && sql in it.definitions(version) }
        type == "index" -> INDEXES.any { it.name == name && it.since <= version && it.sql == sql }
        else -> false
    }

    /** Sind alle eigenen Tabellen und Indizes des Schemas [version] unter [names]? */
    fun isComplete(version: Int, names: Set<String>): Boolean =
        TABLES.all { it.since > version || it.name in names } && INDEXES.all { it.since > version || it.name in names }

    /**
     * [trackPoints] = Trackpunkte ohne Track. Die App legt keine an (Fremdschlüssel); einzelne Reste stören nicht, aber
     * jede fremde Track-Id kostet beim Zählen Speicher.
     */
    fun checkOrphans(trackPoints: Long): RestoreError? = if (trackPoints > MAX_ROWS) RestoreError.BROKEN else null

    /**
     * Zweite Schranke vor Vorschau und Schreiben: Geschrieben wird je Track, also zählt die Summe über alle Tracks,
     * nicht nur die Zahl der Zeilen in der Datei.
     */
    fun checkTracks(tracks: List<StockTrack>): RestoreError? = when {
        tracks.sumOf { it.pointCount.toLong() } > MAX_TRACK_POINTS -> RestoreError.TOO_LARGE
        tracks.distinctBy { it.track.id }.size != tracks.size -> RestoreError.BROKEN
        else -> null
    }

    fun checkRows(table: String, rows: Long): RestoreError? =
        if (rows > (if (table == "track_point") MAX_TRACK_POINTS else MAX_ROWS)) RestoreError.TOO_LARGE else null

    fun checkTexts(bytesPerTable: List<Long>): RestoreError? =
        if (bytesPerTable.sum() > MAX_TEXT_BYTES) RestoreError.TOO_LARGE else null

    /**
     * Überträgt die Trackpunkte eines Tracks seitenweise: [pageAfter] liefert die nächsten nach einer Punkt-Id (leer =
     * fertig), [store] speichert sie. Wächst die Id nicht (falsch sortierter Index) oder passt die Zahl nicht zu
     * [expected] aus der Vorschau, ist die Sicherung kaputt; der Aufrufer rollt dann alles zurück.
     */
    suspend fun copyPages(
        expected: Int,
        pageAfter: (pointId: Long) -> List<TrackPointEntity>,
        store: suspend (List<TrackPointEntity>) -> Unit,
    ) {
        var last = Long.MIN_VALUE
        var copied = 0
        while (true) {
            val page = pageAfter(last)
            if (page.isEmpty()) break
            for (point in page) {
                if (point.id <= last) throw RestoreException(RestoreError.BROKEN, "Reihenfolge der Trackpunkte")
                last = point.id
            }
            copied += page.size
            if (copied > expected) break
            store(page)
        }
        if (copied != expected) throw RestoreException(RestoreError.BROKEN, "Zahl der Trackpunkte")
    }

    /**
     * Kopiert übernommene Fotos noch einmal, deren Datei inzwischen fehlt ([taken]: Name in der Sicherung → neue Datei).
     * Liefert, wie viele auch danach fehlen; ein halb geschriebenes Foto bleibt nicht liegen.
     */
    fun copyMissingPhotos(taken: Map<String, File>, sources: Map<String, File>): Int =
        taken.count { (name, file) ->
            if (file.isFile) return@count false
            try {
                (sources[name] ?: throw IOException("Foto fehlt")).copyTo(file)
                false
            } catch (e: IOException) {
                file.delete()
                true
            }
        }
}
