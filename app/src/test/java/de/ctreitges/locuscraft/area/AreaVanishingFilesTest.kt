package de.ctreitges.locuscraft.area

import de.ctreitges.locuscraft.elevation.DemTile
import de.ctreitges.locuscraft.map.MapsforgeFixture
import de.ctreitges.locuscraft.map.PmtilesFixture
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileFilter
import java.io.RandomAccessFile

/**
 * Während das Blatt liest, verschwinden Dateien, etwa weil der Nutzer eine Karte löscht. Ein Fehler beim Lesen käme beim Blatt
 * an und beendete die App. Darum endet jede Lesung mit irgendeinem Stand, und die nächste sagt, was noch da ist.
 */
class AreaVanishingFilesTest {
    @get:Rule
    val tmp = TemporaryFolder()

    /** Bei Gerolstein: Höhengebiet N50E006, Routing-Kachel E5_N50, Kartenteil Mitte. */
    private val region = AreaRegion.around(50.4, 6.5)

    /** Karten, Offline-Routen und Höhendaten in einem Ordner. Gleich nach dem Auflisten Nr. [emptiedAt] ist er leer. */
    private inner class Phone(private val emptiedAt: Int) : File(tmp.newFolder().path) {
        var listings = 0
            private set

        init {
            AreaMapFixture.openAndroMap(resolve("Germany-Mid.map"), MapsforgeFixture.GERMANY_MID, madeMs = 0)
            resolve("eifel.pmtiles").writeBytes(PmtilesFixture.file())
            resolve("E5_N50.rd5").writeText("Routen")
            RandomAccessFile(DemTile.file(this, "N50E006"), "rw").use { it.setLength(DemTile.HGT_BYTES) }
        }

        override fun listFiles(filter: FileFilter?): Array<File>? =
            super.listFiles(filter).also { if (++listings == emptiedAt) super.listFiles()!!.forEach(File::delete) }

        fun states() = AreaData.read(region, PhoneMaps.read(this, this, null), this, this, emptySet(), emptySet(), nowMs = 0)!!
            .run { listOf(map.state, routing.state, elevation.state) }
    }

    @Test
    fun filesMayVanishAfterEveryListing() {
        val whole = Phone(emptiedAt = 0)
        assertEquals(List(3) { DataState.PRESENT }, whole.states())
        for (at in 1..whole.listings) {
            val phone = Phone(at)
            phone.states()
            assertEquals("leer seit dem Auflisten Nr. $at", List(3) { DataState.MISSING }, phone.states())
        }
    }

    @Test
    fun theNoteAboutBrokenRoutesMayVanishBeforeItIsRead() {
        val tile = tmp.newFile("E5_N50.rd5").apply { writeText("kaputt") }
        val path = tmp.root.resolve(BrokenRouteNotes.FILE_NAME).path
        BrokenRouteNotes(File(path), tmp.root).run { report(stamps(listOf("E5_N50"))) }
        assertEquals(setOf("E5_N50"), BrokenRouteNotes(File(path), tmp.root).broken())
        val vanishing = object : File(path) {
            override fun isFile() = super.isFile().also { delete() }
        }
        assertEquals(emptySet<String>(), BrokenRouteNotes(vanishing, tmp.root).broken())
        assertEquals("die Kachel selbst bleibt", "kaputt", tile.readText())
    }
}
