package de.ctreitges.locuscraft.area

import de.ctreitges.locuscraft.area.AreaQueueBench.Companion.ELEVATION
import de.ctreitges.locuscraft.area.AreaQueueBench.Companion.ROUTING
import de.ctreitges.locuscraft.area.AreaQueueBench.Companion.assertStarted
import de.ctreitges.locuscraft.area.AreaQueueBench.Companion.plan
import de.ctreitges.locuscraft.area.AreaQueueBench.Companion.queueTest
import de.ctreitges.locuscraft.elevation.DemDownload
import de.ctreitges.locuscraft.routing.files.DownloadOwner
import de.ctreitges.locuscraft.routing.files.TileDownload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Die Schlange „Daten für diese Gegend“: Reihenfolge, fremde Downloads, Abbrechen, Platz und Fehler (data-and-guides.md A.4). */
class AreaDownloadsTest {
    @get:Rule
    val tmp = TemporaryFolder()

    // --- Ziel 1: eine Schlange, ein Teil zugleich ---

    @Test
    fun onePartAtATimeSmallestFirst() = queueTest(tmp.root, withMaps = true) {
        assertStarted(queue.start(plan(ELEVATION.take(2), ROUTING.take(1), MapPart.MID)))
        val order = mutableListOf<String?>()
        while (loading != null) {
            order += loading
            finish()
        }
        assertEquals(listOf("N50E006", "N50E007", "E5_N50", "MID"), order)
        assertEquals(QueueState(), queue.state.value)
        assertEquals(listOf("E5_N50", "MID", "N50E006", "N50E007"), files())
    }

    @Test
    fun aSecondTapJoinsTheRunningQueue() = queueTest(tmp.root) {
        queue.start(plan(routing = listOf("E5_N50", "E10_N50")))
        assertStarted(queue.start(plan(listOf("N50E006"), listOf("E5_N50"))))
        assertEquals("läuft weiter", "E5_N50", loading)
        assertEquals("jedes Teil einmal", listOf("N50E006", "E5_N50", "E10_N50"), open)
        finish()
        assertEquals("N50E006", loading)
        finish()
        finish()
        assertEquals(listOf("E5_N50", "N50E006", "E10_N50"), started)
        assertEquals(QueuePhase.IDLE, phase)
    }

    @Test
    fun aDownloadOfThePlannerIsAwaitedNotDoubled() = queueTest(tmp.root) {
        routing.begin("E5_N50", DownloadOwner.PLANNER)
        assertStarted(queue.start(plan(listOf("N50E006"), listOf("E5_N50"))))
        assertEquals("auch Höhendaten warten", QueuePhase.WAITS_FOR_OTHER, phase)
        assertEquals(emptyList<String>(), started)
        routing.finish()
        assertEquals("N50E006", loading)
        finish()
        assertEquals("E5_N50 hat der Planer schon geholt", listOf("N50E006"), started)
        assertEquals(QueuePhase.IDLE, phase)
    }

    /** Der Planer lädt mehrere Kacheln hintereinander; drängte die Schlange sich dazwischen, ginge seine nächste verloren. */
    @Test
    fun thePlannerLoadsAllItsTilesFirst() = queueTest(tmp.root) {
        routing.begin("E5_N50", DownloadOwner.PLANNER) { routing.begin("E5_N45", DownloadOwner.PLANNER) }
        queue.start(plan(routing = listOf("E10_N50")))
        routing.finish()
        assertEquals("E5_N45", loading)
        assertEquals(QueuePhase.WAITS_FOR_OTHER, phase)
        routing.finish()
        assertEquals("E10_N50", loading)
    }

    @Test
    fun aForeignDownloadThatFailedIsLoadedByTheQueue() = queueTest(tmp.root) {
        routing.begin("E5_N50", DownloadOwner.SETTINGS)
        queue.start(plan(routing = listOf("E5_N50")))
        routing.cancelFromElsewhere()
        assertEquals("E5_N50", loading)
    }

