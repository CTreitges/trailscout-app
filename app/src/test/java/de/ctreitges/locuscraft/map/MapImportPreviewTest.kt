package de.ctreitges.locuscraft.map

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FilterInputStream

/**
 * TS-SEC-01: die Rückfrage vor einem Karten-Import von außen nennt, was der Import ersetzen würde. Die Vorschau schreibt
 * nichts, liest nur den Anfang des fremden Stroms und nennt dieselbe Zieldatei, die der Import danach wirklich ersetzt.
 */
class MapImportPreviewTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val dirs by lazy { MapDirs(tmp.newFolder("maps"), tmp.newFolder("oam"), tmp.newFolder("themes")) }

    private fun allFiles(): List<String> = tmp.root.walkTopDown().filter { it.isFile }.map { it.name }.sorted().toList()

    private fun preview(name: String?, bytes: ByteArray) = MapImporter.preview(dirs, name) { bytes.inputStream() }

    private val plenty: (File) -> Long = { Long.MAX_VALUE }

    @Test
    fun newPmtilesMapReplacesNothingAndNothingIsWritten() {
        assertEquals(MapImportPreview(MapFileKind.PMTILES), preview("Eifel Süd.pmtiles", PmtilesFixture.file()))
        assertEquals(emptyList<String>(), allFiles())
    }

    @Test
    fun pmtilesPreviewNamesTheMapThatTheImportThenReplaces() {
        val existing = File(dirs.pmtiles, "Eifel_Sued.pmtiles").apply { writeBytes(PmtilesFixture.file(bodyBytes = 10)) }
        val newer = PmtilesFixture.file(fill = 3)
        assertEquals(MapImportPreview(MapFileKind.PMTILES, replacedMap = "Eifel Sued"), preview("Eifel Süd.pmtiles", newer))
        assertEquals(10 + PmtilesFixture.eifelHeader.size.toLong(), existing.length()) // die Vorschau ersetzt noch nichts
        // Derselbe Aufruf wie nach „Übernehmen“: genau die genannte Karte ist danach ersetzt.
        val result = MapImporter.importInto(dirs, "Eifel Süd.pmtiles", shared = true, freeSpace = plenty) { newer.inputStream() }
        assertEquals(existing, (result as MapImport.Ok).file)
        assertArrayEquals(newer, existing.readBytes())
    }

    // Geteilte Dateien ohne Endung oder ohne Namen bekommen ihren Namen wie im Import (MapFiles.sharedMapName).
    @Test
    fun sharedNameWithoutExtensionIsResolvedLikeTheImport() {
        File(dirs.pmtiles, "karte.pmtiles").writeBytes(PmtilesFixture.file(bodyBytes = 10))
        File(dirs.pmtiles, "Karte.pmtiles").writeBytes(PmtilesFixture.file(bodyBytes = 10))
        assertEquals("karte", preview("karte", PmtilesFixture.file())?.replacedMap)
        assertEquals("Karte", preview(null, PmtilesFixture.file())?.replacedMap)
        assertNull(preview("andere", PmtilesFixture.file())?.replacedMap)
    }

    @Test
    fun looseOamMapNamesThePartItReplaces() {
        File(dirs.oam, "Germany-North.map").writeBytes(MapsforgeFixture.file(bodyBytes = 10))
        assertEquals(
            MapImportPreview(MapFileKind.OAM_MAP, replacedMap = "Germany-North"),
            preview("Germany-North_oam.osm.map", MapsforgeFixture.file()),
        )
        assertEquals(MapImportPreview(MapFileKind.OAM_MAP), preview("Germany-South_oam.osm.map", MapsforgeFixture.file()))
        // Ohne brauchbaren Namen legt der Import „OpenAndroMaps-<n>.map“ neu an und ersetzt nichts.
        assertEquals(MapImportPreview(MapFileKind.OAM_MAP), preview(null, MapsforgeFixture.file()))
    }

    @Test
    fun zipNamesThePartOfItsFirstEntryThatTheImportThenReplaces() {
        val existing = File(dirs.oam, "Germany-North.map").apply { writeBytes(MapsforgeFixture.file(bodyBytes = 10)) }
        val newer = MapsforgeFixture.file(bodyBytes = 500)
        val zip = MapsforgeFixture.zip("maps/" to ByteArray(0), "maps/Germany-North_oam.osm.map" to newer)
        assertEquals(MapImportPreview(MapFileKind.ZIP, replacedMap = "Germany-North", mayReplaceMore = true), preview("download.zip", zip))
        val result = MapImporter.importInto(dirs, "download.zip", shared = true, freeSpace = plenty) { zip.inputStream() }
        assertEquals(listOf(existing), (result as MapImport.OamParts).files)
        assertArrayEquals(newer, existing.readBytes())
    }

    // Weitere Einträge einer ZIP kennt erst das Entpacken: der Hinweis kommt, sobald es etwas zu ersetzen gibt.
    @Test
    fun zipWarnsOnlyWhenPartsOrTheElevateStyleExist() {
        val zip = MapsforgeFixture.zip("Germany-South_oam.osm.map" to MapsforgeFixture.file())
        assertEquals(MapImportPreview(MapFileKind.ZIP), preview("sued.zip", zip))
        File(dirs.oam, "Germany-North.map").writeBytes(MapsforgeFixture.file(bodyBytes = 10))
        assertEquals(MapImportPreview(MapFileKind.ZIP, mayReplaceMore = true), preview("sued.zip", zip))
    }

    @Test
    fun styleZipWarnsWhenAnElevateStyleExists() {
        val zip = MapsforgeFixture.zip("ele-res/p_1.svg" to "<svg/>".toByteArray(), "Elevate.xml" to "<rendertheme/>".toByteArray())
        assertEquals(MapImportPreview(MapFileKind.ZIP), preview("Elevate.zip", zip))
        File(dirs.themes, "elevate").mkdirs()
        File(dirs.themes, "elevate/Elevate.xml").writeText("<rendertheme/>")
        assertEquals(MapImportPreview(MapFileKind.ZIP, mayReplaceMore = true), preview("Elevate.zip", zip))
    }

    // macOS-Begleiteinträge und unzulässige Pfade nennt die Vorschau nicht als Karte (der Import überspringt bzw. lehnt sie ab).
    @Test
    fun zipWithMetadataOrUnsafeFirstEntryNamesNoPart() {
        File(dirs.oam, "Germany-North.map").writeBytes(MapsforgeFixture.file(bodyBytes = 10))
        for (first in listOf("__MACOSX/Germany-North.map", "._Germany-North.map", "../Germany-North.map")) {
            val zip = MapsforgeFixture.zip(first to MapsforgeFixture.file())
            assertEquals(first, MapImportPreview(MapFileKind.ZIP, mayReplaceMore = true), preview("x.zip", zip))
        }
    }

    // Der Import liest den fremden Anbieter ein zweites Mal: liefert er jetzt eine andere Art als in der Rückfrage, wird
    // nichts übernommen — sonst ersetzte z. B. eine ZIP Teilkarten, wo eine neue PMTiles-Karte angekündigt war.
    @Test
    fun importRefusesAnotherKindThanTheOneConfirmed() {
        File(dirs.oam, "Germany-North.map").writeBytes(MapsforgeFixture.file(bodyBytes = 10))
        val zip = MapsforgeFixture.zip("Germany-North_oam.osm.map" to MapsforgeFixture.file(bodyBytes = 500))
        val swapped = MapImporter.importInto(dirs, "neu.pmtiles", shared = true, freeSpace = plenty, expected = MapFileKind.PMTILES) { zip.inputStream() }
        assertEquals(MapImport.Failed(MapImportError.READ_FAILED), swapped)
        assertEquals(10L + MapsforgeHeader.SIZE, File(dirs.oam, "Germany-North.map").length()) // nicht ersetzt
        assertEquals(listOf("Germany-North.map"), allFiles())
        val same = MapImporter.importInto(dirs, "neu.pmtiles", shared = true, freeSpace = plenty, expected = MapFileKind.PMTILES) { PmtilesFixture.file().inputStream() }
        assertEquals("neu.pmtiles", (same as MapImport.Ok).file.name)
    }

    // Die Bestätigung gilt für genau eine Quelle und genau einen Import.
    @Test
    fun confirmationIsForOneSourceAndOneImport() {
        MapImporter.confirmShared("content://fremde.app/karten/1", "neu.pmtiles", MapFileKind.PMTILES)
        assertNull(MapImporter.takeConfirmed("content://fremde.app/karten/2"))
        val taken = MapImporter.takeConfirmed("content://fremde.app/karten/1")
        assertEquals("neu.pmtiles", taken?.displayName)
        assertEquals(MapFileKind.PMTILES, taken?.kind)
        assertNull(MapImporter.takeConfirmed("content://fremde.app/karten/1"))
    }

    @Test
    fun unreadableSourceGivesNoPreview() {
        assertNull(MapImporter.preview(dirs, "x.pmtiles") { null })
        assertNull(MapImporter.preview(dirs, "x.pmtiles") { throw SecurityException("Zugriff entzogen") })
        assertNull(MapImporter.preview(dirs, "x.pmtiles") { throw java.io.IOException("weg") })
        // Abgeschnittene ZIP: die Art ist erkannt, den ersten Eintrag liest erst der Import (und meldet die kaputte ZIP).
        assertEquals(MapImportPreview(MapFileKind.ZIP), preview("kaputt.zip", MapsforgeFixture.zip("a.map" to MapsforgeFixture.file()).copyOf(12)))
    }

    // Die Vorschau liest nur den Anfang, egal wie lang der fremde Strom ist.
    @Test
    fun previewReadsOnlyTheBeginningOfTheStream() {
        val incompressible = ByteArray(8 * 1024 * 1024).also { kotlin.random.Random(1).nextBytes(it) }
        val sources = mapOf(
            "pmtiles" to PmtilesFixture.file(bodyBytes = 8 * 1024 * 1024),
            "zip mit „Ordner“, der Inhalt mitbringt" to MapsforgeFixture.zip("ordner/" to incompressible, "a.map" to MapsforgeFixture.file()),
        )
        for ((label, bytes) in sources) {
            val counted = Counting(bytes)
            MapImporter.preview(dirs, "x") { counted }
            assertTrue("$label: gelesen ${counted.bytes} Byte", counted.bytes <= 128 * 1024)
        }
    }

    private class Counting(bytes: ByteArray) : FilterInputStream(ByteArrayInputStream(bytes)) {
        var bytes = 0L
        override fun read(): Int = super.read().also { if (it >= 0) bytes++ }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) bytes += it }
    }
}
