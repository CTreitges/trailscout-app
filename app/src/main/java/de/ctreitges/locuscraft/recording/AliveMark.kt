package de.ctreitges.locuscraft.recording

import android.content.Context
import de.ctreitges.locuscraft.library.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Merker „hier hat der Dienst noch aufgezeichnet“ für die Aufzeichnung [trackId] und den Abschnitt, der mit Start oder
 * Weiter um [resumedAtMillis] begann. Damit zählt nach einem Absturz auch eine Rast mit, in der kein Punkt dazukam.
 */
data class AliveMark(val trackId: Long, val resumedAtMillis: Long, val atMillis: Long) {
    /**
     * [atMillis], wenn der Merker zum laufenden Abschnitt von [track] gehört; sonst null. Jede Pause beendet den
     * Abschnitt, ein alter Merker zählt danach nicht mehr. Auch ein Wert in der Zukunft (Uhr verstellt) zählt nicht.
     */
    fun within(track: TrackEntity, nowMillis: Long): Long? =
        atMillis.takeIf { trackId == track.id && resumedAtMillis == track.resumedAtMillis && it in resumedAtMillis..nowMillis }
}

/**
 * Der letzte [AliveMark] auf dem Handy, nicht in der Sicherung: eine Zeile „Aufzeichnung Abschnitt Zeit“, z. B.
 * `7 1766480400000 1766484000000`. Sie wird immer nur ersetzt; ob sie noch gilt, entscheidet [AliveMark.within].
 */
class AliveMarkFile(private val file: File) {
    /** null = kein Merker oder unlesbar. */
    suspend fun read(): AliveMark? = withContext(Dispatchers.IO) {
        try {
            if (file.isFile) decode(file.readText()) else null
        } catch (_: IOException) {
            null
        }
    }

    /** Erst daneben schreiben, dann umbenennen: Nach einem Absturz liegt nie ein halber Merker da. */
    suspend fun write(mark: AliveMark) = withContext(Dispatchers.IO) {
        val half = File(file.path + ".part")
        try {
            half.writeText("${mark.trackId} ${mark.resumedAtMillis} ${mark.atMillis}")
            if (!half.renameTo(file)) half.delete()
        } catch (_: IOException) { // Speicher voll: Die Aufzeichnung läuft weiter, der vorige Merker bleibt
            half.delete()
        }
        Unit
    }

    private fun decode(text: String): AliveMark? {
        val numbers = text.trim().split(' ').map { it.toLongOrNull() ?: return null }
        return if (numbers.size == 3) AliveMark(numbers[0], numbers[1], numbers[2]) else null
    }

    companion object {
        const val FILE_NAME = "recording-alive.txt"

        fun of(context: Context) = AliveMarkFile(File(context.noBackupFilesDir, FILE_NAME))
    }
}
