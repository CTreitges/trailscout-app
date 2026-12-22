package de.ctreitges.locuscraft.backup

import android.content.Context
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.library.AppDatabase
import de.ctreitges.locuscraft.map.MapManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Schritt beim Einspielen: die Datei wird geprüft, die Vorschau wartet auf eine Antwort, es wird eingespielt. */
sealed interface RestoreStep {
    data object Checking : RestoreStep

    /** [created] = ISO-Zeit aus der Sicherung, eine fremde Angabe. */
    data class Preview(val content: RestorePreview, val created: String?) : RestoreStep

    data object Restoring : RestoreStep
}

/**
 * „Sicherung einspielen“ in den Einstellungen: Datei prüfen, Vorschau zeigen, erst nach [confirm] ergänzen. Wie
 * [BackupRunner] eine Verwaltung je App-Prozess in [MapManager.processScope], damit das Drehen des Handys nichts
 * abbricht und die Vorschau stehen bleibt. [open], [restore] und [discard] sind nur für Tests austauschbar.
 */
class RestoreRunner internal constructor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val open: suspend (Uri) -> RestoreOpen,
    private val restore: suspend (OpenedBackup) -> RestoreResult,
    private val discard: suspend () -> Unit,
) {
    /** null = nichts läuft. */
    var step by mutableStateOf<RestoreStep?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    private var opened: OpenedBackup? = null
    private var checking: Job? = null
    private var cancelling = false
    private var leftovers: Job? = null

    /**
     * Beim Start der App: Endete der vorige Prozess mitten im Einspielen, liegt seine ausgepackte Kopie noch im Cache. Nur
     * einmal je Prozess und vor der ersten Prüfung ([check] wartet), denn danach gehört der Ordner einer laufenden Arbeit;
     * nach dem Drehen passiert deshalb nichts.
     */
    fun removeLeftovers() {
        if (leftovers == null) leftovers = scope.launch { discard() }
    }

    /** Gewählte Datei prüfen; null = Auswahl abgebrochen. Läuft schon etwas, passiert nichts. */
    fun check(uri: Uri?) {
        if (step != null) return
        if (uri == null) {
            message = context.getString(R.string.set_restore_cancelled)
            return
        }
        message = null
        step = RestoreStep.Checking
        checking = scope.launch {
            leftovers?.join()
            // Bei Abbruch bleibt der Schritt stehen, bis [cancel] aufgeräumt hat.
            when (val result = open(uri)) {
                is RestoreOpen.Ready -> {
                    opened = result.backup
                    step = RestoreStep.Preview(result.backup.preview, result.backup.created)
                }
                is RestoreOpen.Failed -> {
                    message = errorText(result.error)
                    step = null
                }
            }
        }
    }

    /** „Einspielen“ in der Vorschau. Ab hier gibt es kein Abbrechen mehr: alles oder nichts, in einer Transaktion. */
    fun confirm() {
        val backup = opened ?: return
        if (step !is RestoreStep.Preview) return
        opened = null
        step = RestoreStep.Restoring
        scope.launch {
            try {
                message = when (val result = restore(backup)) {
                    is RestoreResult.Done -> doneText(result)
                    is RestoreResult.Failed -> errorText(result.error)
                }
            } finally {
                discard()
                step = null
            }
        }
    }

    /** Prüfung abbrechen oder die Vorschau verwerfen: nichts wird eingespielt, die Kopie im Cache geht weg. */
    fun cancel() {
        // Ein zweites Tippen räumte sonst später noch einmal auf, womöglich mitten in einer neuen Prüfung.
        if (step == null || step == RestoreStep.Restoring || cancelling) return
        cancelling = true
        val running = checking
        running?.cancel()
        opened = null
        message = context.getString(R.string.set_restore_cancelled)
        // Gesperrt, bis die Prüfung wirklich steht: sonst räumte sie einer neuen Prüfung den Ordner leer.
        step = RestoreStep.Checking
        scope.launch {
            running?.join()
            discard()
            cancelling = false
            step = null
        }
    }

    private fun doneText(result: RestoreResult.Done): String {
        val added = result.added
        return listOfNotNull(
            context.getString(R.string.set_restore_done, added.newTracks, added.newPoints, added.newFolders),
            added.unsaved.takeIf { it > 0 }?.let { context.getString(unsavedText(it), it) },
            added.unreadable.takeIf { it > 0 }?.let { context.getString(unreadableText(it), it) },
            result.failedPhotos.takeIf { it > 0 }?.let { context.getString(R.string.set_restore_failed_photos, it) },
        ).joinToString(" ")
    }

    private fun errorText(error: RestoreError): String {
        val reason = when (error) {
            RestoreError.NOT_A_BACKUP -> R.string.set_restore_not_a_backup
            RestoreError.BROKEN -> R.string.set_restore_broken
            RestoreError.UNSAFE -> R.string.set_restore_unsafe
            RestoreError.TOO_LARGE -> R.string.set_restore_too_large
            RestoreError.NEWER_VERSION -> R.string.set_restore_newer
            RestoreError.NO_SPACE -> R.string.set_restore_no_space
            RestoreError.READ_FAILED -> R.string.set_restore_read_failed
            RestoreError.WRITE_FAILED -> R.string.set_restore_write_failed
        }
        return context.getString(R.string.set_restore_error, context.getString(reason))
    }

    companion object {
        @Volatile private var instance: RestoreRunner? = null

        fun get(context: Context): RestoreRunner = instance ?: synchronized(this) {
            instance ?: context.applicationContext.let { app ->
                val restore = BackupRestore(app, AppDatabase.get(app))
                RestoreRunner(app, MapManager.processScope, restore::open, restore::restore, restore::discard)
            }.also { instance = it }
        }
    }
}

/** Was nicht in der Sicherung steckt, in Einzahl oder Mehrzahl; für die Vorschau und die Meldung danach. */
@StringRes
internal fun unsavedText(count: Int): Int = if (count == 1) R.string.shell2_restore_unsaved_one else R.string.set_restore_unsaved

@StringRes
internal fun unreadableText(count: Int): Int = if (count == 1) R.string.shell2_restore_unreadable_one else R.string.set_restore_unreadable
