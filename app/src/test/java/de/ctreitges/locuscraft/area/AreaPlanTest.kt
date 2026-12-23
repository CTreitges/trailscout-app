package de.ctreitges.locuscraft.area

import de.ctreitges.locuscraft.area.AreaQueueBench.Companion.ELEVATION
import de.ctreitges.locuscraft.area.AreaQueueBench.Companion.ROUTING
import de.ctreitges.locuscraft.area.AreaQueueBench.Companion.assertStarted
import de.ctreitges.locuscraft.area.AreaQueueBench.Companion.plan
import de.ctreitges.locuscraft.area.AreaQueueBench.Companion.queueTest
import de.ctreitges.locuscraft.elevation.DemTile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import java.time.Instant

/** Der gespeicherte Plan der Schlange: Neustart an jeder Stelle, von außen weiter, nichts doppelt (data-and-guides.md A.4). */
class AreaPlanTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun afterARestartItKnowsWhatIsMissingButStartsNothing() = queueTest(tmp.root) {
        queue.start(plan(listOf("N50E006", "N50E007"), listOf("E5_N50")))
        finish()
        val later = restarted()
        assertEquals(QueuePhase.STOPPED, later.phase)
        assertEquals(listOf("N50E007", "E5_N50"), later.open)
        assertNull("kein Fehler, nur ein Neustart", later.failure)
        test.testScheduler.advanceTimeBy(3_600_000)
        assertNull("von selbst startet nichts", later.loading)
        assertStarted(later.queue.resume())
        assertEquals("N50E007", later.loading)
    }

    @Test
    fun aRestartAtEveryPlaceLoadsEveryPartOnce() {
        val all = ELEVATION + ROUTING
        for (done in 0..all.size) queueTest(tmp.newFolder("restart$done")) {
            queue.start(plan(ELEVATION, ROUTING))
            repeat(done) { finish() }
            val later = restarted()
            assertEquals("nach $done Teilen", all.drop(done), later.open)
            assertEquals(if (done == all.size) StartResult.NothingToDo else StartResult.Started, later.queue.resume())
            repeat(all.size - done) { later.finish() }
            assertEquals(all.drop(done), later.started)
            assertEquals(all.sorted(), later.files())
            assertFalse(planFile.exists())
        }
    }

    /** Die App starb zwischen „Datei fertig“ und „Plan gespeichert“, oder der Planer hat das Teil inzwischen geholt. */
    @Test
    fun whatArrivedInTheMeantimeIsSkipped() = queueTest(tmp.root) {
        queue.start(plan(listOf("N50E006"), listOf("E5_N50")))
        File(disk, "N50E006").writeText("da")
        val later = restarted()
        assertEquals(listOf("E5_N50"), later.open)
        File(disk, "E5_N50").writeText("da")
        assertEquals(StartResult.NothingToDo, later.queue.resume())
        assertEquals(QueueState(), later.queue.state.value)
        assertFalse(planFile.exists())
    }

    @Test
    fun theNetworkRuleSurvivesARestart() = queueTest(tmp.root) {
        queue.start(plan(routing = listOf("E5_N50")))
        val atHome = restarted().apply { network.kind = NetworkKind.METERED }
        assertStarted(atHome.queue.resume())
        assertEquals("im WLAN gestartet", QueuePhase.WAITS_FOR_WIFI, atHome.phase)
        atHome.queue.loadAnyway()
        assertEquals("E5_N50", atHome.loading)
        val onTheWay = restarted().apply { network.kind = NetworkKind.METERED }
        onTheWay.queue.resume()
        assertEquals("„Trotzdem laden“ gilt weiter", "E5_N50", onTheWay.loading)
    }

    @Test
    fun aDamagedPlanFileIsReadAsFarAsPossible() = queueTest(tmp.root) {
        planFile.writeText("ELEVATION N50E006 any\nELEVATION ../../x any\nROUTING\nMAP MID wifi\n\nROUTING E5_N50\nWETTER N50E006 any")
        val later = restarted()
        assertEquals("die Karte erst, wenn die App sie laden kann", listOf("N50E006", "E5_N50"), later.open)
        assertEquals("ohne Angabe nur im WLAN", setOf(LoadPart(PartKind.ELEVATION, "N50E006")), later.queue.state.value.anyNetwork)
        assertEquals(listOf("N50E006", "E5_N50", "MID"), restarted(withMaps = true).open)
        planFile.writeBytes(byteArrayOf(0, -1, -2, 10, 65))
        assertEquals(QueueState(), restarted().queue.state.value)
    }

    @Test
    fun aPlanThatCannotBeSavedStillLoads() = queueTest(tmp.root) {
        File(planFile.path + ".part").mkdir() // Schreiben scheitert wie bei vollem Speicher
        assertStarted(queue.start(plan(listOf("N50E006"))))
        finish()
        assertTrue(File(disk, "N50E006").isFile)
    }

    // --- Was heißt „ist schon da“? ---

    @Test
    fun brokenAndOldFilesAreLoadedAgain() {
        val dir = tmp.root
        val now = Instant.parse("2026-12-23T00:00:00Z").toEpochMilli()
        fun routing(broken: Set<String> = emptySet()) = HereRule.routing(dir, "E5_N50", broken, now)
        assertFalse("fehlt", routing())
        val tile = File(dir, "E5_N50.rd5").apply { writeText("x"); setLastModified(now - 1_000) }
        assertTrue(routing())
        assertFalse("kaputt", routing(broken = setOf("E5_N50")))
        tile.setLastModified(Instant.parse("2025-12-22T00:00:00Z").toEpochMilli())
        assertFalse("älter als zwölf Monate", routing())

        assertFalse("fehlt", HereRule.elevation(dir, "N50E006"))
        val area = DemTile.file(dir, "N50E006").apply { writeText("halb") }
        assertFalse("falsche Größe", HereRule.elevation(dir, "N50E006"))
        RandomAccessFile(area, "rw").use { it.setLength(DemTile.HGT_BYTES) }
        assertTrue(HereRule.elevation(dir, "N50E006"))
    }

    /** Die Regel „schon da“ und die Zeile im Blatt dürfen sich nie widersprechen, sonst lädt „Alles laden“ nichts oder ewig. */
    @Test
    fun theQueueSkipsExactlyWhatTheRowCallsPresent() {
        val dir = tmp.root
        val now = Instant.parse("2026-12-23T00:00:00Z").toEpochMilli()
        val region = AreaRegion.around(50.34, 6.95)
        val tile = File(dir, "E5_N50.rd5").apply { writeText("x") }
        for (age in listOf(1L, 364L, 366L, -5L)) for (broken in listOf(emptySet(), setOf("E5_N50"))) {
            tile.setLastModified(now - age * 86_400_000)
            val row = TileRow.routing(region, dir, broken, emptySet(), now)
            assertEquals("$age Tage, $broken", row.toLoad.isEmpty(), HereRule.routing(dir, "E5_N50", broken, now))
        }
    }
}
