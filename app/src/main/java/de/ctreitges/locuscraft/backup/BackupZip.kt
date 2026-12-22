package de.ctreitges.locuscraft.backup

import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Schreibt die Sicherungs-ZIP: jede Datei mit [entry], am Ende [finish] mit `SHA256SUMS` (Prüfsumme je Datei, im
 * Format von `sha256sum -c`). Die Prüfsummen entstehen beim Schreiben, ohne die Daten ein zweites Mal zu lesen.
 */
class BackupZipWriter(out: OutputStream) {
    private val zip = ZipOutputStream(out)
    private val sums = mutableListOf<Pair<String, String>>()

    /** Eine Datei; [write] darf den Strom nicht schließen (ein Schließen wird ignoriert). */
    fun entry(path: String, write: (OutputStream) -> Unit) {
        require(path != BackupLayout.SUMS_ENTRY && sums.none { it.first == path }) { "doppelter Pfad $path" }
        zip.putNextEntry(ZipEntry(path))
        val digest = MessageDigest.getInstance("SHA-256")
        val stream = DigestOutputStream(KeepOpen(zip), digest)
        write(stream)
        stream.flush()
        zip.closeEntry()
        sums += path to BackupCheck.hex(digest.digest())
    }

    /** `SHA256SUMS` schreiben und die ZIP abschließen (der äußere Strom bleibt offen). */
    fun finish() {
        zip.putNextEntry(ZipEntry(BackupLayout.SUMS_ENTRY))
        zip.write(sums.joinToString("") { (path, hex) -> "$hex  $path\n" }.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
        zip.finish()
        zip.flush()
    }

    private class KeepOpen(out: OutputStream) : FilterOutputStream(out) {
        override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)

        override fun close() = flush()
    }
}

/** Ergebnis der Prüfung einer Sicherungs-ZIP; [ok] = jede Datei genau einmal gelistet und Prüfsumme gleich. */
data class BackupCheckResult(val files: Map<String, Long>, val problems: List<String>) {
    val ok: Boolean get() = problems.isEmpty() && files.isNotEmpty()
}

/** Liest eine Sicherungs-ZIP ganz und vergleicht jede Datei mit `SHA256SUMS` (vor dem Speichern im Zielordner). */
object BackupCheck {
    fun verify(input: InputStream): BackupCheckResult {
        val actual = mutableMapOf<String, String>()
        val sizes = mutableMapOf<String, Long>()
        var listed: Map<String, String>? = null
        val problems = mutableListOf<String>()
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name == BackupLayout.SUMS_ENTRY) {
                    listed = parse(zip.readBytes().toString(Charsets.UTF_8))
                    continue
                }
                if (entry.name in actual) problems += "doppelt: ${entry.name}"
                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(BUFFER)
                var size = 0L
                while (true) {
                    val n = zip.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                    size += n
                }
                actual[entry.name] = hex(digest.digest())
                sizes[entry.name] = size
            }
        }
        val sums = listed
        if (sums == null) {
            problems += "${BackupLayout.SUMS_ENTRY} fehlt"
        } else {
            for ((path, hex) in actual) if (sums[path] != hex) problems += "Prüfsumme falsch oder fehlt: $path"
            for (path in sums.keys - actual.keys) problems += "fehlt in der ZIP: $path"
        }
        return BackupCheckResult(sizes, problems)
    }

    private fun parse(text: String): Map<String, String> =
        text.lineSequence().filter { it.isNotBlank() }.associate { line ->
            line.substringAfter("  ") to line.substringBefore("  ")
        }

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    private const val BUFFER = 64 * 1024
}
