package de.ctreitges.locuscraft.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Sicherungs-ZIP: Prüfsummen beim Schreiben, Format wie `sha256sum -c`, Prüfung erkennt Fehler. */
class BackupZipTest {
    private fun sha(bytes: ByteArray) = BackupCheck.hex(MessageDigest.getInstance("SHA-256").digest(bytes))

    private fun zip(files: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        val writer = BackupZipWriter(out)
        for ((path, bytes) in files) writer.entry(path) { it.write(bytes) }
        writer.finish()
        return out.toByteArray()
    }

    private fun read(zip: ByteArray): Map<String, ByteArray> {
        val result = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(zip)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                result[e.name] = z.readBytes()
            }
        }
        return result
    }

    private val files = linkedMapOf(
        "locuscraft.db" to ByteArray(300_000) { (it % 251).toByte() },
        "gpx/Eifel/Runde.gpx" to "<gpx>Höhe</gpx>".toByteArray(),
        "info.txt" to "tracks=1\n".toByteArray(),
    )

    @Test
    fun sumsListEveryFileInSha256sumFormat() {
        val content = read(zip(files))
        assertEquals(files.keys + BackupLayout.SUMS_ENTRY, content.keys)
        val sums = content.getValue(BackupLayout.SUMS_ENTRY).toString(Charsets.UTF_8)
        val expected = files.entries.joinToString("") { (path, bytes) -> "${sha(bytes)}  $path\n" }
        assertEquals(expected, sums)
        for ((path, bytes) in files) assertTrue(path, content.getValue(path).contentEquals(bytes))
    }

    @Test
    fun checkAcceptsAnIntactBackup() {
        val result = BackupCheck.verify(ByteArrayInputStream(zip(files)))
        assertTrue(result.problems.toString(), result.ok)
        assertEquals(300_000L, result.files["locuscraft.db"])
        assertEquals(files.keys, result.files.keys)
    }

    /** Eine ZIP aus [content] (Pfad → Bytes) ohne eigene Prüfsummen, um kaputte Sicherungen nachzubauen. */
    private fun raw(content: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((path, bytes) in content) {
                z.putNextEntry(ZipEntry(path))
                z.write(bytes)
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun checkFindsChangedMissingAndUnlistedFiles() {
        val good = read(zip(files))
        val changed = good.toMutableMap().apply { put("info.txt", "tracks=2\n".toByteArray()) }
        assertEquals(listOf("Prüfsumme falsch oder fehlt: info.txt"), BackupCheck.verify(ByteArrayInputStream(raw(changed))).problems)

        val missing = good.toMutableMap().apply { remove("gpx/Eifel/Runde.gpx") }
        assertEquals(listOf("fehlt in der ZIP: gpx/Eifel/Runde.gpx"), BackupCheck.verify(ByteArrayInputStream(raw(missing))).problems)

        val extra = good.toMutableMap().apply { put("fremd.txt", byteArrayOf(1)) }
        assertEquals(listOf("Prüfsumme falsch oder fehlt: fremd.txt"), BackupCheck.verify(ByteArrayInputStream(raw(extra))).problems)

        val noSums = good.toMutableMap().apply { remove(BackupLayout.SUMS_ENTRY) }
        assertFalse(BackupCheck.verify(ByteArrayInputStream(raw(noSums))).ok)
    }

    @Test
    fun checkRejectsEmptyOrBrokenFiles() {
        assertFalse(BackupCheck.verify(ByteArrayInputStream(ByteArray(0))).ok)
        val cut = zip(files).let { it.copyOf(it.size / 2) }
        val result = runCatching { BackupCheck.verify(ByteArrayInputStream(cut)) }
        assertTrue(result.isFailure || !result.getOrThrow().ok)
    }

    @Test
    fun closingTheEntryStreamDoesNotCloseTheZip() {
        val out = ByteArrayOutputStream()
        val writer = BackupZipWriter(out)
        writer.entry("a.txt") { s -> s.bufferedWriter().use { it.write("eins") } }
        writer.entry("b.txt") { it.write("zwei".toByteArray()) }
        writer.finish()
        assertTrue(BackupCheck.verify(ByteArrayInputStream(out.toByteArray())).ok)
    }

    @Test(expected = IllegalArgumentException::class)
    fun samePathTwiceIsRejected() {
        val writer = BackupZipWriter(ByteArrayOutputStream())
        writer.entry("a.txt") { it.write(1) }
        writer.entry("a.txt") { it.write(2) }
    }
}
