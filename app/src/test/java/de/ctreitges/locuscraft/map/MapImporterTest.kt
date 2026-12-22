package de.ctreitges.locuscraft.map

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException

/** Kartenimport mit selbst gebauten Dateien: gültig, kaputt, Raster, Lesefehler, zweiter Import gleichen Namens. */
class MapImporterTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun dirContents() = tmp.root.list()!!.sorted()

    /** Fester freier Platz: die Tests hängen nicht an der Platte des Rechners (der Fixture-Kopf meldet 250 MB). */
    private val plenty: (File) -> Long = { Long.MAX_VALUE }

    @Test
    fun importsValidVectorMap() {
        val bytes = PmtilesFixture.file()
        val result = MapImporter.importInto(tmp.root, "Eifel Süd.pmtiles", plenty) { bytes.inputStream() }
        val file = (result as MapImport.Ok).file
        assertEquals("Eifel_Sued.pmtiles", file.name)
        assertArrayEquals(bytes, file.readBytes())
        assertEquals(listOf("Eifel_Sued.pmtiles"), dirContents())
    }

    @Test
    fun rejectsWrongNameAndBrokenFileWithoutLeftovers() {
        assertEquals(
            MapImport.Failed(MapImportError.NOT_PMTILES),
            MapImporter.importInto(tmp.root, "eifel.zip", plenty) { PmtilesFixture.file().inputStream() },
        )
        assertEquals(
            MapImport.Failed(MapImportError.NOT_PMTILES),
            MapImporter.importInto(tmp.root, "kaputt.pmtiles", plenty) { ByteArray(500) { 7 }.inputStream() },
        )
        assertEquals(emptyList<String>(), dirContents())
    }

    @Test
    fun streamThatCannotBeOpenedFailsCleanly() {
        assertEquals(MapImport.Failed(MapImportError.READ_FAILED), MapImporter.importInto(tmp.root, "x.pmtiles", plenty) { null })
        assertEquals(emptyList<String>(), dirContents())
    }

    // N1: Lesefehler mitten im Kopieren (Datei verschwindet, Speicher voll) ließ die App abstürzen und ein .part liegen.
    @Test
    fun readErrorDuringCopyFailsWithoutCrashAndLeavesNothing() {
        var partsWhileCopying = emptyList<String>()
        val failing = object : FilterInputStream(FailingStream(PmtilesFixture.file())) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                partsWhileCopying = dirContents()
                return super.read(b, off, len)
            }
        }
        val result = MapImporter.importInto(tmp.root, "eifel.pmtiles", plenty) { failing }
        assertEquals(MapImport.Failed(MapImportError.READ_FAILED), result)
        // Der Fehler fiel wirklich beim Kopieren: die Zwischendatei gab es schon.
        assertTrue("Zwischendatei beim letzten Lesen: $partsWhileCopying", partsWhileCopying.any { it.endsWith(MapFiles.PART_EXTENSION) })
        assertEquals(emptyList<String>(), dirContents())
    }

    // N1: Rasterkarten (Bildkacheln) zeigt der Vektorstil nicht an — die Karte blieb ohne Meldung leer.
    @Test
    fun rasterMapIsRejectedWithOwnReason() {
        val png = PmtilesFixture.file(PmtilesFixture.withTileType(2))
        val result = MapImporter.importInto(tmp.root, "luftbild.pmtiles", plenty) { png.inputStream() }
        assertEquals(MapImport.Failed(MapImportError.RASTER), result)
        assertEquals(emptyList<String>(), dirContents())
    }

    @Test
    fun otherNonVectorTileTypesAreUnsupportedNotRaster() {
        for (type in listOf(0, 6)) { // unbekannt, MLT
            val bytes = PmtilesFixture.file(PmtilesFixture.withTileType(type))
            assertEquals(MapImport.Failed(MapImportError.UNSUPPORTED), MapImporter.importInto(tmp.root, "x.pmtiles", plenty) { bytes.inputStream() })
        }
        assertEquals(emptyList<String>(), dirContents())
    }

    // N1: Zwei Importe gleichen Namens teilten sich eine .part-Datei; der erste brach ab bzw. schrieb in die fertige Karte.
    @Test
    fun secondImportOfSameNameWhileFirstRunsKeepsBothIntact() {
        val first = PmtilesFixture.file(fill = 1)
        val second = PmtilesFixture.file(fill = 2)
        var inner: MapImport? = null
        val outer = MapImporter.importInto(tmp.root, "eifel.pmtiles", plenty) {
            OnFirstRead(first) { inner = MapImporter.importInto(tmp.root, "eifel.pmtiles", plenty) { second.inputStream() } }
        }
        assertTrue("innerer Import: $inner", inner is MapImport.Ok)
        assertTrue("äußerer Import: $outer", outer is MapImport.Ok)
        // Der zuletzt fertige Import gewinnt, und zwar vollständig — keine Mischung beider Dateien.
        assertArrayEquals(first, tmp.root.resolve("eifel.pmtiles").readBytes())
        assertEquals(listOf("eifel.pmtiles"), dirContents())
    }

    // --- TS-SEC-02: Platz- und Größengrenze für PMTiles (der Strom kommt von einem fremden Dateianbieter) ---

    private fun dirs() = MapDirs(tmp.newFolder("maps"), tmp.newFolder("oam"), tmp.newFolder("themes"))

    // Der PMTiles-Zweig fragte den freien Platz nie ab: freeSpace ging nur an die beiden OpenAndroMaps-Zweige.
    @Test
    fun pmtilesImportRefusesWhenTheReserveIsGone() {
        val d = dirs()
        val result = MapImporter.importInto(d, "Eifel.pmtiles", shared = true, freeSpace = { 0L }) { PmtilesFixture.file().inputStream() }
        assertEquals(MapImport.Failed(MapImportError.NO_SPACE), result)
        assertEquals(emptyList<String>(), d.pmtiles.list()!!.toList())
    }

    // Ein Strom ohne PMTiles-Kopf wurde erst ganz auf die Platte kopiert und danach am Kopf abgelehnt.
    @Test
    fun streamWithoutPmtilesHeaderIsRejectedBeforeItIsCopied() {
        val junk = Counting(ByteArray(8 * 1024 * 1024) { 0x41 })
        val result = MapImporter.importInto(dirs(), "Urlaub.bin", shared = true, freeSpace = { Long.MAX_VALUE }) { junk }
        assertEquals(MapImport.Failed(MapImportError.NOT_PMTILES), result)
        assertTrue("vor der Ablehnung gelesen: ${junk.bytes} Byte", junk.bytes <= 1024 * 1024)
    }

    // Die Größe steht im Kopf: passt die Karte nicht neben die Reserve, wird nichts kopiert.
    @Test
    fun mapThatDoesNotFitBesideTheReserveIsRefusedBeforeCopying() {
        val oneGb = 1_000_000_000L
        val big = Counting(PmtilesFixture.file(PmtilesFixture.withTileDataLength(oneGb), bodyBytes = 8 * 1024 * 1024))
        val d = dirs()
        val result = MapImporter.importInto(d, "Europa.pmtiles", shared = true, freeSpace = { oneGb }) { big }
        assertEquals(MapImport.Failed(MapImportError.NO_SPACE), result)
        assertTrue("vor der Ablehnung gelesen: ${big.bytes} Byte", big.bytes <= 1024 * 1024)
        assertEquals(emptyList<String>(), d.pmtiles.list()!!.toList())
    }

    // Mehr Daten, als der Kopf angibt (endloser Strom): nicht mehr schreiben als vorab gegen den Platz geprüft.
    @Test
    fun streamLongerThanItsHeaderSaysIsRefusedWithoutLeftovers() {
        val d = dirs()
        val lying = PmtilesFixture.file(PmtilesFixture.withTileDataLength(1000), bodyBytes = 4 * 1024 * 1024)
        val result = MapImporter.importInto(d, "Eifel.pmtiles", shared = true, freeSpace = { Long.MAX_VALUE }) { lying.inputStream() }
        assertEquals(MapImport.Failed(MapImportError.NOT_PMTILES), result)
        assertEquals(emptyList<String>(), d.pmtiles.list()!!.toList())
    }

    @Test
    fun mapOverTheUpperLimitIsRefusedWithItsOwnReason() {
        val d = dirs()
        val planet = PmtilesFixture.file(PmtilesFixture.withTileDataLength(MapImporter.MAX_PMTILES_BYTES))
        val result = MapImporter.importInto(d, "Welt.pmtiles", shared = true, freeSpace = { Long.MAX_VALUE }) { planet.inputStream() }
        assertEquals(MapImport.Failed(MapImportError.TOO_LARGE), result)
        assertEquals(emptyList<String>(), d.pmtiles.list()!!.toList())
    }

    // Größenangaben, die als int64 negativ sind oder überlaufen, sind kein gültiger Kopf (keine Rechnung damit).
    @Test
    fun headerWithImplausibleSizesIsNotAMap() {
        for (length in listOf(-1L, Long.MAX_VALUE)) {
            val bytes = PmtilesFixture.file(PmtilesFixture.withTileDataLength(length))
            val result = MapImporter.importInto(tmp.root, "x.pmtiles", freeSpace = { Long.MAX_VALUE }) { bytes.inputStream() }
            assertEquals("Länge $length", MapImport.Failed(MapImportError.NOT_PMTILES), result)
        }
        assertEquals(emptyList<String>(), dirContents())
    }

    // Eine Karte genau so groß wie ihr Kopf angibt, mit genau der Reserve daneben, wird übernommen (Grenzen einschließlich).
    @Test
    fun mapThatExactlyFitsIsImported() {
        val d = dirs()
        val body = 300_000
        val exact = PmtilesFixture.file(PmtilesFixture.withTileDataLength(PmtilesFixture.eifelHeader.size + body - 60_746L), bodyBytes = body)
        val result = MapImporter.importInto(d, "Eifel.pmtiles", shared = true, freeSpace = { exact.size + OamImporter.RESERVE_BYTES }) { exact.inputStream() }
        assertArrayEquals(exact, (result as MapImport.Ok).file.readBytes())
    }

    /** Zählt, wie viele Bytes der Import aus dem fremden Strom gelesen hat. */
    private class Counting(bytes: ByteArray) : FilterInputStream(ByteArrayInputStream(bytes)) {
        var bytes = 0L
        override fun read(): Int = super.read().also { if (it >= 0) bytes++ }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) bytes += it }
    }

    /** Liefert die ersten [FAIL_AFTER] Bytes und wirft dann einen Lesefehler. */
    private class FailingStream(bytes: ByteArray) : FilterInputStream(ByteArrayInputStream(bytes)) {
        private var delivered = 0
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            // Erst hinter dem Kopf (127 Byte): der Fehler fällt beim Kopieren, wenn die Zwischendatei schon da ist.
            if (delivered >= FAIL_AFTER) throw IOException("Datei nicht mehr lesbar")
            return super.read(b, off, minOf(len, FAIL_AFTER - delivered)).also { if (it > 0) delivered += it }
        }
    }

    /** Ruft beim ersten Lesen [action] auf (simuliert einen zweiten Import, der währenddessen läuft). */
    private class OnFirstRead(bytes: ByteArray, private val action: () -> Unit) : FilterInputStream(ByteArrayInputStream(bytes)) {
        private var done = false
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, minOf(len, 1024))
            if (!done) {
                done = true
                action()
            }
            return n
        }
    }

    private companion object {
        const val FAIL_AFTER = 1024
    }
}
