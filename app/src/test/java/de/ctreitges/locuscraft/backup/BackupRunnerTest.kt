package de.ctreitges.locuscraft.backup

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

/**
 * Ablauf von „Sicherung anlegen“: Abbruch der Ordnerwahl, keine zweite Sicherung gleichzeitig, Fortschritt, die
 * passende Meldung je Ergebnis, danach ist der Knopf wieder frei. Bau und Ordner sind nachgebildet.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class BackupRunnerTest {
    @get:Rule val tmp = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private val tree = Uri.parse("content://test/tree/1")
    private var builds = 0

    private var lastFile: File? = null

    private fun built(): BuiltBackup {
        val file = File(tmp.newFolder(), "TrailScout-Sicherung-x.zip").apply { writeBytes(ByteArray(100)) }
        lastFile = file
        return BuiltBackup(file, BackupLayout.Counts(11, 100, 4012, 6))
    }

    /** Ordner, der alles annimmt ([fail] = Schreiben scheitert, [keepPart] = Teil-Datei lässt sich nicht löschen). */
    private class Folder(val fail: Boolean = false, val keepPart: Boolean = false) : SaveFolder {
        override fun create(name: String) = name
        override fun write(id: String, source: File) = if (fail) throw IOException("voll") else Unit
        override fun canRename(id: String) = true
        override fun rename(id: String, name: String) = name
        override fun describe(id: String): Pair<String, Long?> = id to null
        override fun hasContent(id: String) = true
        override fun delete(id: String) = if (keepPart) throw IOException("bleibt") else Unit
    }

    private fun runner(folder: SaveFolder = Folder(), build: suspend ((Int, Int) -> Unit) -> BuiltBackup = { p ->
        builds++
        p(17, 17)
        built()
    }) = BackupRunner(context, scope, build, { folder }, io = dispatcher)

    @Test
    fun cancelledFolderChoiceSaysSoAndBuildsNothing() {
        val r = runner()
        r.start(null)
        scope.testScheduler.advanceUntilIdle()
        assertEquals("Keine Sicherung angelegt: Es wurde kein Ordner gewählt.", r.message)
        assertFalse(r.running)
        assertEquals(0, builds)
    }

    @Test
    fun secondStartWhileRunningIsIgnored() {
        val gate = CompletableDeferred<Unit>()
        val r = runner(build = { p ->
            builds++
            p(5, 17)
            gate.await()
            built()
        })
        r.start(tree)
        scope.testScheduler.advanceUntilIdle()
        assertTrue(r.running)
        assertEquals(BackupProgress(5, 17), r.progress)
        r.start(tree)
        r.start(null)
        assertNull("Abbruch während der Sicherung ändert nichts", r.message)
        gate.complete(Unit)
        scope.testScheduler.advanceUntilIdle()
        assertEquals(1, builds)
        assertFalse(r.running)
        assertNull(r.progress)
    }

    @Test
    fun successShowsNameAndCountsAndFreesTheButton() {
        val r = runner()
        r.start(tree)
        scope.testScheduler.advanceUntilIdle()
        assertEquals("Sicherung gespeichert: TrailScout-Sicherung-x.zip · Tracks: 11 · Punkte: 4012", r.message)
        assertFalse(r.running)
        assertFalse("Zwischendatei im Cache entfernt", lastFile!!.exists())
    }

    @Test
    fun folderProblemAndBuildProblemGetDifferentMessages() {
        val folder = runner(Folder(fail = true)).apply { start(tree) }
        val partLeft = runner(Folder(fail = true, keepPart = true)).apply { start(tree) }
        val broken = runner(build = { throw IllegalStateException("Speicher voll") }).apply { start(tree) }
        scope.testScheduler.advanceUntilIdle()
        assertTrue(folder.message!!.contains("Es liegt dort keine halbe Datei"))
        assertTrue(partLeft.message!!.contains("unfertige Datei"))
        assertTrue(broken.message!!.startsWith("Die Sicherung ließ sich nicht erstellen"))
        assertFalse(folder.running || partLeft.running || broken.running)
    }
}