    @Test
    fun cancelEndsOnlyTheOwnQueue() = queueTest(tmp.root) {
        routing.begin("E5_N50", DownloadOwner.PLANNER)
        queue.start(plan(listOf("N50E006")))
        queue.cancel()
        assertEquals("der Planer lädt weiter", "E5_N50", loading)
        routing.finish()
        assertNull("nichts kommt nach", loading)
        assertEquals(QueueState(), queue.state.value)
        assertFalse(planFile.exists())
    }

    @Test
    fun cancelKeepsWhatIsDoneAndDropsTheHalfPart() = queueTest(tmp.root) {
        queue.start(plan(ELEVATION.take(2), ROUTING.take(1)))
        finish()
        queue.cancel()
        assertEquals(listOf("N50E006"), files())
        assertNull(loading)
        assertEquals(QueueState(), queue.state.value)
    }

    /** „Abbrechen“ im Planer neben dem Fortschritt der Schlange: Sie macht nicht einfach mit dem nächsten Teil weiter. */
    @Test
    fun cancellingFromThePlannerEndsTheQueue() = queueTest(tmp.root) {
        queue.start(plan(routing = ROUTING.take(2)))
        routing.cancelFromElsewhere()
        assertNull(loading)
        assertEquals(QueueState(), queue.state.value)
        assertFalse(planFile.exists())
    }

    @Test
    fun aNewTapRightAfterCancelWaitsForTheOldDownload() = queueTest(tmp.root) {
        routing.slowCancel = true
        queue.start(plan(routing = listOf("E5_N50")))
        queue.cancel()
        assertStarted(queue.start(plan(listOf("N50E006"), listOf("E5_N50"))))
        assertEquals("noch der alte", "E5_N50", loading)
        assertEquals("aber kein fremder", QueuePhase.LOADING, phase)
        routing.finish(PartResult.Cancelled)
        assertEquals("N50E006", loading)
        finish()
        assertEquals("E5_N50", loading)
    }

    @Test
    fun othersAreHeldBackOnlyWhileAPartLoads() = queueTest(tmp.root) {
        fun reserved() = listOf(elevation.reserved, routing.reserved)
        queue.start(plan(listOf("N50E006"), listOf("E5_N50")))
        assertEquals("auch bei den Routen", listOf(true, true), reserved())
        network.kind = NetworkKind.METERED
        assertEquals("wartet auf WLAN: Der Planer darf laden", listOf(false, false), reserved())
        network.kind = NetworkKind.UNMETERED
        assertEquals(listOf(true, true), reserved())
        fail(LoadFailure.ServerError)
        assertEquals(listOf(false, false), reserved())
        queue.again()
        finish()
        finish()
        assertEquals(QueuePhase.IDLE, phase)
        assertEquals(listOf(false, false), reserved())
    }

    @Test
    fun withoutAMapLoaderNoMapIsAccepted() = queueTest(tmp.root) {
        assertFalse(queue.canLoadMaps)
        assertThrows(IllegalArgumentException::class.java) { queue.start(plan(map = MapPart.MID)) }
        assertNull(loading)
    }

    // --- Ziel 3: Platz ---

    @Test
    fun tooLittleSpaceStartsNothingAndNamesBothNumbers() = queueTest(tmp.root, withMaps = true) {
        val wanted = plan(listOf("N50E006"), listOf("E5_N50"), MapPart.MID)
        val rest = 25_934_402L + 182_938_623L + 200_000_000L
        val all = rest + 1_635_730_571L + 2_155_000_000L
        free = all - 1
        assertEquals(StartResult.NoSpace(all, all - 1, fitsWithoutMap = true), queue.start(wanted))
        free = rest - 1
        assertEquals(StartResult.NoSpace(all, rest - 1, fitsWithoutMap = false), queue.start(wanted))
        assertNull("kein Byte geladen", loading)
        assertEquals(QueueState(), queue.state.value)
        assertFalse(planFile.exists())
        free = rest
        assertEquals("nur die Karte: Es gibt keinen Rest", StartResult.NoSpace(3_990_730_571L, rest, false), queue.start(plan(map = MapPart.MID)))
        assertStarted(queue.start(wanted.copy(map = null)))
        queue.cancel()
        free = all
        assertStarted(queue.start(wanted))
    }

