package de.ctreitges.locuscraft.backup

import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackState
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

/** Namen in der Sicherungs-ZIP, gemeinsam für das Anlegen ([BackupLayout]) und das Einspielen ([RestoreZip]). */
object BackupFormat {
    const val DB_ENTRY = "locuscraft.db"
    const val INFO_ENTRY = "info.txt"
    const val SUMS_ENTRY = "SHA256SUMS"
    const val PHOTO_DIR = "photos"
    const val FORMAT = "trailscout-backup-1"
    const val FORMAT_PREFIX = "trailscout-backup-"
}

/**
 * Warum eine Sicherung nicht eingespielt wurde. NOT_A_BACKUP: andere Datei; BROKEN: beschädigt oder unvollständig;
 * UNSAFE: Pfade, die aus dem Ordner ausbrechen; TOO_LARGE: über den Grenzen; NEWER_VERSION: aus einer neueren App;
 * NO_SPACE: zu wenig freier Speicher; READ_FAILED: Datei nicht lesbar; WRITE_FAILED: Bibliothek nicht beschreibbar.
 * In jedem Fall ist die Bibliothek unverändert.
 */
enum class RestoreError { NOT_A_BACKUP, BROKEN, UNSAFE, TOO_LARGE, NEWER_VERSION, NO_SPACE, READ_FAILED, WRITE_FAILED }

class RestoreException(val error: RestoreError, detail: String, cause: Throwable? = null) : IOException("$error: $detail", cause)

/** Grenzen beim Entpacken (Bedrohungsmodell S4); im Test kleiner. */
data class RestoreLimits(
    val databaseBytes: Long = 1_000_000_000,
    val photoBytes: Long = 20_000_000,
    val totalBytes: Long = 8_000_000_000,
    val entries: Int = 100_000,
    /** So viel Speicher bleibt beim Entpacken frei. */
    val reserveBytes: Long = 200_000_000,
)

/** Geprüfte, entpackte Sicherung: Datenbank-Kopie und Fotos (Name aus der Datenbank → Datei) im Arbeitsordner. */
data class UnpackedBackup(val database: File, val photos: Map<String, File>, val info: Map<String, String>)

/**
 * Prüft die gewählte ZIP und entpackt nur, was gebraucht wird: Datenbank und Fotos, unter eigenen Namen. Alle Dateien
 * werden gegen `SHA256SUMS` geprüft. Die Datei gilt als fremd (Bedrohungsmodell S3–S6).
 */
object RestoreZip {
    private const val BUFFER = 64 * 1024
    private const val TEXT_BYTES = 16_000_000L
    private val SQLITE_MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

    /** Wie PhotoRules.isOwnName, mit Ordner davor. */
    private val PHOTO = Regex("^${BackupFormat.PHOTO_DIR}/(pt-[0-9a-f]{32}\\.jpg)$")

    /**
     * Wirft [RestoreException], bei nicht lesbarer Quelle eine andere [IOException]; der Aufrufer leert [dir] danach. [freeSpace] = freier Speicher in Byte,
     * [checkCancelled] läuft je Block und darf werfen.
     */
    fun unpack(
        input: InputStream,
        dir: File,
        supportedSchema: Int,
        freeSpace: () -> Long,
        limits: RestoreLimits = RestoreLimits(),
        checkCancelled: () -> Unit = {},
    ): UnpackedBackup {
        val run = Run(dir, freeSpace, limits, checkCancelled)
        try {
            ZipInputStream(input).use(run::readAll)
        } catch (e: RestoreException) {
            throw e
        } catch (e: ZipException) {
            throw RestoreException(RestoreError.BROKEN, "ZIP", e)
        } catch (e: EOFException) {
            throw RestoreException(RestoreError.BROKEN, "abgeschnitten", e)
        } catch (e: IllegalArgumentException) { // Eintragsname nicht in UTF-8
            throw RestoreException(RestoreError.BROKEN, "Eintragsname", e)
        }
        return run.result(supportedSchema)
    }

