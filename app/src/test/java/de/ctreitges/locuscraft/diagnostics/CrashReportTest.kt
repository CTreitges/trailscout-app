package de.ctreitges.locuscraft.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Absturzspur (V18): bleibt lokal lesbar, enthält keine Meldungstexte, gibt den Absturz immer weiter. */
class CrashReportTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val error = IllegalStateException("Tour Eifel bei 50.123456, 7.654321", RuntimeException("content://downloads/geheim.gpx"))
    private var passedOn: Throwable? = null
    private val next = Thread.UncaughtExceptionHandler { _, e -> passedOn = e }

    @Test
    fun traceNamesClassAndLineButNoMessage() {
        val text = CrashReport.trace(error, 0, "TrailScout 1")
        assertTrue(text, text.contains("java.lang.IllegalStateException\n"))
        assertTrue(text, text.contains("Caused by: java.lang.RuntimeException\n"))
        assertTrue(text, text.contains("CrashReportTest.kt:"))
        for (secret in listOf("Eifel", "50.123456", "7.654321", "geheim")) assertFalse(secret, text.contains(secret))
    }

    @Test
    fun handlerKeepsOnlyTheLastCrashAndPassesItOn() {
        val file = File(folder.root, "neu/crash.txt")
        val handler = CrashHandler(file, "TrailScout 1", next)
        handler.uncaughtException(Thread.currentThread(), IllegalArgumentException())
        handler.uncaughtException(Thread.currentThread(), error)
        assertSame(error, passedOn)
        assertTrue(file.readText().contains("IllegalStateException"))
        assertFalse(file.readText().contains("IllegalArgumentException"))
    }

    @Test
    fun handlerPassesOnEvenIfWritingFails() {
        val blocked = folder.newFile("datei")
        CrashHandler(File(blocked, "crash.txt"), "TrailScout 1", next).uncaughtException(Thread.currentThread(), error)
        assertSame(error, passedOn)
    }

    @Test
    fun endlessCauseChainStaysShort() {
        val a = RuntimeException()
        val b = RuntimeException(a)
        a.initCause(b)
        assertTrue(CrashReport.trace(a, 0, "v").length <= CrashReport.MAX_CHARS)
    }

    @Test
    fun reportOnlyExistsAfterACrash() {
        val swiped = ProcessEnd(1_000, "USER_REQUESTED", crash = false)
        assertNull(CrashReport.text("Pixel", listOf(swiped), trace = null))
        val text = CrashReport.text("Pixel", listOf(ProcessEnd(2_000, "CRASH_NATIVE", crash = true), swiped), trace = null)!!
        assertTrue(text, text.startsWith("Pixel\n") && text.contains("CRASH_NATIVE") && text.contains("USER_REQUESTED"))
        assertTrue(CrashReport.text("Pixel", emptyList(), "at Foo")!!.endsWith("at Foo"))
    }

    @Test
    fun aCrashIsAnnouncedOnlyOnce() {
        val ends = listOf(ProcessEnd(5_000, "USER_REQUESTED", false), ProcessEnd(3_000, "ANR", true), ProcessEnd(1_000, "CRASH", true))
        assertEquals(3_000L, CrashReport.unseen(ends, seenMillis = 2_000))
        assertNull(CrashReport.unseen(ends, seenMillis = 3_000))
    }
}
