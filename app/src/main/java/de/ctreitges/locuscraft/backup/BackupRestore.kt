package de.ctreitges.locuscraft.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.util.Log
import de.ctreitges.locuscraft.io.PointPhotos
import de.ctreitges.locuscraft.library.AppDatabase
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.points.PhotoRules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Locale

/** Geprüfte Sicherung, bereit zum Einspielen; [preview] und [created] (ISO-Zeit aus `info.txt`) für die Vorschau. */
class OpenedBackup internal constructor(
    val preview: RestorePreview,
    val created: String?,
    internal val database: File,
    internal val photos: Map<String, File>,
    internal val stock: LibraryStock,
)

sealed interface RestoreOpen {
    data class Ready(val backup: OpenedBackup) : RestoreOpen

    data class Failed(val error: RestoreError) : RestoreOpen
}

sealed interface RestoreResult {
    /**
     * Zahlen des wirklich Eingespielten (können von der Vorschau abweichen, wenn sich inzwischen etwas geändert hat).
     * [failedPhotos] = Fotos, deren Punkt eingespielt ist, die aber nicht gespeichert werden konnten.
     */
    data class Done(val added: RestorePreview, val failedPhotos: Int = 0) : RestoreResult

    data class Failed(val error: RestoreError) : RestoreResult
}

/**
 * Spielt eine Sicherung ein: [open] prüft und zeigt, was neu wäre, [restore] ergänzt es, [discard] räumt auf (auch nach
 * [restore]). Dünne Schicht über [RestoreZip] und [RestorePlanner]. Die Datei gilt als fremd (Bedrohungsmodell S1–S10):
 * gearbeitet wird auf einer Kopie im eigenen Cache-Ordner [workDir], ältere Stände werden nur dort migriert.
 */
