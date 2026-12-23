package de.ctreitges.locuscraft.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/**
 * Speichern im gewählten Ordner: nie eine halbe Datei unter dem endgültigen Namen; bei jedem Fehler verschwindet die
 * geschriebene Datei wieder (sonst meldet [SaveFailed.partLeft] das), eine fertige Sicherung wird nie gelöscht.
 * Ordner ohne Umbenennen (Cloud) bekommen die Datei direkt unter dem endgültigen Namen.
 */
class SafeSaveTest {
    @get:Rule val tmp = TemporaryFolder()

    /**
     * Ordner im Speicher. [failOn] lässt einen Schritt scheitern, [shortWrite] schreibt nur die Hälfte,
     * [renamable] = Anbieter kann umbenennen, [reportedSize] überschreibt die gemeldete Größe.
     */
    private class FakeFolder(
        val failOn: Set<String> = emptySet(),
        val shortWrite: Boolean = false,
        val renamable: Boolean = true,
        val reportedSize: Long? = -1,
    ) : SaveFolder {
        val files = linkedMapOf<String, ByteArray>()
        val deleted = mutableListOf<String>()
        val created = mutableListOf<String>()

        private fun step(name: String) {
            if (name in failOn) throw IOException("$name gescheitert")
        }

        override fun create(name: String): String {
            step("create")
            created += name
            files[name] = ByteArray(0)
            return name
        }

        override fun write(id: String, source: File) {
            val bytes = source.readBytes()
            files[id] = if (shortWrite) bytes.copyOf(bytes.size / 2) else bytes
            step("write")
        }

        override fun canRename(id: String) = renamable

        override fun rename(id: String, name: String): String {
            step("rename")
            files[name] = files.remove(id)!!
            return name
        }

        override fun describe(id: String): Pair<String, Long?> {
            if ("describe" in failOn && !id.endsWith(".part")) throw IOException("describe gescheitert")
            return id to (if (reportedSize == -1L) files.getValue(id).size.toLong() else reportedSize)
        }

        override fun hasContent(id: String) = files.getValue(id).isNotEmpty()

        override fun delete(id: String) {
            step("delete")
            deleted += id
            files.remove(id)
        }
    }

    private fun source(): File = tmp.newFile().apply { writeBytes(ByteArray(10_000) { it.toByte() }) }

    @Test
    fun writesUnderPartNameThenRenames() {
        val folder = FakeFolder()
        val src = source()
        val (id, name) = SafeSave.save(folder, src, "TrailScout-Sicherung-1.zip")
        assertEquals("TrailScout-Sicherung-1.zip", name)
        assertEquals(listOf("TrailScout-Sicherung-1.zip.part"), folder.created)
        assertEquals(setOf("TrailScout-Sicherung-1.zip"), folder.files.keys)
        assertArrayEquals("Kennung der fertigen Datei, nicht der Teil-Datei", src.readBytes(), folder.files.getValue(id))
        assertTrue(folder.deleted.isEmpty())
    }

    private fun failingSave(folder: FakeFolder): SaveFailed {
        try {
            SafeSave.save(folder, source(), "s.zip")
        } catch (e: SaveFailed) {
            return e
        }
        fail("Fehler erwartet")
        error("unerreichbar")
    }

    @Test
    fun failedWriteLeavesNothing() {
        val folder = FakeFolder(failOn = setOf("write"))
        assertFalse(failingSave(folder).partLeft)
        assertEquals(emptySet<String>(), folder.files.keys)
        assertEquals(listOf("s.zip.part"), folder.deleted)
    }

    @Test
    fun shortWriteIsDetectedAndRemoved() {
        val folder = FakeFolder(shortWrite = true)
        assertFalse(failingSave(folder).partLeft)
        assertEquals(emptySet<String>(), folder.files.keys)
    }

    @Test
    fun failedCreateDeletesNothing() {
        val folder = FakeFolder(failOn = setOf("create"))
        assertFalse(failingSave(folder).partLeft)
        assertTrue(folder.deleted.isEmpty())
    }

    @Test
    fun partThatCannotBeRemovedIsReported() {
        val folder = FakeFolder(failOn = setOf("write", "delete"))
        assertTrue(failingSave(folder).partLeft)
    }

    /** Review PR #25: Cloud-Ordner ohne Umbenennen dürfen nicht jede Sicherung scheitern lassen. */
    @Test
    fun folderWithoutRenameGetsTheFileDirectly() {
        val folder = FakeFolder(renamable = false)
        val src = source()
        assertEquals("s.zip", SafeSave.save(folder, src, "s.zip").name)
        assertEquals(listOf("s.zip.part", "s.zip"), folder.created)
        assertEquals(listOf("s.zip.part"), folder.deleted)
        assertEquals(setOf("s.zip"), folder.files.keys)
        assertArrayEquals(src.readBytes(), folder.files.getValue("s.zip"))
    }

    @Test
    fun failedRenameFallsBackToDirectWrite() {
        val folder = FakeFolder(failOn = setOf("rename"))
        assertEquals("s.zip", SafeSave.save(folder, source(), "s.zip").name)
        assertEquals(setOf("s.zip"), folder.files.keys)
        assertEquals(listOf("s.zip.part"), folder.deleted)
    }

    @Test
    fun failedDirectWriteLeavesNothing() {
        val folder = object : SaveFolder by FakeFolder(renamable = false) {
            var writes = 0

            override fun write(id: String, source: File) {
                if (++writes == 2) throw IOException("voll")
            }
        }
        try {
            SafeSave.save(folder, source(), "s.zip")
            fail("Fehler erwartet")
        } catch (e: SaveFailed) {
            assertFalse(e.partLeft)
        }
    }

    /** Cloud-Anbieter kennen die Größe oft erst nach dem Hochladen (0 oder unbekannt): kein Fehler. */
    @Test
    fun unknownOrZeroSizeIsAccepted() {
        for (size in listOf<Long?>(null, 0L)) {
            val folder = FakeFolder(reportedSize = size)
            assertEquals("s.zip", SafeSave.save(folder, source(), "s.zip").name)
            assertEquals(setOf("s.zip"), folder.files.keys)
        }
    }

    @Test
    fun finishedBackupStaysWhenReadingItsNameFails() {
        val folder = FakeFolder(failOn = setOf("describe"))
        assertEquals("s.zip", SafeSave.save(folder, source(), "s.zip").name)
        assertEquals(setOf("s.zip"), folder.files.keys)
        assertTrue(folder.deleted.isEmpty())
    }
}
