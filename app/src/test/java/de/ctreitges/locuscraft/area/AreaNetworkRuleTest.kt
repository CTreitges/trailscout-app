package de.ctreitges.locuscraft.area

import de.ctreitges.locuscraft.area.AreaQueueBench.Companion.ELEVATION
import de.ctreitges.locuscraft.area.AreaQueueBench.Companion.assertStarted
import de.ctreitges.locuscraft.area.AreaQueueBench.Companion.plan
import de.ctreitges.locuscraft.area.AreaQueueBench.Companion.queueTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Netz-Regel der Schlange: nie ungefragt viel über das mobile Netz, im WLAN allein weiter (data-and-guides.md A.4). */
class AreaNetworkRuleTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private var AreaQueueBench.net: NetworkKind
        get() = network.kind
        set(value) { network.kind = value }

    @Test
    fun over50MegabytesOnMobileItAsksFirst() = queueTest(tmp.root) {
        net = NetworkKind.METERED
        val wanted = plan(listOf("N50E006"), listOf("E5_N50"))
        assertEquals(StartResult.AskMobile(LoadSize(187_938_623, 192_938_623)), queue.start(wanted))
        assertNull(loading)
        assertEquals(QueueState(), queue.state.value)
        assertStarted(queue.start(wanted, anyway = true))
        assertEquals("N50E006", loading)
        finish()
        assertEquals("ohne zweite Frage weiter", "E5_N50", loading)
    }

    @Test
    fun aLittleOnMobileNeedsNoQuestion() = queueTest(tmp.root) {
        net = NetworkKind.METERED
        assertStarted(queue.start(plan(ELEVATION))) // höchstens 40 MB
        assertEquals("N50E006", loading)
        assertEquals("zusammen über 50 MB", StartResult.AskMobile(LoadSize(30_000_000, 60_000_000)), queue.start(plan(listOf("N51E006", "N51E007"))))
        assertEquals("die laufende Schlange bleibt", ELEVATION.sorted(), open.sorted())
    }

    /** Die Obergrenze zählt: 33,8 MB und bis zu 20 MB könnten über 50 MB werden. */
    @Test
    fun theLargestPossibleSizeCounts() = queueTest(tmp.root) {
        net = NetworkKind.METERED
        assertEquals(StartResult.AskMobile(LoadSize(43_798_440, 53_798_440)), queue.start(plan(listOf("N55E008", "N55E009"), listOf("E5_N55"))))
        assertStarted(queue.start(plan(listOf("N55E008"), listOf("E5_N55"))))
    }

    @Test
    fun withoutWifiItWaitsAndGoesOnByItself() = queueTest(tmp.root) {
        queue.start(plan(listOf("N50E006", "N50E007")))
        finish()
        net = NetworkKind.METERED
        assertNull("auch ein kleines Teil lädt nicht mobil weiter", loading)
        assertEquals(QueuePhase.WAITS_FOR_WIFI, phase)
        assertEquals("das halbe Teil ist weg", listOf("N50E006"), files())
        net = NetworkKind.NONE
        assertEquals(QueuePhase.WAITS_FOR_WIFI, phase)
        net = NetworkKind.UNMETERED
        assertEquals("ohne neuen Tipp, von vorn", "N50E007", loading)
        finish()
        assertEquals(QueueState(), queue.state.value)
    }

    /** Der Abriss kommt meist zuerst, Android meldet das andere Netz erst danach. */
    @Test
    fun aConnectionThatBreaksWithTheWifiIsNoError() = queueTest(tmp.root) {
        for (failure in listOf(LoadFailure.Interrupted, LoadFailure.ServerSilent)) for (after in listOf(NetworkKind.NONE, NetworkKind.METERED)) {
            queue.start(plan(listOf("N50E006")))
            fail(failure)
            test.testScheduler.advanceTimeBy(2_000)
            assertEquals("noch kein Fehler", QueuePhase.LOADING, phase)
            net = after
            assertEquals("$failure, dann $after", QueuePhase.WAITS_FOR_WIFI, phase)
            assertNull(failure())
            net = NetworkKind.UNMETERED
            assertEquals("N50E006", loading)
            queue.cancel()
        }
    }

    @Test
    fun aConnectionThatBreaksInTheWifiIsAnError() = queueTest(tmp.root) {
        queue.start(plan(listOf("N50E006")))
        fail(LoadFailure.Interrupted)
        test.testScheduler.advanceTimeBy(5_001)
        assertEquals(QueuePhase.STOPPED, phase)
        assertEquals(LoadFailure.Interrupted, failure())
        net = NetworkKind.METERED
        net = NetworkKind.UNMETERED
        assertNull("nichts wiederholt sich von selbst", loading)
    }

    @Test
    fun loadAnywayLiftsTheRuleForEverythingOpen() = queueTest(tmp.root) {
        queue.start(plan(listOf("N50E006"), listOf("E5_N50")))
        net = NetworkKind.METERED
        queue.loadAnyway()
        assertEquals("N50E006", loading)
        finish()
        assertEquals("E5_N50", loading)
        net = NetworkKind.UNMETERED
        net = NetworkKind.METERED
        assertEquals("lädt in jedem Netz weiter", "E5_N50", loading)
        assertEquals("ohne Neustart des Teils", listOf("N50E006", "N50E006", "E5_N50"), started)
    }

    /** Beim Verlassen des Hauses reißt die Verbindung im WLAN ab; mit „Trotzdem laden“ geht es mobil weiter. */
    @Test
    fun withLoadAnywayAChangeOfNetworkIsNoError() = queueTest(tmp.root) {
        queue.start(plan(listOf("N50E006")), anyway = true)
        fail(LoadFailure.Interrupted)
        net = NetworkKind.METERED
        assertEquals("N50E006", loading)
        net = NetworkKind.NONE
        assertEquals("ganz ohne Netz wartet sie", QueuePhase.WAITS_FOR_INTERNET, phase)
        assertNull(failure())
        net = NetworkKind.METERED
        assertEquals("N50E006", loading)
    }

    /** „Trotzdem laden“ darf kein Knopf ohne Wirkung sein: Wer ihn schon getippt hat, wartet auf irgendein Netz. */
    @Test
    fun withoutAnyNetworkItSaysWhatItWaitsFor() = queueTest(tmp.root) {
        queue.start(plan(listOf("N50E006"), listOf("E5_N50")))
        net = NetworkKind.NONE
        assertEquals("im WLAN gestartet", QueuePhase.WAITS_FOR_WIFI, phase)
        queue.loadAnyway()
        assertEquals("Trotzdem laden", QueuePhase.WAITS_FOR_INTERNET, phase)
        assertNull(loading)
        net = NetworkKind.METERED
        assertEquals("N50E006", loading)
        finish()
        assertEquals("E5_N50", loading)
    }

    /** Ein Teil darf mobil laden, das andere nicht: erst Warten auf irgendein Netz, danach auf das WLAN. */
    @Test
    fun aMixedQueueWaitsForTheNetworkThatHelpsFirst() = queueTest(tmp.root) {
        queue.start(plan(routing = listOf("E5_N50")))
        net = NetworkKind.METERED
        queue.start(plan(listOf("N50E006")))
        net = NetworkKind.NONE
        assertEquals(QueuePhase.WAITS_FOR_INTERNET, phase)
        net = NetworkKind.METERED
        assertEquals("N50E006", loading)
        finish()
        assertEquals(QueuePhase.WAITS_FOR_WIFI, phase)
    }

    /** Ein neuer Tipp unterwegs lädt das Kleine sofort; was zu Hause gestartet wurde, wartet weiter auf das WLAN. */
    @Test
    fun aTapOnMobileDoesNotReleaseWhatWaitsForWifi() = queueTest(tmp.root) {
        queue.start(plan(routing = listOf("E5_N50")))
        net = NetworkKind.METERED
        assertStarted(queue.start(plan(listOf("N50E006"))))
        assertEquals("N50E006", loading)
        finish()
        assertEquals(QueuePhase.WAITS_FOR_WIFI, phase)
        assertEquals(listOf("E5_N50"), open)
    }

    /** Umgekehrt: Was im WLAN dazukommt, erbt die Erlaubnis für das mobile Netz nicht. */
    @Test
    fun aTapInTheWifiStaysInTheWifi() = queueTest(tmp.root) {
        net = NetworkKind.METERED
        queue.start(plan(listOf("N50E006")))
        net = NetworkKind.UNMETERED
        queue.start(plan(routing = listOf("E5_N50")))
        net = NetworkKind.METERED
        finish()
        assertEquals(QueuePhase.WAITS_FOR_WIFI, phase)
    }

    @Test
    fun cancelWhileWaitingEndsIt() = queueTest(tmp.root) {
        queue.start(plan(listOf("N50E006")))
        net = NetworkKind.METERED
        queue.cancel()
        net = NetworkKind.UNMETERED
        assertNull(loading)
        assertEquals(QueueState(), queue.state.value)
    }

    @Test
    fun withoutAnyNetworkNothingStarts() = queueTest(tmp.root) {
        net = NetworkKind.NONE
        assertEquals(StartResult.NoInternet, queue.start(plan(listOf("N50E006")), anyway = true))
        assertEquals(QueueState(), queue.state.value)
    }

    private fun AreaQueueBench.failure() = failure
}
