package de.ctreitges.locuscraft.area

import de.ctreitges.locuscraft.share.GeoBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.concurrent.thread

/** Vermerk „Offline-Routen kaputt“: wann er gilt und wann er verschwindet (data-and-guides.md A.3). */
class BrokenRouteNotesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val dir get() = folder.root
    private val route = listOf("E5_N50", "E5_N45")

    @Before
    fun tilesAreLoaded() = listOf("E5_N50", "E5_N45", "E10_N50").forEach { tile(it) }

    private fun tile(name: String, bytes: Int = 10, modifiedMs: Long = 1_760_000_000_000) = File(dir, "$name.rd5").run {
        writeBytes(ByteArray(bytes))
        setLastModified(modifiedMs)
    }

    /** Jedes Mal neu gelesen, wie nach einem Neustart der App. */
    private fun notes() = BrokenRouteNotes(File(dir, BrokenRouteNotes.FILE_NAME), dir)

    private fun report(tiles: List<String> = route) = notes().run { report(stamps(tiles)) }

    private fun row() = TileRow.routing(AreaRegion.visible(GeoBox(50.2, 6.4, 50.6, 6.8)), dir, notes().broken(), emptySet(), 1_766_000_000_000)

    @Test
    fun theRowSaysBrokenAfterARestart() {
        assertEquals(DataState.PRESENT, row().state)
        report()
        assertEquals(route.toSet(), notes().broken())
        assertEquals(TileRow(DataState.BROKEN, listOf("E5_N50"), LoadSize(182_938_623)), row())
    }

    /** Jedes Gebiet zählt für sich: Das andere bleibt kaputt, auch nach einem Neustart der App. */
    @Test
    fun onlyTheChangedFileIsFineAgain() {
        report()
        tile("E5_N45", bytes = 11)
        assertEquals("andere Größe", setOf("E5_N50"), notes().broken())
        assertEquals(DataState.BROKEN, row().state)
        report()
        tile("E5_N50", modifiedMs = 1_760_000_001_000)
        assertEquals("andere Zeit", setOf("E5_N45"), notes().broken())
        assertEquals(DataState.PRESENT, row().state)
        report()
        File(dir, "E5_N45.rd5").delete()
        assertEquals("gelöscht", setOf("E5_N50"), notes().broken())
        tile("E5_N50", bytes = 12)
        assertEquals("beide neu", emptySet<String>(), notes().broken())
    }

    /** Eine Datei der heutigen Fassung: je Zeile ein Vermerk, je Gebiet „Name Größe Zeit“. */
    @Test
    fun aNoteFileFromBeforeStaysReadable() {
        File(dir, BrokenRouteNotes.FILE_NAME).writeText("E5_N50 10 1760000000000;E5_N45 10 1760000000000\nE10_N50 9 1760000000000")
        assertEquals(route.toSet(), notes().broken())
        tile("E5_N45", bytes = 11)
        assertEquals(setOf("E5_N50"), notes().broken())
        notes().worked(setOf("E5_N50"))
        assertEquals(emptySet<String>(), notes().broken())
    }

    @Test
    fun anAreaIsFineAgainAfterARouteThroughIt() {
        report()
        notes().worked(setOf("E5_N50", "E10_N50"))
        assertEquals("durch das andere Gebiet ging keine Route", setOf("E5_N45"), notes().broken())
        notes().worked(setOf("E5_N45"))
        assertEquals(emptySet<String>(), notes().broken())
    }

    @Test
    fun aFileThatArrivedWhileTheRouteWasCalculatedIsNotBroken() {
        val before = notes().stamps(route)
        tile("E5_N50", bytes = 12)
        notes().report(before)
        assertEquals(emptySet<String>(), notes().broken())
    }

    @Test
    fun missingFilesAndForeignNamesAreNotNoted() {
        File(dir, "geheim.rd5").writeText("x")
        report(listOf("E0_N45", "geheim", "../geheim"))
        assertFalse(File(dir, BrokenRouteNotes.FILE_NAME).exists())
        report(listOf("E0_N45", "E10_N50"))
        assertEquals(setOf("E10_N50"), notes().broken())
    }

    @Test
    fun severalRoutesAreKeptAndTheSameRouteOnlyOnce() {
        repeat(3) { report() }
        report(listOf("E10_N50"))
        assertEquals(setOf("E5_N50", "E5_N45", "E10_N50"), notes().broken())
        assertEquals(2, File(dir, BrokenRouteNotes.FILE_NAME).readLines().size)
        tile("E5_N45", bytes = 11)
        assertEquals("nur das geänderte Gebiet fällt weg", setOf("E5_N50", "E10_N50"), notes().broken())
    }

    @Test
    fun plannerAndGuidanceMayNoteAtTheSameTime() {
        repeat(200) {
            File(dir, BrokenRouteNotes.FILE_NAME).delete()
            route.map { tile -> thread { report(listOf(tile)) } }.forEach { it.join() }
            assertEquals("Durchgang $it", route.toSet(), notes().broken())
        }
    }

    @Test
    fun aDamagedNoteFileMeansNoNote() {
        for (text in listOf("", "Unsinn", "E5_N50 zehn 5", "E5_N50 10", "\u0000\u0001", ";;")) {
            File(dir, BrokenRouteNotes.FILE_NAME).writeText(text)
            assertEquals(text, emptySet<String>(), notes().broken())
            report()
            assertEquals(text, route.toSet(), notes().broken())
        }
    }
}
