package de.ctreitges.locuscraft.area

import de.ctreitges.locuscraft.area.AreaQueueBench.Companion.assertStarted
import de.ctreitges.locuscraft.area.AreaQueueBench.Companion.plan
import de.ctreitges.locuscraft.area.AreaQueueBench.Companion.queueTest
import de.ctreitges.locuscraft.routing.files.DownloadOwner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Gesperrtes oder flackerndes Netz: Die Schlange wartet still, macht nach der Sperre allein weiter und lädt nie von selbst
 * endlos neu. Android sperrt der App das Netz schon wenige Sekunden nach dem Ausschalten des Bildschirms.
 */
class AreaBlockedNetworkTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private var AreaQueueBench.net: NetworkKind
        get() = network.kind
        set(value) { network.kind = value }

    private fun AreaQueueBench.later(ms: Long) = test.testScheduler.advanceTimeBy(ms)

    /** Wartet eine Stunde lang still: kein Ladeversuch, kein Fehler, keine neue Anmeldung bei Android. */
    private fun AreaQueueBench.assertWaitsQuietly(what: String) {
        val before = started.size to network.listened
        later(3_600_000)
        assertNull(what, loading)
        assertTrue("$what: $phase", queue.state.value.isRunning)
        assertNotEquals(what, QueuePhase.LOADING, phase)
        assertNull(what, failure)
        assertEquals("$what: Ladeversuche und Anmeldungen", before, started.size to network.listened)
    }

    // --- Sperre: gemeldet als „kein Netz“ ---

    @Test
    fun aBlockWhileAPartLoadsIsWaitedFor() = queueTest(tmp.root) {
        for (anyway in listOf(false, true)) {
            queue.start(plan(listOf("N50E006")), anyway)
            net = NetworkKind.NONE
            assertWaitsQuietly("anyway=$anyway")
            assertEquals("das halbe Teil ist weg", emptyList<String>(), files())
            net = NetworkKind.UNMETERED
            assertEquals("Ende der Sperre, ohne Tipp", "N50E006", loading)
            queue.cancel()
        }
    }

    /** Das Teil wird gerade noch fertig, das nächste beginnt erst nach der Sperre. */
    @Test
    fun aBlockAtTheEndOfAPartHoldsTheNextOne() = queueTest(tmp.root) {
        elevation.slowCancel = true
        queue.start(plan(listOf("N50E006"), listOf("E5_N50")), anyway = true)
        net = NetworkKind.NONE
        finish()
        assertEquals("fertig ist fertig", listOf("N50E006"), files())
        assertWaitsQuietly("zwischen zwei Teilen")
        net = NetworkKind.METERED
        assertEquals("E5_N50", loading)
        assertEquals(listOf("N50E006", "E5_N50"), started)
    }

    /** Erst wartet sie auf den Planer, dann kommt die Sperre. */
    @Test
    fun aBlockBeforeTheFirstPartIsWaitedFor() = queueTest(tmp.root) {
        for (anyway in listOf(false, true)) {
            routing.begin("E5_N45", DownloadOwner.PLANNER)
            queue.start(plan(listOf("N50E006")), anyway)
            net = NetworkKind.NONE
            routing.finish(PartResult.Cancelled)
            assertWaitsQuietly("anyway=$anyway")
            net = NetworkKind.UNMETERED
            assertEquals("N50E006", loading)
            queue.cancel()
        }
    }

    @Test
    fun aRestartWhileBlockedWaitsAndGoesOn() = queueTest(tmp.root) {
        for (anyway in listOf(false, true)) {
            planFile.writeText("ELEVATION N50E006 ${if (anyway) "any" else "wifi"}")
            val again = restarted().apply { net = NetworkKind.NONE }
            assertStarted(again.queue.resume())
            again.assertWaitsQuietly("anyway=$anyway")
            again.net = NetworkKind.METERED
            assertEquals("Netz-Regel des Tipps", if (anyway) "N50E006" else null, again.loading)
            again.net = NetworkKind.UNMETERED
            assertEquals("N50E006", again.loading)
            again.queue.cancel()
        }
    }

    // --- Widerspruch: Auf Nachfrage kein Netz, gemeldet ist weiter das WLAN ---

    @Test
    fun aContradictionNeverTurnsInCircles() = queueTest(tmp.root) {
        for (anyway in listOf(false, true)) for (error in listOf(LoadFailure.Interrupted, LoadFailure.ServerSilent)) {
            started.clear()
            val before = network.listened
            queue.start(plan(listOf("N50E006")), anyway)
            network.answer = NetworkKind.NONE
            fail(error)
            repeat(50) {
                later(5_001)
                if (loading != null) fail(LoadFailure.ServerSilent)
            }
            assertEquals("anyway=$anyway, $error: Ladeversuche", listOf("N50E006"), started)
            assertEquals("Anmeldungen", 1, network.listened - before)
            assertEquals(QueuePhase.STOPPED, phase)
            assertEquals(error, failure)
            network.answer = null
            queue.cancel()
        }
    }

    @Test
    fun aRestartWithAContradictionNeverTurnsInCircles() = queueTest(tmp.root) {
        planFile.writeText("ELEVATION N50E006 any\nROUTING E5_N50 wifi")
        val later = restarted()
        later.network.answer = NetworkKind.NONE
        assertStarted(later.queue.resume())
        repeat(50) {
            if (later.loading != null) later.fail(LoadFailure.ServerSilent)
            later(5_001)
        }
        assertEquals(listOf("N50E006"), later.started)
        assertEquals(1, later.network.listened)
        assertEquals(QueuePhase.STOPPED, later.phase)
    }

    // --- Grenze: Jeder verlorene Versuch lädt von vorn ---

    /** Funkloch: Das Netz ist weg, das halbe Teil auch; danach kommt das mobile Netz wieder. */
    private fun AreaQueueBench.gap(then: NetworkKind) {
        net = NetworkKind.NONE
        net = then
    }

    @Test
    fun afterTheSecondLossOnMobileItStopsUntilATap() = queueTest(tmp.root) {
        net = NetworkKind.METERED
        queue.start(plan(routing = listOf("E5_N50")), anyway = true)
        gap(NetworkKind.METERED)
        assertEquals("nach dem ersten Funkloch weiter", "E5_N50", loading)
        fail(LoadFailure.Interrupted) // hier kommt der Abriss vor der Meldung
        gap(NetworkKind.METERED)
        repeat(20) { gap(NetworkKind.METERED); later(60_000) }
        assertEquals("zwei Anfänge zu je 183 MB, mehr nicht", listOf("E5_N50", "E5_N50"), started)
        assertEquals(QueuePhase.STOPPED, phase)
        assertEquals(LoadFailure.Interrupted, failure)

        queue.resume()
        assertNull("nur mit einem Tipp", loading)
        assertEquals(LoadFailure.Interrupted, failure)

        assertStarted(queue.again(anyway = true))
        gap(NetworkKind.METERED)
        assertEquals("„Noch einmal“ zählt neu", "E5_N50", loading)
        gap(NetworkKind.METERED)
        assertEquals(LoadFailure.Interrupted, failure)
        assertEquals(4, started.size)
    }

    @Test
    fun afterTheFifthLossInTheWifiItStopsUntilATap() = queueTest(tmp.root) {
        for (anyway in listOf(false, true)) {
            started.clear()
            queue.start(plan(routing = listOf("E5_N50")), anyway)
            repeat(4) {
                gap(NetworkKind.UNMETERED)
                assertEquals("Verlust ${it + 1}", "E5_N50", loading)
            }
            net = NetworkKind.NONE
            assertEquals("gleich beim fünften", QueuePhase.STOPPED, phase)
            assertEquals(LoadFailure.Interrupted, failure)
            repeat(20) { gap(NetworkKind.UNMETERED); later(60_000) }
            assertEquals(5, started.size)
            assertStarted(queue.again())
            gap(NetworkKind.UNMETERED)
            assertEquals("„Noch einmal“ zählt neu", "E5_N50", loading)
            queue.cancel()
        }
    }

    @Test
    fun waitingIsNoLossAndEveryPartCountsForItself() = queueTest(tmp.root) {
        queue.start(plan(listOf("N50E006", "N50E007")))
        for (part in listOf("N50E006", "N50E007")) {
            repeat(4) {
                gap(NetworkKind.METERED)
                repeat(10) { gap(NetworkKind.METERED); later(60_000) }
                net = NetworkKind.UNMETERED
                assertEquals("$part, Verlust ${it + 1}", part, loading)
            }
            finish()
        }
        assertEquals(QueueState(), queue.state.value)
        assertEquals(listOf("N50E006", "N50E007"), files())
    }

    /** Verluste im WLAN zu Hause nehmen dem mobilen Netz keinen Versuch weg, aber auch hier ist Schluss. */
    @Test
    fun wifiAndMobileCountSeparately() = queueTest(tmp.root) {
        queue.start(plan(routing = listOf("E5_N50")), anyway = true)
        repeat(3) { gap(NetworkKind.UNMETERED) }
        gap(NetworkKind.METERED)
        gap(NetworkKind.METERED)
        assertEquals("ein Verlust im mobilen Netz", "E5_N50", loading)
        gap(NetworkKind.METERED)
        assertEquals("der zweite", LoadFailure.Interrupted, failure)
        assertEquals(6, started.size)
    }
}