    @Test
    fun whatIsHereNeedsNoSpace() = queueTest(tmp.root) {
        File(disk, "E5_N50").writeText("da")
        free = 225_934_402L // ein Höhengebiet und die Reserve
        assertStarted(queue.start(plan(listOf("N50E006"), listOf("E5_N50"))))
        assertEquals(listOf("N50E006"), open)
    }

    /** Was vom laufenden Teil schon da ist, fehlt beim freien Platz und zählt darum nicht noch einmal. */
    @Test
    fun aSecondTapCountsTheRunningPartOnlyOnce() = queueTest(tmp.root) {
        free = 382_938_623L
        assertStarted(queue.start(plan(routing = listOf("E5_N50"))))
        routing.received = 150_000_000
        free -= routing.received
        val needed = 382_938_623L - 150_000_000L + 25_934_402L
        assertEquals(StartResult.NoSpace(needed, free, false), queue.start(plan(listOf("N50E006"))))
        assertEquals("die laufende Schlange bleibt, wie sie ist", listOf("E5_N50"), open)
        assertEquals("E5_N50", loading)
        free = needed
        assertStarted(queue.start(plan(listOf("N50E006"))))
    }

    @Test
    fun continuingChecksTheSpaceAgain() = queueTest(tmp.root) {
        queue.start(plan(listOf("N50E006")))
        fail(LoadFailure.WriteFailed)
        free = 1_000
        val noSpace = StartResult.NoSpace(225_934_402L, 1_000, false)
        assertEquals(noSpace, queue.again())
        assertEquals(noSpace, queue.resume())
        assertEquals("der Fehler bleibt stehen", LoadFailure.WriteFailed, failure)
    }

    // --- Ziel 5: Fehler ---

    @Test
    fun afterAnErrorTheQueueStopsAndNothingRepeatsItself() = queueTest(tmp.root) {
        for (error in listOf(LoadFailure.ServerSilent, LoadFailure.ServerError, LoadFailure.Interrupted, LoadFailure.WriteFailed, LoadFailure.Damaged, LoadFailure.NoSpace(9, 1))) {
            started.clear()
            queue.start(plan(listOf("N50E006", "N50E007"), listOf("E5_N50")))
            finish()
            fail(error)
            test.testScheduler.advanceTimeBy(3_600_000)
            assertEquals(QueueState(QueuePhase.STOPPED, parts("N50E007", "E5_N50"), part = part("N50E007"), failure = error), queue.state.value)
            assertNull(loading)
            assertEquals("$error: kein zweiter Versuch", listOf("N50E006", "N50E007"), started)
            assertEquals("Fertiges bleibt", listOf("N50E006"), files())
            queue.cancel()
            File(disk, "N50E006").delete()
        }
    }

    @Test
    fun onceMoreLoadsAllThatIsStillMissing() = queueTest(tmp.root) {
        queue.start(plan(listOf("N50E006", "N50E007"), listOf("E5_N50")))
        finish()
        fail(LoadFailure.Damaged)
        assertStarted(queue.again())
        assertNull(failure)
        finish()
        finish()
        assertEquals(listOf("N50E006", "N50E007", "N50E007", "E5_N50"), started)
        assertEquals(QueuePhase.IDLE, phase)
    }

    /** Ein Tipp in einer anderen Gegend lädt nur diese, nicht noch 183 MB vom letzten Mal. */
    @Test
    fun aNewTapAfterAnErrorForgetsTheOldRest() = queueTest(tmp.root) {
        queue.start(plan(routing = listOf("E5_N50")))
        fail(LoadFailure.ServerError)
        queue.start(plan(listOf("N47E011")))
        assertEquals(listOf("N47E011"), open)
    }

    @Test
    fun whatTheServerDoesNotHaveIsRememberedAndTheRestGoesOn() = queueTest(tmp.root) {
        queue.start(plan(listOf("N54E007", "N54E008"), listOf("E5_N50")))
        finish(PartResult.NotAvailable)
        assertEquals(setOf("N54E007"), queue.unavailable.value)
        assertEquals("N54E008", loading)
        finish()
        finish()
        assertEquals(QueuePhase.IDLE, phase)
        val row = TileRow.elevation(AreaRegion.around(54.5, 7.5), disk, queue.unavailable.value)
        assertEquals("Gibt es für diese Gegend nicht", DataState.UNAVAILABLE, row.state)
    }

