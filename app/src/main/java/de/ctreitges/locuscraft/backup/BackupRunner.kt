package de.ctreitges.locuscraft.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.ctreitges.locuscraft.BuildConfig
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.io.PointPhotos
import de.ctreitges.locuscraft.library.AppDatabase
import de.ctreitges.locuscraft.map.MapManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.ZoneId

/** Fortschritt: fertige Dateien von allen; null = noch beim Datenbank-Abzug. */
data class BackupProgress(val done: Int, val total: Int)

/**
 * „Sicherung anlegen“ in den Einstellungen: baut die ZIP ([BackupMaker]) und legt sie sicher im gewählten Ordner ab
 * ([SafeSave]). Eine Verwaltung je App-Prozess; die Sicherung läuft in [MapManager.processScope] weiter, wenn das
 * Handy gedreht wird, und der Knopf bleibt so lange gesperrt. [build] und [folderFor] sind nur für Tests austauschbar.
 */
class BackupRunner internal constructor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val build: suspend (onProgress: (Int, Int) -> Unit) -> BuiltBackup = { onProgress ->
        BackupMaker(AppDatabase.get(context), File(context.cacheDir, WORK_DIR), BuildConfig.VERSION_NAME, PointPhotos(context)::file)
            .build(System.currentTimeMillis(), ZoneId.systemDefault(), onProgress)
    },
    private val folderFor: (Uri) -> SaveFolder = { DocumentFolder(context.contentResolver, it) },
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    var running by mutableStateOf(false)
        private set
    var progress by mutableStateOf<BackupProgress?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    /** Die eben angelegte Sicherung für „Sicherung verschicken“; null = kein Knopf. Übersteht das Drehen wie [message]. */
    var saved by mutableStateOf<SavedBackup?>(null)
        private set
    private var checking = false

    /**
     * Beim Aufbau des Bildschirms. null = neu geöffnet, nicht gedreht: Die Erlaubnis für den Ordner endete mit dem vorigen
     * Bildschirm, auch wenn der Prozess weiterlebt (Aufzeichnung). Die Datei ist noch da, verschicken ginge aber nicht mehr.
     */
    fun restoreState(savedInstanceState: Bundle?) {
        if (savedInstanceState == null) saved = null
    }

    /** [tree] = gewählter Ordner aus der Dateiauswahl; null = abgebrochen. Eine zweite Sicherung startet nicht. */
    fun start(tree: Uri?) {
        if (running) return
        saved = null
        if (tree == null) {
            message = context.getString(R.string.backup_cancelled)
            return
        }
        running = true
        progress = null
        message = null
        scope.launch {
            message = try {
                backUp(tree)
            } finally {
                running = false
                progress = null
            }
        }
    }

    /**
     * „Sicherung verschicken“: Ist die Datei noch da und ganz, öffnet [open] das Teilen-Blatt. Sonst sagt eine Meldung, dass
     * sie fehlt, und der Knopf geht weg. Ein zweiter Tipp während der Prüfung öffnet kein zweites Blatt.
     */
    suspend fun send(open: (Intent) -> Unit) {
        val backup = saved ?: return
        if (checking) return
        checking = true
        val there = try {
            withContext(io) { isThere(backup) }
        } finally {
            checking = false
        }
        if (saved != backup) return // inzwischen läuft eine neue Sicherung
        if (!there) {
            saved = null
            message = context.getString(R.string.backupsend_gone)
            return
        }
        try {
            open(BackupSend.intent(context, backup))
        } catch (e: RuntimeException) { // keine App zum Teilen, Freigabe abgelehnt
            Log.w(TAG, "Sicherung nicht verschickt", e)
            message = context.getString(R.string.share_failed)
        }
    }

    private fun isThere(backup: SavedBackup): Boolean = try {
        val folder = folderFor(backup.tree)
        val id = backup.file.toString()
        val size = folder.describe(id).second
        // 0 oder unbekannt: Cloud-Ordner kennen die Größe oft nicht (SafeSave), dann zählt, ob sich etwas lesen lässt.
        if (size == null || size == 0L) folder.hasContent(id) else size == backup.bytes
    } catch (e: Exception) { // verschoben, gelöscht, Zugriff auf den Ordner erloschen
        Log.w(TAG, "Sicherung nicht mehr da", e)
        false
    }

    /** Liefert die Meldung: gespeichert, Ordner-Problem (mit/ohne liegengebliebene Teil-Datei) oder Bau gescheitert. */
    private suspend fun backUp(tree: Uri): String {
        val started = SystemClock.elapsedRealtime()
        val built = try {
            build { done, total -> progress = BackupProgress(done, total) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Sicherung nicht erstellt", e)
            return context.getString(R.string.backup_failed_build)
        }
        val bytes = built.file.length()
        val file = try {
            withContext(io) { SafeSave.save(folderFor(tree), built.file, built.file.name) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Sicherung nicht gespeichert", e)
            val partLeft = e is SaveFailed && e.partLeft
            return context.getString(if (partLeft) R.string.backup_failed_part_left else R.string.backup_failed)
        } finally {
            built.file.delete()
        }
        saved = SavedBackup(tree, Uri.parse(file.id), file.name, bytes)
        val c = built.counts
        Log.i(TAG, "Sicherung ${file.name}: Tracks ${c.tracks}, Trackpunkte ${c.trackPoints}, Punkte ${c.points}, " +
            "Ordner ${c.folders}, ${SystemClock.elapsedRealtime() - started} ms")
        return context.getString(R.string.backup_saved, file.name, c.tracks, c.points)
    }

    companion object {
        private const val TAG = "TrailScoutBackup"

        /** Arbeitsordner im App-Cache; nur hier entstehen Zwischendateien. */
        const val WORK_DIR = "backup"

        @Volatile private var instance: BackupRunner? = null

        fun get(context: Context): BackupRunner = instance ?: synchronized(this) {
            instance ?: BackupRunner(context.applicationContext, MapManager.processScope).also { instance = it }
        }
    }
}
