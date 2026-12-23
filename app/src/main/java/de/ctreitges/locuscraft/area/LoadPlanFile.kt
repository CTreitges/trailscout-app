package de.ctreitges.locuscraft.area

import java.io.File
import java.io.IOException

/**
 * Der Plan der Schlange auf dem Handy, nicht in der Sicherung: je Zeile ein Teil „Art Name Netz“, z. B.
 * `ROUTING E5_N50 wifi`. So weiß die App nach einem Neustart, was noch fehlt. Ohne offene Teile gibt es keine Datei.
 */
class LoadPlanFile(private val file: File) {
    /** Offene Teile, je mit der Angabe, ob sie in jedem Netz laden dürfen. Unlesbare Zeilen fallen weg. */
    fun read(): Map<LoadPart, Boolean> = try {
        if (file.isFile) file.readLines().mapNotNull(::decode).toMap() else emptyMap()
    } catch (_: IOException) {
        emptyMap()
    }

    /** Erst daneben schreiben, dann umbenennen: Nach einem Absturz liegt nie eine halbe Datei da. */
    fun write(parts: Map<LoadPart, Boolean>) {
        if (parts.isEmpty()) {
            file.delete()
            return
        }
        val half = File(file.path + ".part")
        try {
            half.writeText(parts.entries.joinToString("\n") { (part, anyNetwork) -> "${part.kind} ${part.name} ${if (anyNetwork) ANY else WIFI}" })
            if (!half.renameTo(file)) half.delete()
        } catch (_: IOException) { // Speicher voll: Die Schlange lädt trotzdem, nur ein Neustart vergisst den Rest
            half.delete()
        }
    }

    /** Ohne lesbare Netz-Angabe gilt die vorsichtige: nur im WLAN. */
    private fun decode(line: String): Pair<LoadPart, Boolean>? {
        val words = line.split(' ')
        val kind = PartKind.entries.firstOrNull { it.name == words[0] } ?: return null
        val part = LoadPart(kind, words.getOrNull(1) ?: return null)
        return if (part.isValid) part to (words.getOrNull(2) == ANY) else null
    }

    companion object {
        const val FILE_NAME = "area-plan.txt"
        private const val ANY = "any"
        private const val WIFI = "wifi"
    }
}
