package de.ctreitges.locuscraft.backup

import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.io.ImportActivity

/** Die eben angelegte Sicherung [file] im gewählten Ordner [tree]; [bytes] = ihre Größe beim Schreiben. */
data class SavedBackup(val tree: Uri, val file: Uri, val name: String, val bytes: Long)

/**
 * Teilen-Blatt von Android für „Sicherung verschicken“ (Bedrohungsmodell S11): genau diese Datei aus dem gewählten
 * Ordner, nur lesend, ohne Kopie. Das Ziel wählt immer der Nutzer, auch wenn nur eine App ZIP-Dateien annimmt.
 */
// Muster GeoExporter.shareIntent (Context7: FLAG_GRANT_READ_URI_PERMISSION, ClipData, EXTRA_AUTO_LAUNCH_SINGLE_CHOICE). Die
// Leseerlaubnis für den Ordner aus ACTION_OPEN_DOCUMENT_TREE darf die App für eine Datei darin weitergeben.
object BackupSend {
    fun intent(context: Context, backup: SavedBackup): Intent {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, backup.file)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newRawUri(backup.name, backup.file) // damit die Leseerlaubnis über die Auswahl hinweg gilt
        }
        return Intent.createChooser(send, context.getString(R.string.backupsend_send))
            .putExtra(Intent.EXTRA_AUTO_LAUNCH_SINGLE_CHOICE, false)
            // Die eigene Import-Seite nimmt ZIP an, wäre als Ziel aber sinnlos (wie in GeoExporter).
            .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(context, ImportActivity::class.java)))
    }
}
