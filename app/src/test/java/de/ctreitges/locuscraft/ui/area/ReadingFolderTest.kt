package de.ctreitges.locuscraft.ui.area

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.Description
import org.junit.runners.model.Statement
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Der Testordner bleibt, bis die letzte Lesung zu Ende ist, auch wenn das Blatt sie abgebrochen hat. */
class ReadingFolderTest {
    @get:Rule
    val folder = ReadingFolder()

    /** Der neue Stand löst gleich die nächste Lesung aus: Auch die ist zu sehen, bevor der Test weitergeht. */
    @Test
    fun settlingWaitsForTheReadingThatFollows() {
        val read = CopyOnWriteArrayList<String>()
        fun order(name: String) = CoroutineScope(folder.io).launch {
            Thread.sleep(50)
            read += name
        }
        order("erste")
        var shown = emptyList<String>()
        folder.settle {
            shown = read.toList()
            if (shown == listOf("erste")) order("zweite")
        }
        assertEquals(listOf("erste", "zweite"), shown)
    }

    @Test
    fun theFolderStaysUntilTheLastReadingIsDone() {
        val disk = ReadingFolder()
        lateinit var phone: File
        var read: List<String>? = null
        val test = object : Statement() {
            override fun evaluate() {
                phone = disk.newFolder("handy").apply { resolve("N50E006.hgt").writeText("da") }
                val begun = CountDownLatch(1)
                val reading = CoroutineScope(disk.io).launch {
                    begun.countDown()
                    val end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(500)
                    while (phone.exists() && System.nanoTime() < end) Thread.sleep(5) // wer zu früh räumt, räumt jetzt
                    read = phone.list()?.toList()
                }
                begun.await()
                reading.cancel() // wie beim Schließen des Blatts
            }
        }
        disk.apply(test, Description.EMPTY).evaluate()
        assertEquals(listOf("N50E006.hgt"), read)
        assertFalse("danach ist geräumt", phone.exists())
    }
}
