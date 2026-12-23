package de.ctreitges.locuscraft.routing

import btools.mapaccess.PhysicalFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

/** Welche Kacheln sich öffnen lassen; ob die Engine es genauso sieht, prüft `UnnamedBrokenAreaTest`. */
class TileCheckTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun file(bytes: ByteArray) = File(folder.root, "E5_N45.rd5").apply { writeBytes(bytes) }

    @Test
    fun onlyADamagedFileFails() {
        assertTrue(TileCheck.opens(file(TileFixture.healthy())))
        for ((damage, bytes) in TileFixture.unnamed) assertEquals(damage, damage == TileFixture.INSIDE, TileCheck.opens(file(bytes)))
        for (bytes in listOf(TileFixture.garbage, ByteArray(0), ByteArray(100), ByteArray(300))) assertFalse("${bytes.size} Byte", TileCheck.opens(file(bytes)))
        assertFalse("inzwischen gelöscht", TileCheck.opens(File(folder.root, "E0_N45.rd5")))
    }

    /** `PhysicalFile.checkFileIntegrity` liest dasselbe, lässt sich aber nicht abbrechen; beide sehen denselben Schaden. */
    @Test
    fun damageInsideIsSeenLikeTheLibraryDoes() {
        val pieces = listOf(0, 1, 1_023, 1_024, 12_345, 25_599)
        val files = TileFixture.unnamed + pieces.associate { "Stück $it" to TileFixture.withContent { piece -> piece == it } } +
            mapOf("leere Felder" to TileFixture.healthy(), "mit Inhalt" to TileFixture.withContent { false }, "Unsinn" to TileFixture.garbage)
        var inside = 0
        for ((damage, bytes) in files) {
            val file = file(bytes)
            val sound = runCatching { PhysicalFile.checkFileIntegrity(file) }.isSuccess
            val damagedInside = TileCheck.isDamagedInside(file) { false }
            assertEquals("$damage: heil", sound, TileCheck.opens(file) && !damagedInside)
            if (damagedInside) inside++
        }
        assertEquals("nur diese sind innen beschädigt", pieces.size + 1, inside)
        assertFalse("inzwischen gelöscht", TileCheck.isDamagedInside(File(folder.root, "E0_N45.rd5")) { false })
    }

    /** Vor jedem Stück fragt die Prüfung nach einem Abbruch; danach liest sie nicht weiter und nennt keinen Schaden. */
    @Test
    fun cancellingStopsBeforeTheNextPiece() {
        val file = file(TileFixture.withContent { it == 100 })
        for (stopAt in listOf(1, 50, 101)) {
            var asked = 0
            assertFalse("Abbruch bei Stück $stopAt", TileCheck.isDamagedInside(file) { ++asked == stopAt })
            assertEquals(stopAt, asked)
        }
        assertTrue("erst danach abgebrochen", TileCheck.isDamagedInside(file, isCancelled = { false }))
    }

    /** Sonst hielte das Prüfen beim Neuladen die alte Datei fest, bis zu 250 MB. */
    @Test
    fun theFileIsClosedAgain() {
        val open = File("/proc/self/fd")
        assumeTrue("nur unter Linux", open.isDirectory)
        val files = mapOf(
            "heil" to TileFixture.healthy(), "Verzeichnis" to TileFixture.unnamed.getValue("Verzeichnis"), "Inhalt" to TileFixture.withContent { it == 5_000 },
        )
        for ((damage, bytes) in files) {
            val file = file(bytes)
            repeat(20) {
                TileCheck.opens(file)
                TileCheck.isDamagedInside(file) { false }
                TileCheck.isDamagedInside(file) { true }
            }
            assertEquals(damage, 0, open.listFiles().orEmpty().count { runCatching { it.canonicalPath }.getOrNull() == file.canonicalPath })
        }
    }

    /** Vier echte Gebiete zu je 183 MB; gemessen wird nur zur Ansicht, die Grenze ist großzügig. */
    @Test
    fun fourRealAreasTakeNoTime() {
        val real = System.getenv("LC_SEGMENT_DIR")?.let { File(it, "E5_N50.rd5") }
        val present = real?.isFile == true
        if (System.getenv("CI") != null) assertTrue("CI: Kachel fehlt: $real", present) else assumeTrue("lokal ohne Kachel E5_N50.rd5", present)
        val files = (1..4).map { File(folder.root, "$it.rd5").apply { Files.createSymbolicLink(toPath(), real!!.absoluteFile.toPath()) } }
        repeat(3) { round ->
            val started = System.nanoTime()
            for (file in files) assertTrue(TileCheck.opens(file))
            val ms = (System.nanoTime() - started) / 1_000_000
            println("VIER GEBIETE ÖFFNEN Durchgang $round: $ms ms")
            assertTrue("$ms ms", ms < 2_000)
        }
    }
}
