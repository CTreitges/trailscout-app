package de.ctreitges.locuscraft.backup

import android.database.sqlite.SQLiteDatabase
import androidx.room3.useWriterConnection
import de.ctreitges.locuscraft.io.GeoFormat
import de.ctreitges.locuscraft.io.GeoLibrary
import de.ctreitges.locuscraft.io.GeoWriter
import de.ctreitges.locuscraft.library.AppDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.time.ZoneId

/** Eine fertige, geprüfte Sicherung im Arbeitsordner der App. */
data class BuiltBackup(val file: File, val counts: BackupLayout.Counts)

/**
 * Baut die Sicherungs-ZIP im eigenen Arbeitsordner [workDir] (App-Cache) und prüft sie, bevor sie den Ordner des
 * Nutzers erreicht. Liest nur: der Datenbank-Abzug entsteht per `VACUUM INTO` (eine konsistente Kopie aus einer
 * Lese-Transaktion, die Original-Datei bleibt unverändert), Tracks und Punkte kommen aus den üblichen Abfragen.
 */
// Context7: Room 3.0 „Direct database connection access“ — useWriterConnection + usePrepared für eigenes SQL.
// SQLite „VACUUM INTO“ (sqlite.org/lang_vacuum.html#vacuuminto): konsistente Kopie in eine neue Datei, Quelle unverändert.
class BackupMaker(
    private val db: AppDatabase,
    private val workDir: File,
    private val appVersion: String,
    /** Foto-Datei zu einem Namen aus der Datenbank (PointPhotos.file; null = fremder Name). */
    private val photoFile: (String) -> File? = { null },
    /** Nur für Tests: läuft zwischen Abzug und GPX-Lesen (simuliert eine Änderung in diesem Moment). */
    private val afterDump: suspend () -> Unit = {},
) {
    /** Abzug und GPX passen nicht zusammen: zwischen beiden wurde gespeichert oder gelöscht. */
    class ChangedDuringBackup(message: String) : IllegalStateException(message)

    /**
     * GPX-Dateien und Abzug entstehen kurz nacheinander. Passen ihre Mengen nicht zusammen (in diesem Moment wurde
     * z. B. eine Aufzeichnung gespeichert), wird die Sicherung einmal neu gebaut; passt es dann wieder nicht, scheitert
     * sie mit [ChangedDuringBackup]. [onProgress] (fertige GPX-Dateien, alle) läuft im IO-Thread.
     */
    suspend fun build(nowMillis: Long, zone: ZoneId, onProgress: (Int, Int) -> Unit = { _, _ -> }): BuiltBackup =
        withContext(Dispatchers.IO) {
            try {
                buildOnce(nowMillis, zone, onProgress)
            } catch (e: ChangedDuringBackup) {
                buildOnce(nowMillis, zone, onProgress) // zweiter und letzter Versuch
            }
        }

    private suspend fun buildOnce(nowMillis: Long, zone: ZoneId, onProgress: (Int, Int) -> Unit): BuiltBackup {
        workDir.mkdirs()
        workDir.listFiles()?.forEach { it.delete() } // Reste einer abgebrochenen Sicherung (nur der eigene Ordner)
        val dump = File(workDir, "dump.db")
        val zipFile = File(workDir, BackupLayout.fileName(nowMillis, zone))
        var ok = false
        try {
            dumpDatabase(dump)
            afterDump()
            val counts = writeZip(zipFile, dump, nowMillis, onProgress)
            val inDump = countsIn(dump)
            if (inDump != counts) throw ChangedDuringBackup("Abzug $inDump, GPX $counts")
            val verified = zipFile.inputStream().buffered().use { BackupCheck.verify(it) }
            check(verified.ok) { "Sicherung fehlerhaft: ${verified.problems.take(3)}" }
            ok = true
            return BuiltBackup(zipFile, counts)
        } finally {
            // Abzug samt Begleitdateien (-wal/-shm vom Zählen) weg; bei Fehler auch die ZIP.
            workDir.listFiles()?.filter { !ok || it != zipFile }?.forEach { it.delete() }
        }
    }

    /** Mengen im Abzug, nur lesend geöffnet; gleiche Regeln wie die Bibliothek (nur gespeicherte Tracks). */
    private fun countsIn(dump: File): BackupLayout.Counts {
        val dumpDb = SQLiteDatabase.openDatabase(dump.path, null, SQLiteDatabase.OPEN_READONLY)
        try {
            fun count(sql: String) = dumpDb.rawQuery(sql, null).use { it.moveToFirst(); it.getInt(0) }
            return BackupLayout.Counts(
                tracks = count("SELECT COUNT(*) FROM track WHERE state = 'SAVED'"),
                trackPoints = count("SELECT COUNT(*) FROM track_point WHERE trackId IN (SELECT id FROM track WHERE state = 'SAVED')"),
                points = count("SELECT COUNT(*) FROM point"),
                folders = count("SELECT COUNT(*) FROM folder"),
            )
        } finally {
            dumpDb.close()
        }
    }

    /** Schreiber-Verbindung: wartet kurz auf eine laufende Schreib-Transaktion; außerhalb jeder Transaktion. */
    private suspend fun dumpDatabase(target: File) {
        db.useWriterConnection { connection ->
            connection.usePrepared("VACUUM INTO ?") { statement ->
                statement.bindText(1, target.absolutePath)
                statement.step()
            }
        }
        check(target.length() > 0) { "Datenbank-Abzug leer" }
    }

    private suspend fun writeZip(zipFile: File, dump: File, nowMillis: Long, onProgress: (Int, Int) -> Unit): BackupLayout.Counts {
        val lib = db.libraryDao()
        val folders = lib.observeFolders().first()
        val tracks = lib.observeSavedTracks().first()
        val points = lib.observePoints().first()
        val entries = BackupLayout.entries(folders, tracks, points)
        var trackPoints = 0
        zipFile.outputStream().buffered().use { out ->
            val zip = BackupZipWriter(out)
            zip.entry(BackupLayout.DB_ENTRY) { o -> dump.inputStream().use { it.copyTo(o) } }
            entries.forEachIndexed { i, entry ->
                val document = when (entry) {
                    is GpxEntry.Track -> {
                        val linePoints = lib.trackPoints(entry.track.id)
                        trackPoints += linePoints.size
                        GeoLibrary.document(entry.track.name, listOf(entry.track to linePoints), emptyList())
                    }
                    is GpxEntry.Points -> GeoLibrary.document(entry.folderName, emptyList(), entry.points, BackupLayout::photoLink)
                }
                zip.entry(entry.path) { GeoWriter.write(document, GeoFormat.GPX, it) }
                onProgress(i + 1, entries.size)
            }
            // Fotos der Punkte (Review PR #33): sonst hätte eine Sicherung nur Dateinamen ohne Bilder.
            for (name in points.mapNotNull { it.photo }.distinct()) {
                val file = photoFile(name)?.takeIf { it.isFile } ?: continue
                zip.entry(BackupLayout.photoEntry(name)) { o -> file.inputStream().use { it.copyTo(o) } }
            }
            val counts = BackupLayout.Counts(tracks.size, trackPoints, points.size, folders.size)
            val info = BackupLayout.info(nowMillis, appVersion, SCHEMA_VERSION, counts)
            zip.entry(BackupLayout.INFO_ENTRY) { it.write(info.toByteArray(Charsets.UTF_8)) }
            zip.finish()
            return counts
        }
    }

    companion object {
        /** Muss zu `@Database(version = …)` passen; prüft ein Test gegen den Abzug (`PRAGMA user_version`). */
        const val SCHEMA_VERSION = 5
    }
}
