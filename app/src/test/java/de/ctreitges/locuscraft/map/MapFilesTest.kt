package de.ctreitges.locuscraft.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MapFilesTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun keepsSimplePmtilesName() {
        assertEquals("eifel.pmtiles", MapFiles.targetName("eifel.pmtiles"))
    }

    @Test
    fun replacesUnsafeCharactersAndAcceptsUpperCase() {
        assertEquals("Eifel_Sued_2026.PMTILES", MapFiles.targetName("Eifel Süd 2026.PMTILES"))
        assertEquals("Strasse_Oel_Aerger.pmtiles", MapFiles.targetName("Straße Öl Ärger.pmtiles"))
        assertEquals("Karte___.pmtiles", MapFiles.targetName("Karte €ł.pmtiles"))
    }

    @Test
    fun stripsPathParts() {
        assertEquals("x.pmtiles", MapFiles.targetName("../../x.pmtiles"))
    }

    @Test
    fun rejectsOtherFilesAndMissingNames() {
        assertNull(MapFiles.targetName("eifel.map"))
        assertNull(MapFiles.targetName("eifel.pmtiles.zip"))
        assertNull(MapFiles.targetName(".pmtiles"))
        assertNull(MapFiles.targetName(null))
    }

    @Test
    fun newestPicksLatestPmtilesAndIgnoresOthers() {
        val dir = tmp.root
        tmp.newFile("old.pmtiles").setLastModified(1_000_000)
        tmp.newFile("new.pmtiles").setLastModified(2_000_000)
        tmp.newFile("newer.pmtiles.part").setLastModified(3_000_000)
        assertEquals("new.pmtiles", MapFiles.newest(dir)?.name)
    }

    @Test
    fun newestIsNullForEmptyOrMissingDir() {
        assertNull(MapFiles.newest(tmp.root))
        assertNull(MapFiles.newest(tmp.root.resolve("missing")))
    }

    @Test
    fun activeIsChosenMapEvenIfOlder() {
        tmp.newFile("eifel.pmtiles").setLastModified(1_000_000)
        tmp.newFile("probe.pmtiles").setLastModified(2_000_000)
        assertEquals("eifel.pmtiles", MapFiles.active(tmp.root, "eifel.pmtiles")?.name)
    }

    @Test
    fun activeFallsBackToNewestWithoutOrWithVanishedChoice() {
        tmp.newFile("eifel.pmtiles").setLastModified(1_000_000)
        tmp.newFile("probe.pmtiles").setLastModified(2_000_000)
        assertEquals("probe.pmtiles", MapFiles.active(tmp.root, null)?.name)
        assertEquals("probe.pmtiles", MapFiles.active(tmp.root, "geloescht.pmtiles")?.name)
        // Eine liegengebliebene Zwischendatei ist nie aktiv, auch nicht per Name.
        tmp.newFile("x.pmtiles.part")
        assertEquals("probe.pmtiles", MapFiles.active(tmp.root, "x.pmtiles.part")?.name)
        assertNull(MapFiles.active(tmp.root.resolve("missing"), "eifel.pmtiles"))
    }

    @Test
    fun listSortsByNameWithSizeTitleAndArea() {
        tmp.newFile("eifel.pmtiles").writeBytes(PmtilesFixture.file(bodyBytes = 1000))
        tmp.newFile("Ahr_Tal.pmtiles").writeBytes(PmtilesFixture.file(PmtilesFixture.withBounds(6.9, 50.3, 7.2, 50.6), bodyBytes = 10))
        tmp.newFile("kaputt.pmtiles").writeBytes(ByteArray(20))
        tmp.newFile("import-1.part").writeBytes(PmtilesFixture.file())
        val maps = MapFiles.list(tmp.root)
        assertEquals(listOf("Ahr Tal", "eifel", "kaputt"), maps.map { it.title })
        assertEquals(1127L, maps[1].sizeBytes)
        assertEquals(6.9, maps[0].bounds!!.west, 1e-7)
        assertNull(maps[2].bounds)
    }

    @Test
    fun removeLeftoversDeletesOnlyPartFiles() {
        tmp.newFile("eifel.pmtiles")
        tmp.newFile("eifel.pmtiles.part")
        tmp.newFile("import-123.part")
        MapFiles.removeLeftovers(tmp.root)
        assertEquals(listOf("eifel.pmtiles"), tmp.root.list()!!.toList())
    }

    // --- OpenAndroMaps (Mapsforge Teil 2) -------------------------------------------------------------------------

    @Test
    fun oamNameDropsSuffixAndFolders() {
        assertEquals("Germany-North.map", MapFiles.oamTargetName("Germany-North_oam.osm.map"))
        assertEquals("Germany-Mid.map", MapFiles.oamTargetName("v5/germany/Germany-Mid_OAM.osm.MAP"))
        assertEquals("Suedtirol.map", MapFiles.oamTargetName("Südtirol.map"))
        assertEquals("x.map", MapFiles.oamTargetName("..\\..\\x.map"))
        assertNull(MapFiles.oamTargetName("Germany.zip"))
        assertNull(MapFiles.oamTargetName(".map"))
        assertNull(MapFiles.oamTargetName("_oam.osm.map"))
        assertNull(MapFiles.oamTargetName(null))
    }

    @Test
    fun oamPartsAreListedWithAreaAndTitle() {
        val dir = tmp.newFolder("oam")
        dir.resolve("Germany-North.map").writeBytes(MapsforgeFixture.file(MapBounds(5.7, 50.11, 15.201, 55.1511)))
        dir.resolve("Germany-Mid.map").writeBytes(MapsforgeFixture.file())
        dir.resolve("kaputt.map").writeBytes(ByteArray(10))
        dir.resolve("import-1.part").writeBytes(MapsforgeFixture.file())
        val parts = MapFiles.oamParts(dir)
        assertEquals(listOf("Germany-Mid", "Germany-North", "kaputt"), parts.map { it.title })
        assertEquals(MapsforgeFixture.GERMANY_MID, parts[0].bounds)
        assertNull(parts[2].bounds)
    }

    @Test
    fun activeSourceFollowsChoiceAndFallsBack() {
        val pm = tmp.newFolder("maps")
        pm.resolve("eifel.pmtiles").apply { writeBytes(PmtilesFixture.file()); setLastModified(1_000_000) }
        val oamDir = tmp.newFolder("oam")
        oamDir.resolve("Germany-Mid.map").writeBytes(MapsforgeFixture.file())
        val parts = MapFiles.oamParts(oamDir)
        val theme = tmp.newFile("Elevate.xml")

        val oam = MapFiles.activeSource(pm, parts, theme, MapFiles.OAM_CHOICE) as MapSource.OpenAndroMaps
        assertEquals(theme, oam.theme)
        assertEquals(MapKind.MAPSFORGE, oam.kind)
        assertEquals(MapsforgeFixture.GERMANY_MID, oam.bounds)
        assertEquals("eifel.pmtiles", MapFiles.activeSource(pm, parts, theme, "eifel.pmtiles")?.name)
        // Ohne Wahl wie bisher die neueste PMTiles-Karte; OAM gewählt, aber ohne Teile: PMTiles.
        assertEquals("eifel.pmtiles", MapFiles.activeSource(pm, parts, null, null)?.name)
        assertEquals("eifel.pmtiles", MapFiles.activeSource(pm, emptyList(), null, MapFiles.OAM_CHOICE)?.name)
        // Nur OAM da: OAM, auch ohne Wahl.
        pm.resolve("eifel.pmtiles").delete()
        assertEquals(MapSource.OAM_TITLE, MapFiles.activeSource(pm, parts, null, null)?.name)
        assertNull(MapFiles.activeSource(pm, emptyList(), null, null))
    }

    @Test
    fun removeLeftoversAlsoDeletesUnfinishedThemeFolders() {
        tmp.newFolder("elevate")
        tmp.newFolder("import-7.part").resolve("Elevate.xml").writeText("x")
        tmp.newFolder("old-8.part")
        MapFiles.removeLeftovers(tmp.root)
        assertEquals(listOf("elevate"), tmp.root.list()!!.toList())
    }
}
