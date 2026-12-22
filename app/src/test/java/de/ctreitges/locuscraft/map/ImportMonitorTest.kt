package de.ctreitges.locuscraft.map

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.InputStream
import kotlin.random.Random

/** Fortschritt und „Abbrechen“ beim Karten-Import (Audit S10): Prozent stimmt, ein Abbruch räumt auf und lässt alte Karten stehen. */
class ImportMonitorTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val dirs by lazy { MapDirs(tmp.newFolder("maps"), tmp.newFolder("oam"), tmp.newFolder("themes")) }
    private val plenty: (File) -> Long = { 50_000_000_000 }

    private fun files() = tmp.root.walkTopDown().filter { it.isFile }.map { it.name }.sorted().toList()

    /** Bricht ab, sobald [after] Bytes gelesen sind — wie ein Tippen auf „Abbrechen“ mittendrin. */
    private fun import(bytes: ByteArray, name: String, after: Int): MapImport {
        val monitor = ImportMonitor()
        val source = object : InputStream() {
            private val inner = bytes.inputStream()
            private var count = 0
            override fun read(): Int = inner.read()
            override fun read(b: ByteArray, off: Int, len: Int): Int = inner.read(b, off, minOf(len, 1_000)).also {
                count += maxOf(it, 0)
                if (count >= after) monitor.cancel()
            }
        }
        return MapImporter.importInto(dirs, name, freeSpace = plenty) { monitor.watch(source, bytes.size.toLong()) }
    }

    @Test
    fun cancellingAPmtilesImportLeavesNothingAndKeepsTheOldMap() {
        val old = File(dirs.pmtiles, "eifel.pmtiles").apply { writeBytes(PmtilesFixture.file(bodyBytes = 100)) }
        val before = old.readBytes()
        val result = import(PmtilesFixture.file(bodyBytes = 50_000), "eifel.pmtiles", after = 20_000)
        assertEquals(MapImport.Failed(MapImportError.CANCELLED), result)
        assertEquals(listOf("eifel.pmtiles"), files())
        assertArrayEquals(before, old.readBytes())
    }

    /** Karte mit Zufallsbytes: gepackt so groß wie entpackt, der Abbruch trifft also mitten in den Eintrag. */
    private fun randomMap() = MapsforgeFixture.file() + Random(7).nextBytes(50_000)

    @Test
    fun cancellingAZipLeavesNoHalfPart() {
        val zip = MapsforgeFixture.zip("Germany-Mid_oam.osm.map" to randomMap())
        assertEquals(MapImport.Failed(MapImportError.CANCELLED), import(zip, "mid.zip", after = 20_000))
        assertEquals(emptyList<String>(), files())
    }

    /** Ein vorher fertiger Teil ist vollständig geprüft: er bleibt und wird gemeldet, nur der halbe zweite geht weg. */
    @Test
    fun cancellingInTheSecondPartKeepsAndReportsTheFirst() {
        val zip = MapsforgeFixture.zip("Germany-Mid_oam.osm.map" to randomMap(), "Germany-North_oam.osm.map" to randomMap())
        val result = import(zip, "alle.zip", after = 80_000) as MapImport.OamParts
        assertEquals(MapImportError.CANCELLED, result.skipped)
        assertEquals(listOf("Germany-Mid.map"), result.files.map { it.name })
        assertEquals(listOf("Germany-Mid.map"), files())
    }

    @Test
    fun cancellingALooseMapFileLeavesNothing() {
        assertEquals(MapImport.Failed(MapImportError.CANCELLED), import(MapsforgeFixture.file(bodyBytes = 50_000), "Mid.map", after = 20_000))
        assertEquals(emptyList<String>(), files())
    }

    @Test
    fun withoutCancelTheSameImportSucceedsAndEndsAt100Percent() {
        val bytes = PmtilesFixture.file(bodyBytes = 50_000)
        var last = ImportProgress()
        val monitor = ImportMonitor { read, total -> last = ImportProgress(read, total) }
        val result = MapImporter.importInto(dirs, "eifel.pmtiles", freeSpace = plenty) { monitor.watch(bytes.inputStream(), bytes.size.toLong()) }
        assertTrue(result is MapImport.Ok)
        assertEquals(100, last.percent)
    }

    @Test
    fun largeFilesReportInBetweenButNotOnEveryRead() {
        val seen = mutableListOf<Int?>()
        val size = 20_000_000L
        val zeros = object : InputStream() {
            private var left = size
            override fun read(): Int = if (left-- > 0) 0 else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val n = minOf(len.toLong(), left).toInt()
                left -= n
                return if (n == 0) -1 else n
            }
        }
        val input = ImportMonitor { read, total -> seen += ImportProgress(read, total).percent }.watch(zeros, size)
        val buffer = ByteArray(8_000)
        while (input.read(buffer) >= 0) Unit
        assertEquals(listOf(0, 20, 40, 60, 80, 100), seen)
    }

    /** Die Größe kommt vom fremden Dateianbieter: fehlt sie oder ist sie zu klein, gibt es keine erfundene Prozentzahl. */
    @Test
    fun unknownOrWrongSizeGivesNoPercent() {
        assertEquals(null, ImportProgress(5, null).percent)
        assertEquals(null, ImportProgress(5, 4).percent)
        var total: Long? = 1
        ImportMonitor { _, t -> total = t }.watch(ByteArray(3).inputStream(), -1)
        assertEquals(null, total)
    }
}
