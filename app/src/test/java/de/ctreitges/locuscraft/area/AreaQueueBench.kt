package de.ctreitges.locuscraft.area

import de.ctreitges.locuscraft.routing.files.DownloadOwner
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import java.io.File

/**
 * Die Schlange mit nachgestellten Downloads: echte Dateien, kein Netz, jedes Teil endet erst mit [finish]. Verhält sich
 * wie `RoutingData` und `ElevationData`: Das Ergebnis kommt, bevor der Platz frei wird, und Abbrechen ohne eigenen
 * Download tut nichts. [disk] ist das Handy, es übersteht einen Neustart ([restarted]).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AreaQueueBench(val test: TestScope, val disk: File, withMaps: Boolean = false) {
    /** Jeder begonnene Download der Schlange in Reihenfolge, auch ein wiederholter. */
    val started = mutableListOf<String>()
    val elevation = FakeLoader()
    val routing = FakeLoader()
    val maps = FakeLoader()
    private val loaders = mapOf(PartKind.ELEVATION to elevation, PartKind.ROUTING to routing) +
        if (withMaps) mapOf(PartKind.MAP to maps) else emptyMap()
    val network = FakeNetwork()
    var free = 100_000_000_000L
    val planFile = File(disk, LoadPlanFile.FILE_NAME)

    /** Wie in der App auf dem Haupt-Thread: Was gestartet wird, läuft sofort. */
    val queue = AreaDownloads(
        scope = test.backgroundScope + UnconfinedTestDispatcher(test.testScheduler),
        loaders = loaders, network = network, planFile = LoadPlanFile(planFile), freeBytes = { free },
    )

    val phase get() = queue.state.value.phase
    val open get() = queue.state.value.open.map { it.name }
    val failure get() = queue.state.value.failure

    /** Was gerade lädt; schlägt fehl, wenn es mehr als eins ist. */
    val loading: String?
        get() = loaders.values.mapNotNull { it.name }.also { check(it.size <= 1) { "zugleich: $it" } }.firstOrNull()

    fun finish(result: PartResult = PartResult.Done) = loaders.values.first { it.name != null }.finish(result)
    fun fail(failure: LoadFailure) = finish(PartResult.Failed(failure))

    /** Fertige Dateien auf dem Handy; eine halbe wäre an der Endung zu sehen. */
    fun files(): List<String> = disk.list()!!.filter { it != LoadPlanFile.FILE_NAME }.sorted()

    /** Android hat die App beendet: neue Schlange, gleiches Handy; der halbe Download ist weg. */
    fun restarted(withMaps: Boolean = false): AreaQueueBench {
        disk.listFiles { f -> f.name.endsWith(HALF) }!!.forEach { it.delete() }
        return AreaQueueBench(test, disk, withMaps)
    }

    inner class FakeLoader : PartLoader {
        override val owner = MutableStateFlow<DownloadOwner?>(null)
        var name: String? = null
            private set
        var received = 0L
        var reserved = false
            private set

        /** Wie ein hängendes Lesen: Abbrechen wirkt erst, wenn der Test [finish] ruft. */
        var slowCancel = false
        private var onDone: (PartResult) -> Unit = {}

        override fun receivedBytes(name: String) = if (name == this.name) received else 0
        override fun isHere(name: String) = File(disk, name).isFile

        override suspend fun load(name: String): PartResult {
            started += name
            val result = CompletableDeferred<PartResult>()
            begin(name, DownloadOwner.AREA) { result.complete(it) }
            return result.await()
        }

        /** Planer, Rundtour oder Einstellungen laden. */
        fun begin(name: String, by: DownloadOwner, onDone: (PartResult) -> Unit = {}) {
            check(this.name == null) { "Der zweite Aufruf ginge verloren: $name neben ${this.name}" }
            this.name = name
            this.onDone = onDone
            owner.value = by
            File(disk, name + HALF).writeText("halb")
        }

        fun finish(result: PartResult = PartResult.Done) {
            val file = name!!
            File(disk, file + HALF).run { if (result == PartResult.Done) renameTo(File(disk, file)) else delete() }
            name = null
            onDone(result)
            if (name == null) owner.value = null
        }

        override fun cancelOwn() {
            if (owner.value == DownloadOwner.AREA && name != null && !slowCancel) finish(PartResult.Cancelled)
        }

        /** „Abbrechen“ neben dem Fortschritt in Planer oder Einstellungen trifft jeden Download. */
        fun cancelFromElsewhere() = finish(PartResult.Cancelled)

        override fun reserve(on: Boolean) {
            reserved = on
        }
    }

    class FakeNetwork : AreaNetwork {
        private val reported = MutableStateFlow(NetworkKind.UNMETERED)
        var works = true

        /** Was Android zuletzt gemeldet hat. */
        var kind: NetworkKind by reported::value

        /** Was Android auf Nachfrage sagt, wenn es der Meldung widerspricht; null = dasselbe. */
        var answer: NetworkKind? = null

        /** So oft hat sich die Schlange angemeldet. */
        var listened = 0
            private set

        private var asked = 0

        /** Wie `NetworkWatch`: erst der Stand auf Nachfrage, gleich danach die Meldung. */
        override val changes = flow {
            check(++listened <= 100) { "Die Schlange meldet sich im Kreis an" }
            emit(now())
            emitAll(reported)
        }.distinctUntilChanged()

        override fun now(): NetworkKind {
            check(++asked <= 1_000) { "Die Schlange fragt im Kreis" }
            return answer ?: kind
        }
        override fun online() = works
    }

    companion object {
        const val HALF = ".part"
        val ELEVATION = listOf("N50E006", "N50E007", "N49E006", "N49E007")
        val ROUTING = listOf("E5_N50", "E10_N50", "E5_N45", "E10_N45")

        fun plan(elevation: List<String> = emptyList(), routing: List<String> = emptyList(), map: MapPart? = null) = LoadPlan(elevation, routing, map)

        fun queueTest(disk: File, withMaps: Boolean = false, body: suspend AreaQueueBench.() -> Unit) =
            runTest { AreaQueueBench(this, disk, withMaps).body() }

        fun AreaQueueBench.assertStarted(result: StartResult) = assertEquals(StartResult.Started, result)
    }
}
