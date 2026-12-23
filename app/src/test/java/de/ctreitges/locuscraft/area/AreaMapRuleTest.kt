package de.ctreitges.locuscraft.area

import de.ctreitges.locuscraft.map.MapBounds
import de.ctreitges.locuscraft.map.MapFiles
import de.ctreitges.locuscraft.share.GeoBox
import de.ctreitges.locuscraft.track.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.time.Instant

/** Zeile „Karte“: die echten Fälle aus data-and-guides.md A.5, je Fall mit Kartendateien auf der Platte. */
class AreaMapRuleTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val oam by lazy { folder.newFolder("oam") }
    private val pmtiles by lazy { folder.newFolder("pmtiles") }
    private val now = ms("2026-12-23T12:00:00Z")
    private val fresh = ms("2026-12-01T00:00:00Z")
    private val twoYearsOld = ms("2024-12-01T00:00:00Z")

    private fun ms(time: String) = Instant.parse(time).toEpochMilli()

    private fun map(name: String, bounds: MapBounds, madeMs: Long = fresh, isMap: (GeoPoint) -> Boolean = { true }) =
        AreaMapFixture.openAndroMap(File(oam, "$name.map"), bounds, madeMs, isMap = isMap)

    /** Einer der drei Teile: Karte ist nur auf deutschem Land, nicht im ganzen Rechteck. */
    private fun part(part: MapPart, madeMs: Long = fresh) = map(part.fileName, part.bounds, madeMs, GermanyOutline::contains)

    /** Wie die echte Karte: Das Rechteck reicht bis Metz und Gießen, die Karte nicht. */
    private fun rhinelandPalatinate(madeMs: Long = fresh) =
        map("Rheinland-Pfalz", MapBounds(6.0, 48.9, 8.7, 51.0), madeMs) { GermanyOutline.contains(it) && it.lat > 49.1 && it.lon < 8.35 }

    /** Kopf heil, Datei kürzer als dort angegeben. */
    private fun File.truncate() = also { file -> RandomAccessFile(file, "rw").use { it.setLength(file.length() - 1) } }

    private fun maps(chosen: String? = MapFiles.OAM_CHOICE) = PhoneMaps.read(pmtiles, oam, chosen)

    private fun row(lat: Double, lon: Double, edge: Double = 1.0, chosen: String? = MapFiles.OAM_CHOICE) =
        MapRow.of(AreaRegion.visible(GeoBox(lat - edge / 2, lon - edge / 2, lat + edge / 2, lon + edge / 2)), maps(chosen), now)

    private fun trier() = row(49.76, 6.64)
    private fun metz() = row(49.12, 6.18)
    private fun giessen() = row(50.58, 8.67)
    private fun munich() = row(48.14, 11.58)
    private fun hamburg() = row(53.55, 10.0)

    private val present = MapRow(MapCase.SHOWN, DataState.PRESENT)

    private fun missing(part: MapPart) = MapRow(MapCase.MISSING, DataState.MISSING, part)

    // Wo die Karte da ist

    @Test
    fun aStateMapCountsWhereItHasData() {
        rhinelandPalatinate()
        assertEquals("Trier: kein Rat zum Laden", present, trier())
        assertEquals("Metz: im Rechteck, aber ohne Daten", MapRow(MapCase.PARTIAL_ONLY, DataState.PARTIAL), metz())
        assertEquals("Gießen: Rand noch auf der Karte", MapRow(MapCase.PARTIAL, DataState.PARTIAL, MapPart.MID), giessen())
    }

    /** Dieselben drei Stellen an der echten Karte; nur dort, wo sie liegt (`LC_OAM_MAP`), die CI hat sie nicht. */
    @Test
    fun theRealStateMapGivesTheSameAnswers() {
        val real = System.getenv("LC_OAM_MAP")?.let(::File)
        assumeTrue("ohne echte Karte", real?.isFile == true)
        Files.createSymbolicLink(File(oam, "Rheinland-Pfalz.map").toPath(), real!!.toPath())
        assertEquals(emptyList<String>(), maps().broken)
        assertEquals(present, trier())
        assertEquals(MapCase.PARTIAL_ONLY, metz().case)
        assertEquals(MapRow(MapCase.PARTIAL, DataState.PARTIAL, MapPart.MID), giessen())
        assertEquals("Hergestellt am 1.12.2026", "2026-12-01", Instant.ofEpochMilli(maps().files.single().madeMs).toString().take(10))
    }

    @Test
    fun aForeignMapCountsWithoutLookingAtTheBorder() {
        map("Austria", MapBounds(9.5, 46.3, 17.2, 49.05)) { it.lat < 47.5 }
        assertEquals("Mitte in Tirol, halber Ausschnitt in Bayern", present, row(47.3, 11.4))
    }

    @Test
    fun southCountsAsFarAsItReachesOverTheBorder() {
        map(MapPart.SOUTH.fileName, MapPart.SOUTH.bounds) { it.lat > 47.35 }
        assertEquals("knapp hinter der Grenze", present, row(47.37, 11.4))
        assertEquals("weiter in Tirol", MapRow(MapCase.PARTIAL_ONLY, DataState.PARTIAL), row(47.15, 11.4))
    }

    @Test
    fun atSeaThereIsNoMapButOnAnIslandThereIs() {
        map(MapPart.NORTH.fileName, MapPart.NORTH.bounds) { it.lat < 53.4 || it.lat in 54.1..54.25 && it.lon in 7.8..7.95 }
        assertEquals(MapRow(MapCase.NOTHING_HERE, DataState.UNAVAILABLE), row(54.5, 6.6, edge = 0.5))
        assertEquals("Helgoland", present, row(54.18, 7.88, edge = 0.5))
    }

    // Nichts da

    @Test
    fun withoutAMapTheCenterDecidesWhatIsOffered() {
        assertEquals(missing(MapPart.NORTH), hamburg())
        assertEquals(missing(MapPart.MID), trier())
        assertEquals(missing(MapPart.SOUTH), munich())
        assertEquals("Kehl, halb in Frankreich", missing(MapPart.SOUTH), row(48.57, 7.9))
        assertEquals("Straßburg, deutscher Rand", MapRow(MapCase.GERMAN_EDGE, DataState.MISSING, MapPart.SOUTH), row(48.57, 7.6))
        assertEquals("Paris", MapRow(MapCase.ABROAD, DataState.MISSING), row(48.86, 2.35))
    }

    /** Mitte in Luxemburg auf Höhe von „Mitte“, der nächste deutsche Punkt entscheidet; ist dessen Teil da, der andere. */
    @Test
    fun atTheGermanEdgeTheNearestPartIsOffered() {
        assertEquals(MapRow(MapCase.GERMAN_EDGE, DataState.MISSING, MapPart.MID), row(49.7, 6.1))
        map(MapPart.MID.fileName, MapPart.MID.bounds) { false }
        assertEquals("Mitte ist schon da", MapRow(MapCase.GERMAN_EDGE, DataState.MISSING, MapPart.SOUTH), row(49.7, 6.1))
        map(MapPart.SOUTH.fileName, MapPart.SOUTH.bounds) { false }
        assertEquals("beide sind da", MapRow(MapCase.NOTHING_HERE, DataState.UNAVAILABLE), row(49.7, 6.1))
    }

    @Test
    fun aPartThatIsAlreadyHereIsNotOfferedAgain() {
        map(MapPart.MID.fileName, MapPart.MID.bounds) { it.lon < 8.3 }
        assertEquals(MapRow(MapCase.PARTIAL_ONLY, DataState.PARTIAL), giessen())
    }

    // Mehrere Karten

    @Test
    fun anotherMapThatIsNotChosen() {
        AreaMapFixture.pmtiles(File(pmtiles, "eifel.pmtiles"), MapBounds(5.85, 49.85, 7.45, 50.85))
        assertEquals("eigene Karte der Eifel", present, row(50.35, 6.95, chosen = "eifel.pmtiles"))
        part(MapPart.MID)
        assertEquals(
            "die gewählte Karte reicht hier nicht",
            MapRow(MapCase.NOT_CHOSEN, DataState.PRESENT, choice = MapFiles.OAM_CHOICE), row(50.58, 8.67, chosen = "eifel.pmtiles"),
        )
        assertEquals("gewählt und passend", present, row(50.35, 6.95))
        File(oam, "Germany-Mid.map").delete()
        part(MapPart.SOUTH)
        assertEquals(MapRow(MapCase.NOT_CHOSEN, DataState.PRESENT, choice = "eifel.pmtiles"), row(50.7, 6.95))
    }

    @Test
    fun aWorldOverviewIsNoHikingMap() {
        AreaMapFixture.pmtiles(File(pmtiles, "welt.pmtiles"), MapBounds(-180.0, -85.0, 180.0, 85.0), maxZoom = 11)
        assertEquals(missing(MapPart.MID), row(50.35, 6.95, chosen = "welt.pmtiles"))
        AreaMapFixture.pmtiles(File(pmtiles, "welt.pmtiles"), MapBounds(-180.0, -85.0, 180.0, 85.0), maxZoom = 12)
        assertEquals(present, row(50.35, 6.95, chosen = "welt.pmtiles"))
    }

    @Test
    fun aMapAcrossTheDateLine() {
        AreaMapFixture.pmtiles(File(pmtiles, "fidschi.pmtiles"), MapBounds(177.0, -19.0, -179.0, -16.0))
        for (lon in listOf(179.9, -179.9)) assertEquals("$lon", present, row(-17.5, lon, chosen = "fidschi.pmtiles"))
        assertEquals(MapCase.ABROAD, row(-17.5, 175.0, chosen = "fidschi.pmtiles").case)
    }

    // Alt

    private fun old(part: MapPart?, sinceMs: Long = twoYearsOld) = MapRow(MapCase.SHOWN, DataState.OLD, part, sinceMs = sinceMs)

    @Test
    fun anOldPartCanBeLoadedAgainAStateMapCannot() {
        rhinelandPalatinate(twoYearsOld)
        assertEquals("Landeskarte: Stand ohne Knopf", old(null), trier())
        part(MapPart.MID, twoYearsOld)
        assertEquals("Hessen", old(MapPart.MID), row(50.58, 9.2))
    }

    /** Auflage: Zwei alte Teile an der Kartenmitte, „Neu laden“ holt den nach der Kartenmitte. */
    @Test
    fun ofTwoOldPartsTheOneOfTheCenterIsLoadedAgain() {
        MapPart.entries.forEach { part(it, twoYearsOld) }
        assertEquals("nördlich von 49,6 Grad", old(MapPart.MID), row(49.8, 8.6))
        assertEquals("südlich davon", old(MapPart.SOUTH), row(49.3, 8.6))
        assertEquals("ab 51,2 Grad", old(MapPart.NORTH), row(51.3, 9.5))
        assertEquals(old(MapPart.MID), row(51.0, 9.5))
    }

    @Test
    fun theYoungestMapOfTheCenterCounts() {
        part(MapPart.MID, twoYearsOld)
        rhinelandPalatinate(fresh)
        assertEquals(present, trier())
        val younger = ms("2025-03-01T00:00:00Z")
        rhinelandPalatinate(younger)
        assertEquals("Stand der jüngeren, neu zu laden ist nur der Teil", old(MapPart.MID, younger), trier())
    }

    @Test
    fun oldAfterEighteenMonthsAndNeverWhenTheDayIsUnknown() {
        fun state(madeMs: Long) = part(MapPart.MID, madeMs).let { trier().state }
        assertEquals(DataState.OLD, state(ms("2025-06-23T12:00:00Z")))
        assertEquals(DataState.PRESENT, state(ms("2025-06-23T12:00:01Z")))
        assertEquals("kein Tag im Kopf", DataState.PRESENT, state(0))
        assertEquals("Tag in der Zukunft", DataState.PRESENT, state(ms("2027-01-01T00:00:00Z")))
        rhinelandPalatinate(twoYearsOld)
        assertEquals("ein Tag ist unbekannt", DataState.PRESENT, state(0))
    }

    @Test
    fun aMapThatIsNotChosenIsNeverCalledOld() {
        AreaMapFixture.pmtiles(File(pmtiles, "alpen.pmtiles"), MapBounds(10.0, 46.0, 12.0, 47.0))
        part(MapPart.MID, twoYearsOld)
        assertEquals(DataState.PRESENT, row(49.76, 6.64, chosen = "alpen.pmtiles").state)
    }

    // Kaputt

    /** Auflage AREADATA-KAPUTT: Eine kaputte Germany-North zählt nur in ihrem eingebauten Gebiet. */
    @Test
    fun aBrokenPartCountsOnlyInItsOwnArea() {
        File(oam, "Germany-North.map").writeText("Unsinn") // Kopf unlesbar: Das Rechteck steht nicht in der Datei
        assertEquals("München braucht den Süden", missing(MapPart.SOUTH), munich())
        assertEquals("Hamburg: neu laden", MapRow(MapCase.BROKEN, DataState.BROKEN, MapPart.NORTH), hamburg())
        assertEquals(listOf("Germany-North.map"), maps().broken)
        part(MapPart.SOUTH)
        assertEquals("München ist versorgt", present, munich())
    }

    /** Auflage AREADATA-KAPUTT: Eine unbekannte kaputte Datei ändert nichts, auch wenn ihr Rechteck hier liegt. */
    @Test
    fun anUnknownBrokenFileChangesNothing() {
        rhinelandPalatinate().truncate()
        File(oam, "Bayern.map").writeText("Unsinn")
        File(pmtiles, "eifel.pmtiles").writeText("Unsinn")
        assertEquals(setOf("Rheinland-Pfalz.map", "Bayern.map", "eifel.pmtiles"), maps().broken.toSet())
        for (chosen in listOf(MapFiles.OAM_CHOICE, "eifel.pmtiles", null)) {
            assertEquals(missing(MapPart.MID), row(49.76, 6.64, chosen = chosen))
            assertEquals(missing(MapPart.SOUTH), row(48.14, 11.58, chosen = chosen))
            assertEquals(MapCase.ABROAD, row(48.86, 2.35, chosen = chosen).case)
        }
        part(MapPart.MID)
        assertEquals(present, trier())
    }

    @Test
    fun ofTwoBrokenPartsTheOneOfTheCenterIsLoadedAgain() {
        for (part in listOf(MapPart.MID, MapPart.SOUTH)) part(part).truncate()
        assertEquals(MapPart.MID, row(49.8, 8.6).part)
        assertEquals(MapPart.SOUTH, row(49.3, 8.6).part)
    }

    @Test
    fun aGoodMapGoesBeforeABrokenOne() {
        part(MapPart.MID).truncate()
        assertEquals(MapCase.BROKEN, trier().case)
        rhinelandPalatinate()
        assertEquals(present, trier())
        assertEquals("am Rand von Hessen zählt die kaputte", MapCase.BROKEN, giessen().case)
    }

    @Test
    fun whatMakesAMapFileBroken() {
        val whole = AreaMapFixture.openAndroMap(File(oam, "Germany-Mid.map"), MapPart.MID.bounds, fresh, tileBytes = { _, _ -> 0 }).readBytes()
        assertEquals(emptyList<String>(), maps().broken)
        fun isBroken(bytes: ByteArray) = File(oam, "Germany-Mid.map").writeBytes(bytes).let { maps().broken.isNotEmpty() }
        assertTrue("leer", isBroken(ByteArray(0)))
        assertTrue("nur der Anfang", isBroken(whole.copyOf(60)))
        assertTrue("ein Byte zu viel", isBroken(whole + 0))
        assertTrue("falsche Kennung", isBroken(whole.copyOf().also { it[3] = 0 }))
        assertTrue("Kopfgröße unmöglich", isBroken(whole.copyOf().also { it[20] = 0x7f }))
        assertTrue("Kopf zu kurz für seine Tabelle", isBroken(whole.copyOf().also { it[23] = 50; it[22] = 0 }))
        assertTrue("Text länger als der Kopf", isBroken(whole.copyOf().also { it[62] = -1; it[63] = -1; it[64] = -1; it[65] = -1; it[66] = 0x7f }))
        assertTrue("heil", !isBroken(whole))
    }

    @Test
    fun aPmtilesFileIsBrokenWhenItIsTooShort() {
        val file = AreaMapFixture.pmtiles(File(pmtiles, "eifel.pmtiles"), MapBounds(5.85, 49.85, 7.45, 50.85))
        assertEquals(emptyList<String>(), maps().broken)
        file.truncate()
        assertEquals(listOf("eifel.pmtiles"), maps().broken)
        file.writeBytes(ByteArray(0))
        assertEquals(listOf("eifel.pmtiles"), maps().broken)
    }

    // Kachel-Verzeichnis

    /** Nur eine Kachel ist voll: Sie zählt für sich und ihre acht Nachbarn, auch an den Ecken und mit Zusatzfeldern im Kopf. */
    @Test
    fun aFullTileCountsForItsNeighbours() {
        val tile = 360.0 / 4096 // Breite einer Kachel der Fixture
        val bounds = MapBounds(west = 80 * tile, south = 49.0, east = 90 * tile - 1e-6, north = 50.0) // 10 Spalten ab der Kante
        fun lon(column: Int) = (80 + column + 0.5) * tile
        for (extras in listOf(false, true)) {
            for ((full, expected) in listOf(0 to 0..1, 5 to 4..6, 9 to 8..9)) {
                AreaMapFixture.openAndroMap(File(oam, "a.map"), bounds, fresh, extras, tileBytes = { column, _ -> if (column == full) 1000 else 999 })
                val shown = (0..9).filter { maps().files.single().shows(GeoPoint(49.5, lon(it))) }
                assertEquals("Spalte $full, Zusatzfelder $extras", expected.toList(), shown)
            }
            AreaMapFixture.openAndroMap(File(oam, "a.map"), bounds, fresh, extras, tileBytes = { column, row -> if (column == 9 && row == 0) 1000 else 0 })
            assertTrue("Nordost-Ecke", maps().files.single().shows(GeoPoint(49.999, lon(9))))
            assertTrue("anderswo leer", !maps().files.single().shows(GeoPoint(49.5, lon(9))))
        }
    }

    @Test
    fun theLastTileReachesToTheEndOfTheFile() {
        val bounds = MapPart.MID.bounds
        var last = 0 to 0
        AreaMapFixture.openAndroMap(File(oam, "a.map"), bounds, fresh, tileBytes = { column, row -> last = column to row; 0 })
        val (column, row) = last
        AreaMapFixture.openAndroMap(File(oam, "a.map"), bounds, fresh, tileBytes = { c, r -> if (c == column && r == row) 1000 else 0 })
        assertTrue(maps().files.single().shows(GeoPoint(bounds.south, bounds.east)))
        assertTrue(!maps().files.single().shows(GeoPoint(bounds.north, bounds.west)))
    }

    // Umriss von Deutschland

    @Test
    fun theOutlineKnowsGermanAndForeignPlaces() {
        val german = mapOf(
            "Flensburg" to (54.78 to 9.43), "Sylt" to (54.91 to 8.31), "Helgoland" to (54.18 to 7.88), "Borkum" to (53.59 to 6.7),
            "Kap Arkona" to (54.68 to 13.43), "Görlitz" to (51.15 to 14.98), "Frankfurt (Oder)" to (52.34 to 14.54), "Zittau" to (50.9 to 14.8),
            "Hof" to (50.32 to 11.92), "Passau" to (48.57 to 13.45), "Berchtesgaden" to (47.63 to 13.0), "Mittenwald" to (47.45 to 11.26),
            "Oberstdorf" to (47.41 to 10.28), "Lindau" to (47.56 to 9.7), "Konstanz" to (47.68 to 9.17), "Lörrach" to (47.62 to 7.67),
            "Kehl" to (48.57 to 7.83), "Saarbrücken" to (49.23 to 7.0), "Trier" to (49.76 to 6.64), "Aachen" to (50.77 to 6.09),
            "Kleve" to (51.79 to 6.14), "Nordhorn" to (52.43 to 7.07), "Emden" to (53.37 to 7.2), "Berlin" to (52.52 to 13.4),
        )
        val foreign = mapOf(
            "Metz" to (49.12 to 6.18), "Luxemburg" to (49.61 to 6.13), "Straßburg" to (48.58 to 7.7), "Basel" to (47.55 to 7.58),
            "Zürich" to (47.37 to 8.54), "Innsbruck" to (47.27 to 11.4), "Salzburg" to (47.8 to 13.06), "Linz" to (48.3 to 14.29),
            "Pilsen" to (49.74 to 13.38), "Eger" to (50.08 to 12.37), "Prag" to (50.08 to 14.43), "Breslau" to (51.11 to 17.03), "Stettin" to (53.43 to 14.56),
            "Odense" to (55.4 to 10.39), "Groningen" to (53.22 to 6.57), "Enschede" to (52.22 to 6.89), "Venlo" to (51.37 to 6.15), "Lüttich" to (50.63 to 5.57),
        )
        assertEquals("als Ausland erkannt", emptyList<String>(), german.filterValues { (lat, lon) -> !GermanyOutline.contains(GeoPoint(lat, lon)) }.keys.toList())
        assertEquals("als Deutschland erkannt", emptyList<String>(), foreign.filterValues { (lat, lon) -> GermanyOutline.contains(GeoPoint(lat, lon)) }.keys.toList())
    }

    /** Sonst böte die App einen Teil an, der die Kartenmitte gar nicht enthält. */
    @Test
    fun thePartOfferedAlwaysContainsTheCenter() {
        var german = 0
        for (lat in 4_700..5_520 step 5) for (lon in 560..1_520 step 5) {
            val point = GeoPoint(lat / 100.0, lon / 100.0)
            if (!GermanyOutline.contains(point)) continue
            german++
            assertTrue("$point", MapPart.forCenter(point.lat).bounds.contains(point))
        }
        assertTrue("$german Stellen", german > 15_000)
        assertNull(MapPart.ofFile("Germany.map"))
    }
}
