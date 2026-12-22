package de.ctreitges.locuscraft.map

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.random.Random

/**
 * OpenAndroMaps- und Elevate-ZIPs übernehmen (Mapsforge Teil 2, PFLICHT:bedrohungsmodell): je Bedrohung ein Test —
 * Zip-Slip, Größenbombe, Speicher voll (vorher und mittendrin), kaputte ZIP, ZIP ohne Karte — und immer ohne Reste.
 */
class OamImporterTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val oam by lazy { tmp.newFolder("oam") }
    private val themes by lazy { tmp.newFolder("themes") }
    private val dirs by lazy { MapDirs(tmp.newFolder("maps"), oam, themes) }
    private val plenty: (File) -> Long = { 50_000_000_000 }

    private fun importZip(bytes: ByteArray, free: (File) -> Long = plenty) =
        OamImporter.importZip(oam, themes, bytes.inputStream(), free)

    private fun leftovers(): List<String> =
        tmp.root.walkTopDown().filter { it.name.endsWith(MapFiles.PART_EXTENSION) }.map { it.name }.toList()

    private val elevateXml = """<?xml version="1.0"?>
        <rendertheme xmlns="http://mapsforge.org/renderTheme" version="5"><stylemenu id="elv-menu" defaultvalue="elv-hiking"/></rendertheme>
    """.trimIndent().toByteArray()

    @Test
    fun oamZipBecomesPartWithCleanName() {
        val map = MapsforgeFixture.file(bodyBytes = 5_000)
        val result = importZip(MapsforgeFixture.zip("Germany-North_oam.osm.map" to map))
        val file = (result as MapImport.OamParts).files.single()
        assertEquals("Germany-North.map", file.name)
        assertEquals(oam, file.parentFile)
        assertEquals("voller Erfolg", null, result.skipped)
        assertArrayEquals(map, file.readBytes())
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test
    fun oamZipWithSizeInLocalHeaderLikeTheRealDownload() {
        val map = MapsforgeFixture.file(bodyBytes = 3_000)
        val result = importZip(MapsforgeFixture.zipWithDeclaredSize("Germany-Mid_oam.osm.map", map, map.size))
        assertEquals("Germany-Mid.map", (result as MapImport.OamParts).files.single().name)
    }

    @Test
    fun sameNameReplacesThePart() {
        importZip(MapsforgeFixture.zip("Germany-South_oam.osm.map" to MapsforgeFixture.file(bodyBytes = 10)))
        val newer = MapsforgeFixture.file(bodyBytes = 20)
        importZip(MapsforgeFixture.zip("Germany-South_oam.osm.map" to newer))
        assertEquals(listOf("Germany-South.map"), oam.list()!!.toList())
        assertArrayEquals(newer, File(oam, "Germany-South.map").readBytes())
    }

    // --- Zip-Slip ------------------------------------------------------------------------------------------------

    @Test
    fun zipSlipIsRejectedAndNothingLandsOutside() {
        for (evil in listOf("../evil.xml", "ele-res/../../evil.svg", "/abs/evil.xml", "ele-res\\..\\evil.svg", "C:evil.xml")) {
            val result = importZip(MapsforgeFixture.zip("ele-res/ok.svg" to ByteArray(10), evil to "boom".toByteArray()))
            assertEquals(evil, MapImport.Failed(MapImportError.UNSAFE_ZIP), result)
        }
        assertFalse(File(tmp.root, "evil.xml").exists())
        assertFalse(File(themes.parentFile, "evil.svg").exists())
        assertEquals(emptyList<String>(), themes.list()!!.toList())
    }

    @Test
    fun mapNameInsideFoldersOnlyKeepsTheLastPart() {
        val result = importZip(MapsforgeFixture.zip("../../Germany-North_oam.osm.map" to MapsforgeFixture.file()))
        // „..“ im Pfad ist schon verdächtig genug: abgelehnt, nicht umbenannt.
        assertEquals(MapImport.Failed(MapImportError.UNSAFE_ZIP), result)
        val nested = importZip(MapsforgeFixture.zip("maps/v5/Germany-North_oam.osm.map" to MapsforgeFixture.file()))
        assertEquals(File(oam, "Germany-North.map"), (nested as MapImport.OamParts).files.single())
    }

    @Test
    fun safePathRules() {
        assertTrue(OamImporter.isSafePath("ele-res/p_camp_site.svg"))
        assertTrue(OamImporter.isSafePath("Elevate.xml"))
        assertTrue(OamImporter.isSafePath("a..b.svg")) // zwei Punkte im Namen sind kein Abschnitt „..“
        listOf("", "/etc/passwd", "../x", "a/../../x", "a\\b", "C:x", "a\u0000b").forEach {
            assertFalse(it, OamImporter.isSafePath(it))
        }
    }

    // --- Größenbombe -------------------------------------------------------------------------------------------

    @Test
    fun mapLargerThanDeclaredIsABomb() {
        val map = MapsforgeFixture.file(bodyBytes = 200_000)
        val result = importZip(MapsforgeFixture.zipWithDeclaredSize("x_oam.osm.map", map, declaredSize = 1_000))
        assertEquals(MapImport.Failed(MapImportError.UNSAFE_ZIP), result)
        assertEquals(emptyList<String>(), oam.list()!!.toList())
    }

    @Test
    fun themeOverItsSizeLimitIsABomb() {
        val zeros = ByteArray((OamImporter.MAX_THEME_BYTES + 1).toInt()) // packt auf wenige KB
        val result = importZip(MapsforgeFixture.zip("ele-res/big.svg" to zeros, "Elevate.xml" to elevateXml))
        assertEquals(MapImport.Failed(MapImportError.UNSAFE_ZIP), result)
        assertEquals(emptyList<String>(), themes.list()!!.toList())
    }

    @Test
    fun themeWithTooManyEntriesIsABomb() {
        val many = (0..OamImporter.MAX_THEME_ENTRIES).map { "ele-res/$it.svg" to ByteArray(1) }.toTypedArray()
        assertEquals(MapImport.Failed(MapImportError.UNSAFE_ZIP), importZip(MapsforgeFixture.zip(*many)))
        assertEquals(emptyList<String>(), themes.list()!!.toList())
    }

    // --- Speicher voll -----------------------------------------------------------------------------------------

    @Test
    fun tooLittleSpaceBeforeWritingIsReported() {
        val map = MapsforgeFixture.file(bodyBytes = 1_000)
        val result = importZip(MapsforgeFixture.zipWithDeclaredSize("x.map", map, map.size)) { OamImporter.RESERVE_BYTES + 500 }
        assertEquals(MapImport.Failed(MapImportError.NO_SPACE), result)
        assertEquals(emptyList<String>(), oam.list()!!.toList())
    }

    @Test
    fun spaceRunningOutWhileWritingStopsAndCleansUp() {
        var calls = 0
        val shrinking: (File) -> Long = { if (calls++ == 0) 50_000_000_000 else OamImporter.RESERVE_BYTES - 1 }
        val map = MapsforgeFixture.file(bodyBytes = (OamImporter.SPACE_CHECK_BYTES + 1_000).toInt())
        val result = importZip(MapsforgeFixture.zip("x.map" to map), shrinking)
        assertEquals(MapImport.Failed(MapImportError.NO_SPACE), result)
        assertTrue("freier Platz mittendrin geprüft", calls >= 2)
        assertEquals(emptyList<String>(), oam.list()!!.toList())
    }

    // --- Kaputte ZIP, keine Karte ------------------------------------------------------------------------------

    @Test
    fun truncatedZipIsBrokenAndLeavesNothing() {
        // Zufallsbytes packen nicht: die Hälfte der ZIP endet sicher mitten in den Kartendaten.
        val map = MapsforgeFixture.file(bodyBytes = 10) + Random(1).nextBytes(100_000)
        val whole = MapsforgeFixture.zip("Germany-North_oam.osm.map" to map)
        val result = importZip(whole.copyOf(whole.size / 2))
        assertEquals(MapImport.Failed(MapImportError.BROKEN_ZIP), result)
        assertEquals(emptyList<String>(), oam.list()!!.toList())
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test
    fun zipWithoutMapOrThemeIsReported() {
        assertEquals(MapImport.Failed(MapImportError.NO_MAP_IN_ZIP), importZip(MapsforgeFixture.zip("liesmich.txt" to "hallo".toByteArray())))
        assertEquals(MapImport.Failed(MapImportError.NO_MAP_IN_ZIP), importZip(MapsforgeFixture.zip()))
        // .map-Name, aber keine Mapsforge-Datei:
        assertEquals(MapImport.Failed(MapImportError.NO_MAP_IN_ZIP), importZip(MapsforgeFixture.zip("x.map" to ByteArray(500) { 7 })))
        assertEquals(emptyList<String>(), oam.list()!!.toList())
        assertEquals(emptyList<String>(), themes.list()!!.toList())
    }

    // --- Elevate ---------------------------------------------------------------------------------------------

    @Test
    fun elevateZipBecomesThemeFolderAndReplacesTheOldOne() {
        val zip = MapsforgeFixture.zip(
            "ele-res/" to ByteArray(0),
            "ele-res/p_camp_site.svg" to "<svg/>".toByteArray(),
            "Elements.xml" to elevateXml,
            "Elevate.xml" to elevateXml,
            "read_me_elevate.txt" to "Lizenz".toByteArray(),
        )
        val dir = (importZip(zip) as MapImport.Theme).dir
        assertEquals(File(themes, OamImporter.ELEVATE_DIR), dir)
        assertTrue(File(dir, "ele-res/p_camp_site.svg").isFile)
        assertTrue(File(dir, OamImporter.ELEVATE_FILE).isFile)

        File(dir, "alt.txt").writeText("vom alten Stil")
        importZip(zip)
        assertFalse("alter Stil ersetzt", File(dir, "alt.txt").exists())
        assertEquals(listOf(OamImporter.ELEVATE_DIR), themes.list()!!.toList())
    }

    @Test
    fun elevateXmlThatIsNoRenderThemeIsNoTheme() {
        val result = importZip(MapsforgeFixture.zip("Elevate.xml" to "<gpx/>".toByteArray()))
        assertEquals(MapImport.Failed(MapImportError.NO_MAP_IN_ZIP), result)
        assertEquals(emptyList<String>(), themes.list()!!.toList())
    }

    // --- Weiche im MapImporter -------------------------------------------------------------------------------

    @Test
    fun importerRecognizesKindByContent() {
        val zip = MapsforgeFixture.zip("Germany-Mid_oam.osm.map" to MapsforgeFixture.file())
        assertEquals(listOf(File(oam, "Germany-Mid.map")), (MapImporter.importInto(dirs, "egal.bin", freeSpace = plenty) { zip.inputStream() } as MapImport.OamParts).files)
        val loose = MapImporter.importInto(dirs, "Germany-South_oam.osm.map", freeSpace = plenty) { MapsforgeFixture.file().inputStream() }
        assertEquals(listOf(File(oam, "Germany-South.map")), (loose as MapImport.OamParts).files)
        val pm = MapImporter.importInto(dirs, "eifel.pmtiles", freeSpace = plenty) { PmtilesFixture.file().inputStream() }
        assertEquals(File(dirs.pmtiles, "eifel.pmtiles"), (pm as MapImport.Ok).file)
        val shared = MapImporter.importInto(dirs, "karte", shared = true, freeSpace = plenty) { PmtilesFixture.file().inputStream() }
        assertEquals("karte.pmtiles", (shared as MapImport.Ok).file.name)
        assertEquals(MapImport.Failed(MapImportError.READ_FAILED), MapImporter.importInto(dirs, "x.zip") { null })
        assertEquals(MapImport.Failed(MapImportError.NOT_PMTILES), MapImporter.importInto(dirs, "x.txt") { "hallo".byteInputStream() })
    }

    /** /code-review PR #40: zwei lose Karten ohne brauchbaren Namen überschrieben sich gegenseitig. */
    @Test
    fun looseMapsWithoutUsableNameDoNotOverwriteEachOther() {
        val first = MapImporter.importInto(dirs, null, freeSpace = plenty) { MapsforgeFixture.file(bodyBytes = 10).inputStream() }
        val second = MapImporter.importInto(dirs, "karte", freeSpace = plenty) { MapsforgeFixture.file(bodyBytes = 20).inputStream() }
        val names = listOf(first, second).map { (it as MapImport.OamParts).files.single().name }
        assertTrue(names.toString(), names.all { it.startsWith("OpenAndroMaps") && it.endsWith(".map") })
        assertEquals(2, oam.list()!!.size)
    }

    // --- /code-review PR #40: Teilerfolg und Begleiteinträge ----------------------------------------------------

    @Test
    fun macAppleDoubleEntriesAreSkipped() {
        for (order in listOf(true, false)) {
            oam.listFiles()!!.forEach { it.delete() }
            val ghost = "__MACOSX/._Germany-North_oam.osm.map" to ByteArray(4096) { 1 }
            val real = "Germany-North_oam.osm.map" to MapsforgeFixture.file()
            val zip = if (order) MapsforgeFixture.zip(ghost, real) else MapsforgeFixture.zip(real, ghost)
            val result = importZip(zip)
            assertEquals("Reihenfolge $order", listOf(File(oam, "Germany-North.map")), (result as MapImport.OamParts).files)
        }
    }

    @Test
    fun mapEntryWithoutMapsforgeHeaderIsSkippedWhenARealMapFollows() {
        val result = importZip(MapsforgeFixture.zip("liesmich.map" to ByteArray(500) { 7 }, "Germany-Mid_oam.osm.map" to MapsforgeFixture.file()))
        assertEquals(listOf(File(oam, "Germany-Mid.map")), (result as MapImport.OamParts).files)
        assertEquals(listOf("Germany-Mid.map"), oam.list()!!.toList())
    }

    /** Prüfer Teil 2 (review-t2-r2): Eine große Begleitdatei vor der Karte lief durch die Stil-Grenzen und brach ab. */
    @Test
    fun largeCompanionFileBeforeTheMapDoesNotStopTheImport() {
        val poi = ByteArray((OamImporter.MAX_THEME_BYTES + 1).toInt()) // packt auf wenige KB
        val result = importZip(MapsforgeFixture.zip("Germany-Mid_oam.osm.poi" to poi, "Germany-Mid_oam.osm.map" to MapsforgeFixture.file()))
        assertEquals(listOf(File(oam, "Germany-Mid.map")), (result as? MapImport.OamParts)?.files)
        assertEquals(emptyList<String>(), themes.list()!!.toList())
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test
    fun manyCompanionEntriesBeforeTheMapDoNotStopTheImport() {
        val many = (0..OamImporter.MAX_THEME_ENTRIES).map { "extra/$it.txt" to ByteArray(1) }.toTypedArray()
        val result = importZip(MapsforgeFixture.zip(*many, "Germany-Mid_oam.osm.map" to MapsforgeFixture.file()))
        assertEquals(listOf(File(oam, "Germany-Mid.map")), (result as? MapImport.OamParts)?.files)
        assertEquals(emptyList<String>(), themes.list()!!.toList())
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test
    fun savedPartsAreReportedWhenALaterEntryFails() {
        val unsafe = importZip(MapsforgeFixture.zip("Germany-North_oam.osm.map" to MapsforgeFixture.file(), "../evil.xml" to ByteArray(3)))
        assertEquals(listOf(File(oam, "Germany-North.map")), (unsafe as MapImport.OamParts).files)
        assertEquals("Teilerfolg nennt den Grund", MapImportError.UNSAFE_ZIP, unsafe.skipped)
        assertFalse(File(tmp.root, "evil.xml").exists())

        oam.listFiles()!!.forEach { it.delete() }
        val second = MapsforgeFixture.file(bodyBytes = 10) + Random(2).nextBytes(200_000)
        val whole = MapsforgeFixture.zip("Germany-Mid_oam.osm.map" to MapsforgeFixture.file(), "Germany-South_oam.osm.map" to second)
        val cut = importZip(whole.copyOf(whole.size - 50_000)) // endet mitten im zweiten Teil
        assertEquals(listOf(File(oam, "Germany-Mid.map")), (cut as MapImport.OamParts).files)
        assertEquals(MapImportError.BROKEN_ZIP, cut.skipped)
        assertEquals(listOf("Germany-Mid.map"), oam.list()!!.toList())
        assertEquals(emptyList<String>(), leftovers())
    }
}
