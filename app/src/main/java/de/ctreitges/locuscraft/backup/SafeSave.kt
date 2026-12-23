package de.ctreitges.locuscraft.backup

import java.io.File
import java.io.IOException

/** Ein vom Nutzer gewählter Ordner; in der App per Android-Dateiauswahl ([DocumentFolder]), im Test nachgebildet. */
interface SaveFolder {
    /** Legt eine neue, leere Datei an und liefert ihre Kennung. */
    fun create(name: String): String

    fun write(id: String, source: File)

    /** Kann der Anbieter diese Datei umbenennen? (Cloud-Ordner können es oft nicht.) */
    fun canRename(id: String): Boolean

    /** Benennt um und liefert die neue Kennung. */
    fun rename(id: String, name: String): String

    /** Angezeigter Name und Größe in Byte (null = unbekannt). */
    fun describe(id: String): Pair<String, Long?>

    /** Lässt sich die Datei öffnen und steht etwas darin? */
    fun hasContent(id: String): Boolean

    /** Wirft, wenn die Datei nicht entfernt werden konnte. */
    fun delete(id: String)
}

/** Gespeicherte Datei: Kennung im Ordner und angezeigter Name. */
data class SavedFile(val id: String, val name: String)

/** Speichern im Ordner gescheitert; [partLeft] = eine unfertige Datei konnte nicht entfernt werden. */
class SaveFailed(val partLeft: Boolean, cause: Throwable) : IOException(cause.message, cause)

/**
 * Speichert eine fertige, geprüfte Datei so, dass im Ordner keine halbe Sicherung zurückbleibt: erst unter
 * `<name>.part` schreiben, Größe prüfen, dann umbenennen. Kann der Ordner nicht umbenennen (viele Cloud-Anbieter),
 * wird die Teil-Datei entfernt und direkt unter dem endgültigen Namen geschrieben. Scheitert ein Schritt, wird die
 * gerade geschriebene Datei wieder entfernt; gelingt das nicht, meldet [SaveFailed.partLeft] das.
 */
object SafeSave {
    fun save(folder: SaveFolder, source: File, fileName: String): SavedFile {
        val part = writeChecked(folder, source, BackupLayout.partName(fileName))
        val canRename = runCatching { folder.canRename(part) }.getOrDefault(false)
        val renamed = if (canRename) runCatching { folder.rename(part, fileName) }.getOrNull() else null
        val saved = renamed ?: run {
            removeOrFail(folder, part, null)
            writeChecked(folder, source, fileName)
        }
        // Ab hier liegt die fertige Sicherung im Ordner; ein Fehler beim Nachlesen des Namens löscht sie nicht.
        return SavedFile(saved, runCatching { folder.describe(saved).first }.getOrDefault(fileName))
    }

    private fun writeChecked(folder: SaveFolder, source: File, name: String): String {
        val id = try {
            folder.create(name)
        } catch (e: Exception) {
            throw SaveFailed(partLeft = false, cause = e)
        }
        try {
            folder.write(id, source)
            // 0 oder unbekannt: manche Cloud-Anbieter kennen die Größe erst nach dem Hochladen.
            val size = folder.describe(id).second
            if (size != null && size != 0L && size != source.length()) throw IOException("Größe $size statt ${source.length()}")
        } catch (e: Exception) {
            removeOrFail(folder, id, e)
            throw SaveFailed(partLeft = false, cause = e)
        }
        return id
    }

    private fun removeOrFail(folder: SaveFolder, id: String, cause: Exception?) {
        try {
            folder.delete(id)
        } catch (e: Exception) {
            throw SaveFailed(partLeft = true, cause = cause ?: e)
        }
    }
}
