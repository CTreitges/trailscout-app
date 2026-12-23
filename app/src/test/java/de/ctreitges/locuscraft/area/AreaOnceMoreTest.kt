package de.ctreitges.locuscraft.area

import de.ctreitges.locuscraft.area.AreaQueueBench.Companion.assertStarted
import de.ctreitges.locuscraft.area.AreaQueueBench.Companion.plan
import de.ctreitges.locuscraft.area.AreaQueueBench.Companion.queueTest
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Knöpfe im Blatt, die nie ohne Wirkung sein dürfen, und Teile, die inzwischen auf anderem Weg angekommen sind. */
class AreaOnceMoreTest {
    @get:Rule
    val tmp = TemporaryFolder()

    /** So kommt ein Teil an, das Planer oder Einstellungen geladen haben. */
    private fun AreaQueueBench.arrived(name: String) = File(disk, name).writeText("da")

    // --- „Noch einmal“ ist nie ein toter Knopf ---

    @Test
    fun onceMoreClearsAnErrorThatIsSolvedElsewhere() = queueTest(tmp.root) {
        queue.start(plan(routing = listOf("E5_N50")))
        fail(LoadFailure.ServerError)
        arrived("E5_N50")
        assertEquals(StartResult.NothingToDo, queue.again())
        assertEquals("sonst bliebe „Noch einmal“ ohne Wirkung stehen", QueueState(), queue.state.value)
        assertEquals("auch nicht nach einem Neustart", QueueState(), restarted().queue.state.value)
    }

    @Test
    fun loadingTheSolvedPartAgainClearsTheErrorToo() = queueTest(tmp.root) {
        queue.start(plan(routing = listOf("E5_N50")))
        fail(LoadFailure.ServerError)
        arrived("E5_N50")
        assertEquals(StartResult.NothingToDo, queue.start(plan(routing = listOf("E5_N50"))))
        assertEquals(QueueState(), queue.state.value)
    }

    @Test
    fun aTapThatFindsNothingToDoKeepsWhatIsStillMissing() = queueTest(tmp.root) {
        queue.start(plan(listOf("N50E006")))
        fail(LoadFailure.ServerError)
        arrived("N50E007")
        val before = queue.state.value
        assertEquals(StartResult.NothingToDo, queue.start(plan(listOf("N50E007"))))
        assertEquals(before, queue.state.value)
    }

    // --- Nichts zählt doppelt ---

    @Test
    fun whatArrivedElsewhereNeedsNoSpaceAnyMore() = queueTest(tmp.root) {
        queue.start(plan(listOf("N50E006"), listOf("E5_N50")))
        network.kind = NetworkKind.METERED
        assertEquals("nur dann darf der Planer laden", QueuePhase.WAITS_FOR_WIFI, phase)
        arrived("E5_N50")
        network.answer = NetworkKind.UNMETERED
        free = plan(listOf("N50E006", "N50E007")).spaceBytes
        assertStarted(queue.start(plan(listOf("N50E007"))))
        assertEquals(listOf("N50E006", "N50E007"), open)
    }

    @Test
    fun onceMoreNeedsNoSpaceForThePartThatArrived() = queueTest(tmp.root) {
        queue.start(plan(routing = listOf("E5_N50", "E10_N50")))
        fail(LoadFailure.ServerError)
        arrived("E5_N50")
        free = plan(routing = listOf("E10_N50")).spaceBytes
        assertStarted(queue.again())
        assertEquals("E10_N50", loading)
    }

    @Test
    fun theMobileQuestionCountsOnlyWhatIsStillMissing() = queueTest(tmp.root) {
        network.kind = NetworkKind.METERED
        assertStarted(queue.start(plan(routing = listOf("E5_N50")), anyway = true))
        fail(LoadFailure.ServerError)
        queue.again(anyway = true)
        network.kind = NetworkKind.NONE // hält an, damit der Planer laden könnte
        assertEquals(QueuePhase.WAITS_FOR_INTERNET, phase)
        arrived("E5_N50")
        network.answer = NetworkKind.METERED
        assertStarted(queue.start(plan(listOf("N50E006")))) // 10 MB, nicht 193 MB
    }

    // --- Die Reihenfolge der Zeichen nach außen ---

    @Test
    fun whoSeesLoadingFindsTheOthersHeldBack() = queueTest(tmp.root) {
        val seen = mutableListOf<Pair<QueuePhase, Boolean>>()
        test.backgroundScope.launch(UnconfinedTestDispatcher(test.testScheduler)) {
            queue.state.collect { seen += it.phase to routing.reserved }
        }
        queue.start(plan(listOf("N50E006")))
        finish()
        assertEquals(listOf(QueuePhase.IDLE to false, QueuePhase.LOADING to true), seen.take(2))
    }

    // --- Vor jedem Teil einmal nachfragen: Ohne Rückruf von Android merkt die Schlange den Wechsel zu mobil zu spät ---

    @Test
    fun noNewPartBeginsMobileWhenAndroidHasNotToldTheChange() = queueTest(tmp.root) {
        queue.start(plan(listOf("N50E006", "N50E007")))
        network.answer = NetworkKind.METERED // Android sagt es nur auf Nachfrage
        finish()
        assertNull("kein Teil ungefragt mobil", loading)
        assertEquals(QueuePhase.WAITS_FOR_WIFI, phase)
        test.testScheduler.advanceTimeBy(60_000)
        assertEquals("auch später nicht", listOf("N50E006"), started)
        network.answer = null
        test.testScheduler.advanceTimeBy(6_000)
        assertEquals("im WLAN allein weiter", "N50E007", loading)
    }

    @Test
    fun loadAnywayWorksEvenThen() = queueTest(tmp.root) {
        queue.start(plan(listOf("N50E006", "N50E007")))
        network.answer = NetworkKind.METERED
        finish()
        assertEquals(QueuePhase.WAITS_FOR_WIFI, phase)
        queue.loadAnyway()
        assertEquals("N50E007", loading)
    }
}
