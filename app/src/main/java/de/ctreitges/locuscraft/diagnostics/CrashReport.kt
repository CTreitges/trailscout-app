package de.ctreitges.locuscraft.diagnostics

import de.ctreitges.locuscraft.recording.LiveFormat

/** Ein Prozessende laut Android; [reason] ist der Name der Konstante, z. B. CRASH oder LOW_MEMORY. */
data class ProcessEnd(val timeMillis: Long, val reason: String, val crash: Boolean)

/**
 * Text des Absturzberichts (V18). Er enthält nur Klassen, Methoden, Zeilennummern, Zeiten und Gerätetyp. Die
 * Fehlermeldungen selbst fehlen mit Absicht: Dort können Koordinaten, Dateinamen oder Namen von Touren stehen.
 */
object CrashReport {
    const val MAX_CHARS = 20_000
    private const val MAX_CAUSES = 6
    private const val MAX_FRAMES = 60

    fun trace(error: Throwable, timeMillis: Long, version: String): String = buildString {
        appendLine("$version · ${LiveFormat.dateTime(timeMillis)}")
        generateSequence(error) { it.cause }.take(MAX_CAUSES).forEachIndexed { index, cause ->
            appendLine((if (index == 0) "" else "Caused by: ") + cause.javaClass.name)
            cause.stackTrace.take(MAX_FRAMES).forEach { appendLine("  at $it") }
        }
    }.take(MAX_CHARS)

    /** null = es gab keinen Absturz, also auch keinen Bericht. */
    fun text(device: String, ends: List<ProcessEnd>, trace: String?): String? {
        if (trace == null && ends.none { it.crash }) return null
        return buildString {
            appendLine(device)
            ends.forEach { appendLine("${LiveFormat.dateTime(it.timeMillis)} ${it.reason}") }
            trace?.let { append("\nLetzte Aufrufliste:\n").append(it) }
        }.trim().take(MAX_CHARS)
    }

    /** Zeit des neuesten Absturzes nach [seenMillis]; null = nichts Neues. */
    fun unseen(ends: List<ProcessEnd>, seenMillis: Long): Long? =
        ends.filter { it.crash && it.timeMillis > seenMillis }.maxOfOrNull { it.timeMillis }
}
