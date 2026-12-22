package de.ctreitges.locuscraft.map

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/** Kartenliste und aktive Karte über einen Neustart der App hinweg (neue MapManager-Instanz, gleiche Einstellungen). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class MapManagerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val shown = mutableListOf<String>()
    private val messages = mutableListOf<String>()

    private fun newManager() = MapManager(context, TestScope(), onShowMap = { shown += it.name }) { messages += it }

    private fun addMap(name: String, lastModified: Long): File =
        File(MapImporter.mapsDir(context), name).apply {
            writeBytes(PmtilesFixture.file(bodyBytes = 100))
            setLastModified(lastModified)
        }

    @Before
    fun clean() {
        MapImporter.mapsDir(context).deleteRecursively()
        MapImporter.oamDir(context).deleteRecursively()
        MapImporter.themesDir(context).deleteRecursively()
        context.getSharedPreferences("maps", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun withoutChoiceTheNewestMapIsActive() {
        addMap("eifel.pmtiles", 1_000_000)
        addMap("probe.pmtiles", 2_000_000)
        val maps = newManager()
        assertEquals("probe.pmtiles", maps.load()?.name)
        assertEquals(listOf("eifel", "probe"), maps.maps.map { it.title })
    }

    @Test
    fun chosenMapStaysActiveAfterRestart() {
        addMap("eifel.pmtiles", 1_000_000)
        addMap("probe.pmtiles", 2_000_000)
        val first = newManager()
        first.load()
        first.select(first.maps.first { it.title == "eifel" })
        assertEquals("eifel.pmtiles", first.active?.name)
        assertEquals(listOf("eifel.pmtiles"), shown)
        assertEquals(listOf("Karte gewechselt: eifel"), messages)

        // Neustart: neue Instanz liest die gespeicherte Wahl, obwohl „probe“ neuer ist.
        assertEquals("eifel.pmtiles", newManager().load()?.name)
    }

    @Test
    fun selectingTheActiveMapAgainDoesNothing() {
        addMap("eifel.pmtiles", 1_000_000)
        val maps = newManager()
        maps.load()
        maps.select(maps.maps.single())
        assertEquals(emptyList<String>(), shown)
        assertEquals(emptyList<String>(), messages)
    }

    @Test
    fun importMakesNewMapActiveAndReports() = runTest {
        addMap("eifel.pmtiles", 1_000_000)
        val imported = addMap("probe.pmtiles", 500) // älter als eifel: aktiv nur durch den Import
        val maps = MapManager(context, this, onShowMap = { shown += it.name }, importer = { _, _, _ -> MapImport.Ok(imported) }) { messages += it }
        maps.load()
        maps.import(Uri.parse("content://test/probe.pmtiles"))
        assertEquals(true, maps.importing)
        advanceUntilIdle()
        assertEquals(false, maps.importing)
        assertEquals("probe.pmtiles", maps.active?.name)
        assertEquals(listOf("probe.pmtiles"), shown)
        assertEquals(listOf("Karte hinzugefügt und gewählt: probe"), messages)
        assertEquals("probe.pmtiles", newManager().load()?.name) // bleibt nach Neustart
    }

    @Test
    fun failedImportReportsReasonAndKeepsActiveMap() = runTest {
        addMap("eifel.pmtiles", 1_000_000)
        val maps = MapManager(context, this, onShowMap = { shown += it.name }, importer = { _, _, _ -> MapImport.Failed(MapImportError.RASTER) }) { messages += it }
        maps.load()
        maps.import(Uri.parse("content://test/luftbild.pmtiles"))
        advanceUntilIdle()
        assertEquals("eifel.pmtiles", maps.active?.name)
        assertEquals(emptyList<String>(), shown)
        assertEquals(1, messages.size)
        assertEquals(true, messages.single().startsWith("Diese Karte besteht aus Bildern"))
    }

    // Review: Drehen während des Imports — die neue Activity darf die laufende Zwischendatei nicht löschen, der
    // Knopf bleibt gesperrt, und das Ergebnis kommt bei der neuen Activity an.
    @Test
    fun rotationDuringImportKeepsPartFileLockAndDeliversResultToNewScreen() = runTest {
        addMap("eifel.pmtiles", 1_000_000)
        val done = CompletableDeferred<MapImport>()
        val before = MapManager(context, this, onShowMap = { shown += "alt:" + it.name }, importer = { _, _, _ -> done.await() }) { messages += "alt:$it" }
        before.load()
        before.import(Uri.parse("content://test/probe.pmtiles"))
        runCurrent()
        // Der laufende Import schreibt gerade in seine Zwischendatei.
        val part = File(MapImporter.mapsDir(context), "import-7.part").apply { writeBytes(ByteArray(10)) }

        before.detach() // Activity wird beim Drehen zerstört …
        val after = newManager() // … und neu angelegt
        after.load()
        assertEquals(true, part.exists())
        assertEquals(true, after.importing)

        val imported = addMap("probe.pmtiles", 500)
        part.delete()
        done.complete(MapImport.Ok(imported))
        advanceUntilIdle()
        assertEquals(listOf("probe.pmtiles"), shown)
        assertEquals(listOf("Karte hinzugefügt und gewählt: probe"), messages)
        assertEquals(false, after.importing)
        assertEquals("probe.pmtiles", after.active?.name)
    }

    @Test
    fun loadRemovesLeftoversOfAbortedImports() {
        addMap("eifel.pmtiles", 1_000_000)
        File(MapImporter.mapsDir(context), "import-42.part").writeBytes(ByteArray(10))
        newManager().load()
        assertEquals(listOf("eifel.pmtiles"), MapImporter.mapsDir(context).list()!!.toList())
    }

    // --- OpenAndroMaps (Mapsforge Teil 2) -------------------------------------------------------------------------

    private fun addPart(name: String): File =
        File(MapImporter.oamDir(context), name).apply { writeBytes(MapsforgeFixture.file()) }

    @Test
    fun oamImportSelectsOpenAndroMapsAndStaysAfterRestart() = runTest {
        addMap("eifel.pmtiles", 1_000_000)
        val maps = MapManager(context, this, onShowMap = { shown += it.name }, importer = { _, _, _ -> MapImport.OamParts(listOf(addPart("Germany-Mid.map"))) }) { messages += it }
        maps.load()
        maps.import(Uri.parse("content://test/Germany-Mid.zip"))
        advanceUntilIdle()
        assertTrue(maps.active is MapSource.OpenAndroMaps)
        assertEquals(listOf("OpenAndroMaps"), shown)
        assertEquals(listOf("OpenAndroMaps-Karte hinzugefügt und gewählt: Germany-Mid"), messages)
        assertEquals(listOf("Germany-Mid"), maps.oamParts.map { it.title })
        assertEquals(listOf("eifel"), maps.maps.map { it.title }) // PMTiles-Liste sieht die Teile nicht
        assertEquals("OpenAndroMaps", newManager().load()?.name)
    }

    /** Prüfer Teil 2 (review-t2-r2): Teilerfolg wurde als reiner Erfolg gemeldet. */
    @Test
    fun partialOamImportSaysThatPartsAreMissing() = runTest {
        val maps = MapManager(context, this, onShowMap = { shown += it.name }, importer = { _, _, _ ->
            MapImport.OamParts(listOf(addPart("Germany-Mid.map")), skipped = MapImportError.BROKEN_ZIP)
        }) { messages += it }
        maps.load()
        maps.import(Uri.parse("content://test/Germany.zip"))
        advanceUntilIdle()
        assertTrue(maps.active is MapSource.OpenAndroMaps)
        assertEquals(listOf("OpenAndroMaps"), shown)
        assertEquals(
            listOf("OpenAndroMaps-Karte hinzugefügt und gewählt: Germany-Mid. Weitere Teile der Datei fehlen, bitte die ZIP noch einmal herunterladen."),
            messages,
        )
    }

    /** Prüfer PR #51: Fehlt Speicher, hilft „noch einmal herunterladen“ nicht. */
    @Test
    fun partialOamImportWithoutSpaceAsksForSpace() = runTest {
        val maps = MapManager(context, this, onShowMap = { shown += it.name }, importer = { _, _, _ ->
            MapImport.OamParts(listOf(addPart("Germany-Mid.map")), skipped = MapImportError.NO_SPACE)
        }) { messages += it }
        maps.load()
        maps.import(Uri.parse("content://test/Germany.zip"))
        advanceUntilIdle()
        assertEquals(1, messages.size)
        assertTrue(messages.single(), messages.single().contains("reicht der Speicher nicht"))
    }

    @Test
    fun switchingBetweenPmtilesAndOpenAndroMaps() {
        addMap("eifel.pmtiles", 1_000_000)
        addPart("Germany-Mid.map")
        val maps = newManager()
        assertEquals("eifel.pmtiles", maps.load()?.name)
        maps.selectOam()
        maps.selectOam() // schon aktiv: nichts
        maps.select(maps.maps.single())
        assertEquals(listOf("OpenAndroMaps", "eifel.pmtiles"), shown)
        assertEquals(listOf("Karte gewechselt: OpenAndroMaps", "Karte gewechselt: eifel"), messages)
    }

    /** Prüfer Runde 1 (Teil 2): ohne PMTiles-Karte hielt der Mapsforge-Motor den gelöschten letzten Teil offen. */
    @Test
    fun deletingTheLastPartWithoutPmtilesReportsNoMap() {
        addPart("Germany-Mid.map")
        var noMap = 0
        val maps = MapManager(context, TestScope(), onShowMap = { shown += it.name }, onNoMap = { noMap++ }) { messages += it }
        maps.load()
        maps.deletePart(maps.oamParts.single())
        assertEquals(null, maps.active)
        assertEquals(1, noMap)
        assertEquals(emptyList<String>(), shown)
    }

    @Test
    fun deletingTheLastPartFallsBackToPmtiles() {
        addMap("eifel.pmtiles", 1_000_000)
        val part = addPart("Germany-Mid.map")
        addPart("Germany-North.map")
        val maps = newManager()
        maps.load()
        maps.selectOam()
        maps.deletePart(maps.oamParts.first { it.file == part })
        assertEquals(false, part.exists())
        assertEquals(listOf("Germany-North"), (maps.active as MapSource.OpenAndroMaps).parts.map { it.title })
        maps.deletePart(maps.oamParts.single())
        assertEquals("eifel.pmtiles", maps.active?.name)
        assertEquals(listOf("OpenAndroMaps", "OpenAndroMaps", "eifel.pmtiles"), shown)
        assertEquals("Teilkarte gelöscht: Germany-North", messages.last())
    }

    @Test
    fun deletingAPartWhilePmtilesIsActiveKeepsTheMap() {
        addMap("eifel.pmtiles", 1_000_000)
        addPart("Germany-Mid.map")
        val maps = newManager()
        maps.load()
        maps.deletePart(maps.oamParts.single())
        assertEquals(emptyList<String>(), shown)
        assertEquals("eifel.pmtiles", maps.active?.name)
        // Nur Dateien aus dem OAM-Ordner: eine PMTiles-Karte lässt sich so nicht löschen.
        maps.deletePart(maps.maps.single())
        assertEquals(true, File(MapImporter.mapsDir(context), "eifel.pmtiles").exists())
    }

    /** Prüfer Teil 2 (review-t2-r2): Import gescheitert, aber die Liste hat sich geändert — die neue aktive Karte zeigen. */
    @Test
    fun failedImportThatChangedTheListShowsTheNewActiveMap() = runTest {
        addMap("eifel.pmtiles", 1_000_000)
        val maps = MapManager(context, this, onShowMap = { shown += it.name }, importer = { _, _, _ ->
            addMap("probe.pmtiles", 2_000_000) // neuer als eifel, ohne gespeicherte Wahl also aktiv
            MapImport.Failed(MapImportError.READ_FAILED)
        }) { messages += it }
        assertEquals("eifel.pmtiles", maps.load()?.name)
        maps.import(Uri.parse("content://test/probe.pmtiles"))
        advanceUntilIdle()
        assertEquals("probe.pmtiles", maps.active?.name)
        assertEquals(listOf("probe.pmtiles"), shown)
        assertEquals(true, messages.single().startsWith("Die Datei ließ sich nicht vollständig lesen"))
    }

    /** Prüfer Teil 2 (review-t2-r2): Löschen gescheitert — melden, Teil und Karte bleiben. */
    @Test
    fun partThatCannotBeDeletedIsReportedAndStays() {
        addMap("eifel.pmtiles", 1_000_000)
        val part = addPart("Germany-Mid.map")
        val maps = newManager()
        maps.load()
        maps.selectOam()
        shown.clear()
        messages.clear()
        val dir = MapImporter.oamDir(context)
        dir.setWritable(false)
        try {
            assumeFalse("als root lässt sich trotzdem löschen", dir.canWrite())
            maps.deletePart(maps.oamParts.single())
        } finally {
            dir.setWritable(true)
        }
        assertTrue(part.exists())
        assertTrue(maps.active is MapSource.OpenAndroMaps)
        assertEquals(emptyList<String>(), shown)
        assertEquals(listOf("Teilkarte Germany-Mid ließ sich nicht löschen. Bitte noch einmal versuchen."), messages)
    }

    /** Audit S11: „alte Karten löschen“ riet die App, ein Knopf fehlte. */
    @Test
    fun deletingTheShownMapShowsTheNextOne() {
        val eifel = addMap("eifel.pmtiles", 1_000_000)
        val probe = addMap("probe.pmtiles", 2_000_000)
        val maps = newManager()
        maps.load()
        maps.deleteMap(maps.maps.first { it.file == probe })
        assertEquals(false, probe.exists())
        assertEquals("die andere Karte bleibt", true, eifel.exists())
        assertEquals(listOf("eifel"), maps.maps.map { it.title })
        assertEquals(listOf("eifel.pmtiles"), shown)
        assertEquals(listOf("Karte gelöscht: probe"), messages)
    }

    @Test
    fun deletingAnotherMapKeepsTheShownOne() {
        addMap("eifel.pmtiles", 1_000_000)
        addMap("probe.pmtiles", 2_000_000)
        val maps = newManager()
        maps.load()
        maps.deleteMap(maps.maps.first { it.title == "eifel" })
        assertEquals("probe.pmtiles", maps.active?.name)
        assertEquals(emptyList<String>(), shown)
    }

    @Test
    fun deletingTheLastMapReportsNoMap() {
        addMap("eifel.pmtiles", 1_000_000)
        var noMap = 0
        val maps = MapManager(context, TestScope(), onShowMap = { shown += it.name }, onNoMap = { noMap++ }) { messages += it }
        maps.load()
        maps.deleteMap(maps.maps.single())
        assertEquals(null, maps.active)
        assertEquals(1, noMap)
    }

    /** Bedrohung K3: nur Dateien direkt im eigenen Kartenordner. */
    @Test
    fun deletingOnlyTouchesTheOwnMapFolder() {
        addMap("eifel.pmtiles", 1_000_000)
        val foreign = File(context.filesDir, "fremd.pmtiles").apply { writeBytes(ByteArray(10)) }
        val part = addPart("Germany-Mid.map")
        val maps = newManager()
        maps.load()
        maps.deleteMap(MapInfo(foreign, 10, null))
        maps.deleteMap(maps.oamParts.single())
        assertEquals(true, foreign.exists())
        assertEquals(true, part.exists())
        assertEquals(emptyList<String>(), messages)
        foreign.delete()
    }

    /** Audit S10: Fortschritt sichtbar, Abbrechen erreicht den Import, die alte Karte bleibt; solange ist Löschen gesperrt. */
    @Test
    fun importReportsProgressAndCanBeCancelled() = runTest {
        val eifel = addMap("eifel.pmtiles", 1_000_000)
        val goOn = CompletableDeferred<Unit>()
        val maps = MapManager(context, this, onShowMap = { shown += it.name }, importer = { _, _, monitor ->
            val input = monitor.watch(ByteArray(100).inputStream(), 100)
            input.read(ByteArray(100))
            goOn.await()
            try {
                input.read()
                error("nicht abgebrochen")
            } catch (e: ImportCancelled) {
                MapImport.Failed(MapImportError.CANCELLED)
            }
        }) { messages += it }
        maps.load()
        maps.import(Uri.parse("content://test/gross.pmtiles"))
        runCurrent()
        assertEquals(100, maps.importProgress?.percent)
        maps.deleteMap(maps.maps.single())
        assertEquals(true, eifel.exists())

        maps.cancelImport()
        assertEquals(true, maps.importProgress?.cancelling)
        goOn.complete(Unit)
        advanceUntilIdle()
        assertEquals(null, maps.importProgress)
        assertEquals("eifel.pmtiles", maps.active?.name)
        assertEquals(listOf("Abgebrochen. Es wurde keine Karte übernommen."), messages)
    }

    @Test
    fun themeImportRedrawsOpenAndroMaps() = runTest {
        addPart("Germany-Mid.map")
        val themeDir = File(MapImporter.themesDir(context), OamImporter.ELEVATE_DIR)
        val maps = MapManager(context, this, onShowMap = { shown += it.name }, importer = { _, _, _ ->
            themeDir.mkdirs()
            File(themeDir, OamImporter.ELEVATE_FILE).writeText("<rendertheme/>")
            MapImport.Theme(themeDir)
        }) { messages += it }
        assertEquals(false, maps.load().let { (it as MapSource.OpenAndroMaps).theme != null })
        maps.import(Uri.parse("content://test/Elevate.zip"))
        advanceUntilIdle()
        assertEquals(true, maps.hasElevate)
        assertEquals(File(themeDir, OamImporter.ELEVATE_FILE), (maps.active as MapSource.OpenAndroMaps).theme)
        assertEquals(listOf("OpenAndroMaps"), shown)
        assertEquals(listOf("Kartenstil Elevate übernommen."), messages)
    }

    /** Wandern/Rad oder Bergschatten umgestellt: dieselbe Karte wird neu gezeichnet, ohne Sprung und ohne Meldung. */
    @Test
    fun newLookRedrawsOpenAndroMapsOnlyWhenItChanged() {
        addPart("Germany-Mid.map")
        val redrawn = mutableListOf<MapLook>()
        var look = MapLook()
        val maps = MapManager(
            context, TestScope(), onShowMap = { shown += it.name }, look = { look },
            onRedraw = { redrawn += (it as MapSource.OpenAndroMaps).look },
        ) { messages += it }
        maps.load()
        maps.applyLook()
        assertEquals("nichts geändert", emptyList<MapLook>(), redrawn)
        look = MapLook(MapViewMode.CYCLING)
        maps.applyLook()
        look = look.copy(relief = Relief(File("dem"), listOf("N50E006")))
        MapManager.lookChanged() // so meldet sich ElevationData nach einem Download
        assertEquals(listOf(MapLook(MapViewMode.CYCLING), look), redrawn)
        assertEquals(emptyList<String>(), shown)
        assertEquals(emptyList<String>(), messages)
        maps.detach()
        look = MapLook()
        MapManager.lookChanged()
        assertEquals("ohne Activity zeichnet nichts", 2, redrawn.size)
    }

    @Test
    fun newLookLeavesOtherMapsAlone() {
        addMap("eifel.pmtiles", 1_000_000)
        var look = MapLook()
        val redrawn = mutableListOf<String>()
        val maps = MapManager(context, TestScope(), onShowMap = {}, look = { look }, onRedraw = { redrawn += it.name }) {}
        maps.load()
        look = MapLook(MapViewMode.CYCLING)
        maps.applyLook()
        assertEquals(emptyList<String>(), redrawn)
    }
}
