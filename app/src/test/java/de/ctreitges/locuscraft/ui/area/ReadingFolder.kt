package de.ctreitges.locuscraft.ui.area

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import org.junit.rules.ExternalResource
import org.junit.rules.TemporaryFolder
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext

/**
 * Testordner samt dem Faden [io], auf dem das Blatt ihn liest. Nach dem Test läuft erst die letzte Lesung zu Ende, dann wird
 * geräumt: Schließt das Blatt, wartet nur niemand mehr auf die Lesung, sie selbst läuft weiter.
 *
 * Gehört nach außen (`order` kleiner als bei der Compose-Regel): Solange das Blatt offen ist, kann es neu lesen.
 */
class ReadingFolder : TestRule {
    private val folder = TemporaryFolder()
    private val reader = Executors.newSingleThreadExecutor { Thread(it, "lesen") }
    private val readerDispatcher = reader.asCoroutineDispatcher()

    /** Zählt jede Lesung, sobald sie bestellt ist, nicht erst, wenn sie beginnt. */
    private val ordered = AtomicInteger()
    private val lastReading = object : ExternalResource() {
        override fun after() {
            reader.shutdown()
            check(reader.awaitTermination(20, TimeUnit.SECONDS)) { "Die letzte Lesung endet nicht" }
        }
    }

    val io: CoroutineDispatcher = object : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            ordered.incrementAndGet()
            readerDispatcher.dispatch(context, block)
        }
    }
    val root: File get() = folder.root

    fun newFolder(name: String): File = folder.newFolder(name)

    /** Wartet, bis keine Lesung mehr aussteht und ihr Stand zu sehen ist. [show] bringt das Blatt auf den Stand von jetzt. */
    fun settle(show: () -> Unit) {
        show()
        do {
            val before = ordered.get()
            reader.submit {}.get(20, TimeUnit.SECONDS)
            show()
        } while (ordered.get() != before)
    }

    override fun apply(base: Statement, description: Description): Statement = folder.apply(lastReading.apply(base, description), description)
}