    private class Run(val dir: File, val freeSpace: () -> Long, val limits: RestoreLimits, val checkCancelled: () -> Unit) {
        private val sums = mutableMapOf<String, String>()
        private val photos = mutableMapOf<String, File>()
        private var database: File? = null
        private var info: Map<String, String>? = null
        private var listed: Map<String, String>? = null
        private var total = 0L

        fun readAll(zip: ZipInputStream) {
            var entries = 0
            while (true) {
                val entry = zip.nextEntry ?: break
                if (++entries > limits.entries) throw RestoreException(RestoreError.TOO_LARGE, "Einträge")
                if (!isSafePath(entry.name)) throw RestoreException(RestoreError.UNSAFE, "Pfad")
                if (entry.isDirectory) {
                    if (zip.read() >= 0) throw RestoreException(RestoreError.BROKEN, "Ordner mit Inhalt")
                    continue
                }
                read(zip, entry.name)
            }
        }

        private fun read(zip: ZipInputStream, path: String) {
            if (path in sums || (path == BackupFormat.SUMS_ENTRY && listed != null)) {
                throw RestoreException(RestoreError.BROKEN, "doppelter Eintrag")
            }
            val photo = PHOTO.matchEntire(path)?.groupValues?.get(1)
            when {
                path == BackupFormat.SUMS_ENTRY -> listed = parseSums(text(zip, path))
                path == BackupFormat.INFO_ENTRY -> info = parseInfo(text(zip, path))
                path == BackupFormat.DB_ENTRY -> database = File(dir, "restore.db").also { file ->
                    file.outputStream().use { copy(zip, path, limits.databaseBytes, it, toDisk = true) }
                }
                photo != null -> photos[photo] = File(dir, "photo-${photos.size}").also { file ->
                    file.outputStream().use { copy(zip, path, limits.photoBytes, it, toDisk = true) }
                }
                else -> copy(zip, path, limits.totalBytes, null, toDisk = false) // GPX: nur prüfen
            }
        }

        private fun text(zip: ZipInputStream, path: String): String {
            val out = ByteArrayOutputStream()
            copy(zip, path, TEXT_BYTES, out, toDisk = false)
            return out.toString(Charsets.UTF_8.name())
        }

        /** Kopiert einen Eintrag, zählt die wirklich entpackten Bytes und merkt sich die Prüfsumme. */
        private fun copy(zip: ZipInputStream, path: String, limit: Long, out: OutputStream?, toDisk: Boolean) {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(BUFFER)
            var size = 0L
            while (true) {
                val n = zip.read(buffer)
                if (n < 0) break
                checkCancelled()
                size += n
                total += n
                if (size > limit || total > limits.totalBytes) throw RestoreException(RestoreError.TOO_LARGE, "Inhalt")
                if (toDisk && freeSpace() - n < limits.reserveBytes) throw RestoreException(RestoreError.NO_SPACE, "Speicher")
                digest.update(buffer, 0, n)
                out?.write(buffer, 0, n)
            }
            if (path != BackupFormat.SUMS_ENTRY) sums[path] = digest.digest().joinToString("") { "%02x".format(it) }
        }

        fun result(supportedSchema: Int): UnpackedBackup {
            val file = database ?: throw RestoreException(RestoreError.NOT_A_BACKUP, "keine Datenbank")
            // Bricht die Datei vor SHA256SUMS ab, fehlt die Liste: beschädigt, nicht „andere Datei“.
            if (listed != sums) throw RestoreException(RestoreError.BROKEN, "Prüfsummen")
            val values = info ?: throw RestoreException(RestoreError.BROKEN, "${BackupFormat.INFO_ENTRY} fehlt")
            checkInfo(values, supportedSchema)?.let { throw RestoreException(it, "Version") }
            val head = file.inputStream().use { it.readNBytes(SQLITE_MAGIC.size) }
            if (!head.contentEquals(SQLITE_MAGIC)) throw RestoreException(RestoreError.BROKEN, "keine SQLite-Datei")
            return UnpackedBackup(file, photos, values)
        }
    }