    @Test
    fun aMapThatIsGoneIsAnError() = queueTest(tmp.root, withMaps = true) {
        queue.start(plan(map = MapPart.SOUTH))
        finish(PartResult.NotAvailable)
        assertEquals(QueuePhase.STOPPED, phase)
        assertEquals(LoadFailure.MapGone, failure)
        assertTrue(queue.unavailable.value.isEmpty())
    }

    @Test
    fun withoutInternetTheServerIsNotToBlame() = queueTest(tmp.root) {
        network.works = false
        queue.start(plan(listOf("N50E006")))
        fail(LoadFailure.ServerSilent)
        test.testScheduler.advanceTimeBy(10_000)
        assertEquals(LoadFailure.NoInternet, failure)
    }

    @Test
    fun everyAnswerHasItsKind() {
        val space = PartResult.Failed(LoadFailure.NoSpace(9, 1))
        fun failed(failure: LoadFailure) = PartResult.Failed(failure)
        val file = File("x")
        assertEquals(
            listOf(
                PartResult.Done, PartResult.NotAvailable, PartResult.Cancelled, space, failed(LoadFailure.ServerSilent),
                failed(LoadFailure.Interrupted), failed(LoadFailure.ServerError), failed(LoadFailure.ServerError), failed(LoadFailure.WriteFailed),
            ),
            listOf(
                TileDownload.Done(file, 1), TileDownload.NotAvailable, TileDownload.Cancelled, TileDownload.NoSpace(9, 1), TileDownload.NoConnection(""),
                TileDownload.Interrupted(1, 2, ""), TileDownload.HttpError(301), TileDownload.BadSize(-1), TileDownload.WriteFailed(""),
            ).map { it.asPart() },
        )
        assertEquals(
            listOf(
                PartResult.Done, PartResult.NotAvailable, PartResult.Cancelled, space, failed(LoadFailure.ServerSilent),
                failed(LoadFailure.Interrupted), failed(LoadFailure.ServerError), failed(LoadFailure.ServerError), failed(LoadFailure.WriteFailed), failed(LoadFailure.Damaged),
            ),
            listOf(
                DemDownload.Done(file), DemDownload.NotAvailable, DemDownload.Cancelled, DemDownload.NoSpace(9, 1), DemDownload.NoConnection(""),
                DemDownload.Interrupted(1, 2, ""), DemDownload.HttpError(503), DemDownload.BadSize(-1), DemDownload.WriteFailed(""), DemDownload.Damaged(""),
            ).map { it.asPart() },
        )
    }

    // --- Mengentest: vier Höhen- und vier Routen-Gebiete, Abbruch an jeder Stelle ---

    @Test
    fun eightPartsCancelledAtEveryPlace() {
        val all = ELEVATION + ROUTING
        for (done in 0..all.size) queueTest(tmp.newFolder("cancel$done")) {
            assertStarted(queue.start(plan(ELEVATION, ROUTING)))
            repeat(done) { finish() }
            assertEquals(all.getOrNull(done), loading)
            queue.cancel()
            assertNull(loading)
            assertEquals("nach $done Teilen", all.take(done).sorted(), files())
            assertFalse(planFile.exists())
            val expected = if (done == all.size) StartResult.NothingToDo else StartResult.Started
            assertEquals(expected, queue.start(plan(ELEVATION, ROUTING)))
            repeat(all.size - done) { finish() }
            assertEquals("jedes fertige Teil nur einmal", all.take(done) + all.drop(done).let { if (it.isEmpty()) it else listOf(it[0]) + it }, started)
            assertEquals(all.sorted(), files())
            assertEquals(QueueState(), queue.state.value)
        }
    }

    private fun part(name: String) = LoadPart(if (name.startsWith("E")) PartKind.ROUTING else PartKind.ELEVATION, name)
    private fun parts(vararg names: String) = names.map(::part)
}