class BackupRestore(
    private val context: Context,
    private val db: AppDatabase,
    private val workDir: File = File(context.cacheDir, WORK_DIR),
    /** Ziel eines Fotos im App-Speicher (PointPhotos.file; null = fremder Name). */
    private val photoFile: (String) -> File? = PointPhotos(context)::file,
    private val freeSpace: () -> Long = { workDir.usableSpace },
) {
    /** Datei aus der Dateiauswahl des Systems. */
    suspend fun open(uri: Uri): RestoreOpen =
        open { context.contentResolver.openInputStream(uri) ?: throw IOException("nicht lesbar") }

    suspend fun open(source: () -> InputStream): RestoreOpen = withContext(Dispatchers.IO) {
        val job = currentCoroutineContext()
        var ready = false
        try {
            clear(workDir)
            workDir.mkdirs()
            val unpacked = source().use {
                RestoreZip.unpack(it.buffered(), workDir, BackupMaker.SCHEMA_VERSION, freeSpace) { job.ensureActive() }
            }
            val stock = readStock(unpacked.database)
            job.ensureActive()
            val preview = RestorePlanner.plan(db.libraryDao().stock(), stock).preview
            ready = true
            RestoreOpen.Ready(OpenedBackup(preview, unpacked.info["created"], unpacked.database, unpacked.photos, stock))
        } catch (e: CancellationException) {
            throw e
        } catch (e: RestoreException) {
            Log.w(TAG, "Sicherung abgelehnt: ${e.message}")
            RestoreOpen.Failed(e.error)
        } catch (e: Exception) { // IOException, SecurityException des Dateianbieters
            Log.w(TAG, "Sicherung nicht lesbar", e)
            RestoreOpen.Failed(RestoreError.READ_FAILED)
        } finally {
            if (!ready) clear(workDir)
        }
    }

    /**
     * Ergänzt alles in einer Transaktion. Abbruch wirkt zwischen zwei Seiten Trackpunkte und rollt alles zurück; nach
     * dem Festschreiben wird nicht mehr abgebrochen, damit Fotos und Datenbank zusammenpassen.
     */
    suspend fun restore(backup: OpenedBackup): RestoreResult {
        val job = currentCoroutineContext()
        val taken = mutableMapOf<String, File>() // Name in der Sicherung → neue Datei
        return withContext(NonCancellable + Dispatchers.IO) {
            try {
                val added = openReadOnly(backup.database).use { copy ->
                    db.libraryDao().restoreAll(
                        backup.stock,
                        pointsAfter = { trackId, pointId ->
                            job.ensureActive()
                            pointsAfter(copy, trackId, pointId)
                        },
                        takePhoto = { name ->
                            job.ensureActive()
                            if (name in taken) null else takePhoto(backup, name) { taken[name] = it }
                        },
                    )
                }
                // Das Aufräumen verwaister Fotos beim Drehen des Handys kennt die neuen Punkte erst ab jetzt.
                val failedPhotos = RestoreRules.copyMissingPhotos(taken, backup.photos)
                if (failedPhotos > 0) Log.w(TAG, "$failedPhotos Fotos nicht gespeichert")
                Log.i(TAG, "Eingespielt: $added, Fotos ${taken.size - failedPhotos}")
                RestoreResult.Done(added, failedPhotos)
            } catch (e: Exception) {
                taken.values.forEach { it.delete() }
                if (e is CancellationException) throw e
                Log.w(TAG, "Einspielen gescheitert, nichts geändert", e)
                RestoreResult.Failed((e as? RestoreException)?.error ?: RestoreError.WRITE_FAILED)
            }
        }
    }

    /** Kopie und Fotos im Cache löschen. */
    suspend fun discard() = clear(workDir)

    /** Neuer Name, nie überschreiben; [created] merkt sich die Datei vor dem Schreiben (Aufräumen bei Fehler). */
    private fun takePhoto(backup: OpenedBackup, name: String, created: (File) -> Unit): String? {
        val source = backup.photos[name]?.takeIf(::isJpeg) ?: return null
        val newName = PhotoRules.newName()
        val target = photoFile(newName) ?: return null
        created(target)
        target.parentFile?.mkdirs()
        source.copyTo(target)
        return newName
    }

    private fun isJpeg(file: File): Boolean {
        val head = file.inputStream().use { it.readNBytes(JPEG_MAGIC.size) }
        return head.contentEquals(JPEG_MAGIC)
    }

    /** Prüft die Kopie, hebt sie auf das heutige Schema und liest sie. Jeder Fehler darin heißt: Sicherung kaputt. */
    private suspend fun readStock(file: File): LibraryStock = try {
        openReadOnly(file).use(::checkDatabase)
        val copy = AppDatabase.build(context, file.path)
        val stock = try {
            // Öffnet und migriert die Kopie. Nicht stock(): das zählt im Index, dessen Inhalt quick_check nicht prüft.
            val library = copy.libraryDao()
            LibraryStock(library.allFolders(), library.allSavedTracks().map { StockTrack(it, 0) }, library.allPoints())
        } finally {
            copy.close()
        }
        // Zählen wie beim Einspielen gelesen wird: ohne unsinnige Trackpunkte.
        val (counts, unsaved) = openReadOnly(file).use {
            pointCounts(it) to it.number("SELECT COUNT(*) FROM track WHERE state IS NOT 'SAVED'").toInt()
        }
        val tracks = stock.tracks.map { it.copy(pointCount = counts[it.track.id] ?: 0) }
        RestoreRules.checkTracks(tracks)?.let { throw RestoreException(it, "Trackpunkte aller Tracks") }
        stock.copy(tracks = tracks, unsavedTracks = unsaved)
    } catch (e: CancellationException) {
        throw e
    } catch (e: RestoreException) {
        throw e
    } catch (e: Exception) { // SQLiteException, IllegalStateException (Room: Schema passt nicht), unbekannte Enum-Werte
        throw RestoreException(RestoreError.BROKEN, "Datenbank", e)
    }

    /** Reihenfolge wichtig: erst wenn nur bekannte Tabellen da sind, liest `quick_check` und danach das Zählen darin. */
    private fun checkDatabase(copy: SQLiteDatabase) {
        val version = copy.number("PRAGMA user_version")
        RestoreZip.checkSchema(version, BackupMaker.SCHEMA_VERSION)?.let { throw RestoreException(it, "user_version") }
        val names = mutableSetOf<String>()
        copy.rawQuery("SELECT type, name, sql FROM sqlite_master", null).use { c ->
            while (c.moveToNext()) {
                if (!RestoreRules.isKnownObject(version.toInt(), c.getString(0), c.getString(1), c.getString(2))) {
                    throw RestoreException(RestoreError.BROKEN, "fremde Datenbank-Objekte")
                }
                names += c.getString(1)
            }
        }
        if (!RestoreRules.isComplete(version.toInt(), names)) throw RestoreException(RestoreError.BROKEN, "Tabelle oder Index fehlt")
        val check = copy.rawQuery("PRAGMA quick_check(1)", null).use { if (it.moveToFirst()) it.getString(0) else "" }
        if (check != "ok") throw RestoreException(RestoreError.BROKEN, "quick_check")
        // NOT INDEXED: quick_check vergleicht Index und Tabelle nicht, gezählt wird deshalb in der Tabelle.
        for (table in RestoreRules.COUNTED_TABLES.filter { it in names }) {
            RestoreRules.checkRows(table, copy.number("SELECT COUNT(*) FROM `$table` NOT INDEXED"))
                ?.let { throw RestoreException(it, table) }
        }
        RestoreRules.checkOrphans(copy.number(ORPHANS))?.let { throw RestoreException(it, "Trackpunkte ohne Track") }
        val texts = RestoreRules.TEXT_COLUMNS.filterKeys { it in names }.map { (table, columns) -> textBytes(copy, table, columns) }
        RestoreRules.checkTexts(texts)?.let { throw RestoreException(it, "Texte") }
    }

    /** Bytes statt `length(text)`: das hört beim ersten Nullzeichen auf. */
    private fun textBytes(copy: SQLiteDatabase, table: String, columns: List<String>): Long {
        val present = copy.rawQuery("PRAGMA table_info(`$table`)", null).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(1).lowercase(Locale.ROOT)) }
        }
        val sum = columns.filter { it.lowercase(Locale.ROOT) in present }
            .joinToString(" + ") { "COALESCE(SUM(LENGTH(CAST(`$it` AS BLOB))), 0)" }
        return if (sum.isEmpty()) 0 else copy.number("SELECT $sum FROM `$table` NOT INDEXED")
    }

    private fun pointCounts(copy: SQLiteDatabase): Map<Long, Int> =
        copy.rawQuery("SELECT trackId, COUNT(*) FROM track_point NOT INDEXED WHERE $USABLE GROUP BY trackId", null).use { c ->
            buildMap { while (c.moveToNext()) put(c.getLong(0), c.getInt(1)) }
        }

    private fun pointsAfter(copy: SQLiteDatabase, trackId: Long, pointId: Long): List<TrackPointEntity> =
        copy.rawQuery(
            "SELECT id, lat, lon, timeMillis, altitudeM, segment FROM track_point " +
                "WHERE trackId = $trackId AND id > $pointId AND $USABLE ORDER BY id LIMIT $PAGE",
            null,
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        TrackPointEntity(
                            id = c.getLong(0), trackId = trackId, lat = c.getDouble(1), lon = c.getDouble(2), timeMillis = c.getLong(3),
                            altitudeM = if (c.isNull(4)) null else c.getDouble(4).takeIf { it.isFinite() },
                            segment = c.getInt(5),
                        ),
                    )
                }
            }
        }

    private fun openReadOnly(file: File): SQLiteDatabase =
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)

    private fun SQLiteDatabase.number(sql: String): Long = rawQuery(sql, null).use { it.moveToFirst(); it.getLong(0) }

    companion object {
        private const val TAG = "TrailScoutRestore"

        /** Eigener Ordner: der Ordner der Sicherung ([BackupRunner.WORK_DIR]) wird bei jedem Anlegen geleert. */
        const val WORK_DIR = "restore"

        /** Nur die ausgepackte Kopie; Sicherungen des Nutzers liegen nie in [workDir]. */
        internal suspend fun clear(workDir: File) {
            withContext(NonCancellable + Dispatchers.IO) { workDir.deleteRecursively() }
        }

        private const val PAGE = 5_000
        private const val ORPHANS = "SELECT COUNT(*) FROM track_point NOT INDEXED " +
            "WHERE NOT EXISTS (SELECT 1 FROM track WHERE track.id = track_point.trackId)"
        private const val USABLE = "lat BETWEEN -90 AND 90 AND lon BETWEEN -180 AND 180 AND " +
            "timeMillis BETWEEN -${RestorePlanner.MAX_TIME_MILLIS} AND ${RestorePlanner.MAX_TIME_MILLIS}"
        private val JPEG_MAGIC = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
    }
}