    /** Relativer Pfad ohne `..`, `.`, leere Teile, Laufwerk, `\` und Steuerzeichen; ein `/` am Ende = Ordner. */
    fun isSafePath(path: String): Boolean {
        if (path.isEmpty() || path.any { it == '\\' || it == ':' || it.isISOControl() }) return false
        return path.removeSuffix("/").split('/').none { it.isEmpty() || it == "." || it == ".." }
    }

    /** Format und Schema aus `info.txt`; null = passt. */
    fun checkInfo(info: Map<String, String>, supportedSchema: Int): RestoreError? {
        val format = info["format"] ?: return RestoreError.BROKEN
        if (!format.startsWith(BackupFormat.FORMAT_PREFIX)) return RestoreError.NOT_A_BACKUP
        if (format != BackupFormat.FORMAT) return RestoreError.NEWER_VERSION
        return checkSchema(info["db_schema"]?.toLongOrNull() ?: return RestoreError.BROKEN, supportedSchema)
    }

    /** Schema-Version (`db_schema`, `PRAGMA user_version`): älter geht (Migration auf der Kopie), neuer nicht. */
    fun checkSchema(version: Long, supported: Int): RestoreError? = when {
        version < 1 -> RestoreError.BROKEN
        version > supported -> RestoreError.NEWER_VERSION
        else -> null
    }

    private fun parseInfo(text: String): Map<String, String> =
        text.lineSequence().filter { '=' in it }.associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }

    private fun parseSums(text: String): Map<String, String> =
        text.lineSequence().filter { it.isNotBlank() }.associate { it.substringAfter("  ") to it.substringBefore("  ") }
}

/** Ein gespeicherter Track mit der Zahl seiner Trackpunkte (ohne die Punkte zu laden). */
data class StockTrack(val track: TrackEntity, val pointCount: Int)

/**
 * Inhalt einer Bibliothek, der eigenen oder der aus der Sicherung. [unsavedTracks] = nicht gespeicherte Aufzeichnungen
 * der Sicherung, die beim Lesen schon ausgelassen wurden.
 */
data class LibraryStock(
    val folders: List<FolderEntity>,
    val tracks: List<StockTrack>,
    val points: List<PointEntity>,
    val unsavedTracks: Int = 0,
)

/**
 * Was neu dazukommt. Tracks und Punkte tragen noch Id und Ordner-Id der Sicherung; [folderNames] nennt zu dieser
 * Ordner-Id den Namen. Mehr als Einfügen kennt der Plan nicht: Vorhandenes wird nie ersetzt oder gelöscht.
 */
data class RestorePlan(
    val newFolders: List<FolderEntity>,
    val newTracks: List<StockTrack>,
    val newPoints: List<PointEntity>,
    val folderNames: Map<Long, String>,
    val preview: RestorePreview,
)

/**
 * Zahlen für die Vorschau: „12 Tracks, 40 Punkte, davon 3 neu“. [unreadable] = ausgelassen wegen unsinniger Werte,
 * [unsaved] = ausgelassene Aufzeichnungen, die beim Sichern noch nicht gespeichert waren (in [tracks] nicht enthalten).
 */
data class RestorePreview(
    val tracks: Int,
    val points: Int,
    val newTracks: Int,
    val newPoints: Int,
    val newFolders: Int,
    val unreadable: Int,
    val unsaved: Int = 0,
) {
    val nothingNew: Boolean get() = newTracks == 0 && newPoints == 0 && newFolders == 0
}

/** Plant das Ergänzen ohne Android. */
object RestorePlanner {
    const val MAX_TEXT = 10_000

    /** Ende des Jahres 9999; darüber (und spiegelbildlich darunter) scheitert die Anzeige von Datum und Uhrzeit. */
    const val MAX_TIME_MILLIS = 253_402_300_799_999L

    private data class TrackKey(val name: String, val startedAtMillis: Long, val pointCount: Int)

    private data class PointKey(val name: String, val lat: Double, val lon: Double, val createdAtMillis: Long)

    /** Vergleich von Ordnernamen wie SQLite `COLLATE NOCASE` (LibraryDao.folderId): nur A–Z ohne Groß/Klein. */
    fun folderKey(name: String): String = buildString(name.length) {
        for (c in name) append(if (c in 'A'..'Z') c + ('a' - 'A') else c)
    }

    /**
     * Gleich = Track mit gleichem Namen, Startzeit und Punktzahl bzw. Punkt mit gleichem Namen, Lage und Zeit. Gezählt
     * wird je Schlüssel: stehen zwei gleiche in der Sicherung und einer in der Bibliothek, kommt einer dazu.
     */
    fun plan(existing: LibraryStock, backup: LibraryStock): RestorePlan {
        val folders = backup.folders.map { it.copy(name = it.name.take(MAX_TEXT)) }.filter { it.name.isNotBlank() }
        val knownFolders = existing.folders.mapTo(mutableSetOf()) { folderKey(it.name) }
        val newFolders = folders.filter { knownFolders.add(folderKey(it.name)) }

        val saved = backup.tracks.filter { it.track.state == TrackState.SAVED }
        val tracks = saved.filter { usable(it.track) }.map { it.copy(track = clean(it.track)) }
        val knownTracks = Known(existing.tracks.map { key(it) })
        val newTracks = tracks.filterNot { knownTracks.take(key(it)) }

        val points = backup.points.filter { usable(it) }.map { clean(it) }
        val knownPoints = Known(existing.points.map { key(it) })
        val newPoints = points.filterNot { knownPoints.take(key(it)) }

        val unreadable = saved.size - tracks.size + backup.points.size - points.size
        val unsaved = backup.unsavedTracks + backup.tracks.size - saved.size
        return RestorePlan(
            newFolders, newTracks, newPoints, folders.associate { it.id to it.name },
            RestorePreview(tracks.size, points.size, newTracks.size, newPoints.size, newFolders.size, unreadable, unsaved),
        )
    }

    private class Known<K>(keys: List<K>) {
        private val left = keys.groupingBy { it }.eachCount().toMutableMap()

        /** true = schon vorhanden (und damit verbraucht). */
        fun take(key: K): Boolean {
            val n = left[key] ?: return false
            if (n == 1) left.remove(key) else left[key] = n - 1
            return true
        }
    }

    // Gekürzt wie beim Einspielen, damit ein überlanger Name beim zweiten Mal wiedererkannt wird.
    private fun key(t: StockTrack) = TrackKey(t.track.name.take(MAX_TEXT), t.track.startedAtMillis, t.pointCount)

    private fun key(p: PointEntity) = PointKey(p.name.take(MAX_TEXT), p.lat, p.lon, p.createdAtMillis)

    private fun usableTime(millis: Long?) = millis == null || millis in -MAX_TIME_MILLIS..MAX_TIME_MILLIS

    private fun usable(t: TrackEntity) = usableTime(t.startedAtMillis) && usableTime(t.endedAtMillis)

    private fun usable(p: PointEntity) = p.lat in -90.0..90.0 && p.lon in -180.0..180.0 && usableTime(p.createdAtMillis)

    private fun clean(t: TrackEntity) =
        t.copy(name = t.name.take(MAX_TEXT), description = t.description.take(MAX_TEXT), resumedAtMillis = null)

    private fun clean(p: PointEntity) = p.copy(name = p.name.take(MAX_TEXT), note = p.note.take(MAX_TEXT))
}
