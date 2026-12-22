package de.ctreitges.locuscraft.backup

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/** Ablauf von „Sicherung einspielen“: prüfen, Vorschau, erst nach der Bestätigung schreiben, immer aufräumen. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class RestoreRunnerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val scope = TestScope(StandardTestDispatcher())
    private val uri = Uri.parse("content://test/TrailScout-Sicherung.zip")
    private val preview = RestorePreview(tracks = 12, points = 40, newTracks = 3, newPoints = 5, newFolders = 1, unreadable = 0)
    private val backup = OpenedBackup(preview, "2026-12-02T06:15:12Z", File("db"), emptyMap(), LibraryStock(emptyList(), emptyList(), emptyList()))
    private val calls = mutableListOf<String>()

    private fun runner(
        open: suspend () -> RestoreOpen = { RestoreOpen.Ready(backup) },
        restore: suspend () -> RestoreResult = { RestoreResult.Done(preview) },
    ) = RestoreRunner(
        context, scope,
        open = { calls += "prüfen"; open() },
        restore = { calls += "schreiben"; restore() },
        discard = { calls += "aufräumen" },
    )

    private fun idle() = scope.testScheduler.advanceUntilIdle()

    @Test
    fun nothingIsRestoredBeforeConfirm() {
        val runner = runner()
        runner.check(uri)
        assertEquals(RestoreStep.Checking, runner.step)
        idle()
        assertEquals(RestoreStep.Preview(preview, "2026-12-02T06:15:12Z"), runner.step)
        assertEquals(listOf("prüfen"), calls)

        runner.confirm()
        assertEquals(RestoreStep.Restoring, runner.step)
        idle()
        assertEquals(listOf("prüfen", "schreiben", "aufräumen"), calls)
        assertNull(runner.step)
        assertEquals("Eingespielt. Neu dazu: 3 Tracks, 5 Punkte, 1 Ordner.", runner.message)
    }

    // --- Reste einer ausgepackten Sicherung nach einem Prozessende ---

    private val cache = File(context.cacheDir, BackupRestore.WORK_DIR)

    /** Kopie einer Sicherung, wie sie ein beendeter Prozess liegen lässt. */
    private fun leftOver() = File(cache, "photos").apply { mkdirs() }.resolve("a.jpg").apply { writeText("jpeg") }

    /** Aufgeräumt wird wie in der App: mit [BackupRestore.clear] im echten Ordner. */
    private fun appRunner(restore: suspend () -> RestoreResult = { RestoreResult.Done(preview) }) = RestoreRunner(
        context, scope,
        open = {
            calls += "prüfen"
            leftOver()
            RestoreOpen.Ready(backup)
        },
        restore = { restore() },
        discard = {
            calls += "aufräumen"
            BackupRestore.clear(cache)
        },
    )

    private fun waitFor(what: String, check: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!check() && System.currentTimeMillis() < end) {
            idle()
            Thread.sleep(10)
        }
        assertTrue(what, check())
    }

    @Test
    fun theNextStartRemovesWhatAKilledRestoreLeft() {
        leftOver()
        val beside = listOf(
            File(context.cacheDir, "TrailScout-Sicherung.zip"), File(context.cacheDir, "backup/TrailScout-Sicherung.zip"),
            File(context.filesDir, "TrailScout-Sicherung.zip"),
        ).onEach { it.parentFile!!.mkdirs() }.onEach { it.writeText("Sicherung") }

        appRunner().removeLeftovers()
        assertTrue("nicht auf dem Haupt-Thread, sondern danach", cache.exists())

        waitFor("Zwischenspeicher weg") { !cache.exists() }
        assertEquals("Sicherungen daneben bleiben", listOf("Sicherung", "Sicherung", "Sicherung"), beside.map { it.readText() })
    }

    /** Drehen baut die Activity neu, und die ruft wieder auf: Die laufende Arbeit behält ihren Ordner. */
    @Test
    fun turningThePhoneNeverClearsARunningRestore() {
        val writing = CompletableDeferred<RestoreResult>()
        val runner = appRunner(restore = { writing.await() })
        runner.removeLeftovers()
        runner.check(uri)
        waitFor("Vorschau") { runner.step is RestoreStep.Preview }
        runner.removeLeftovers()
        idle()
        assertTrue("Vorschau", cache.exists())

        runner.confirm()
        idle()
        runner.removeLeftovers()
        idle()
        Thread.sleep(50)
        assertTrue("beim Einspielen", cache.exists())
        writing.complete(RestoreResult.Done(preview))
        waitFor("danach aufgeräumt") { !cache.exists() && runner.step == null }
    }

    /** Wer sofort nach dem Start eine Datei wählt, verliert sie nicht an das Aufräumen. */
    @Test
    fun aRestoreRightAfterTheStartWaitsForTheCleaning() {
        val cleaned = CompletableDeferred<Unit>()
        val runner = RestoreRunner(
            context, scope,
            open = { calls += "prüfen"; RestoreOpen.Ready(backup) },
            restore = { RestoreResult.Done(preview) },
            discard = { cleaned.await(); calls += "aufräumen" },
        )
        runner.removeLeftovers()
        runner.check(uri)
        idle()
        assertEquals(emptyList<String>(), calls)
        cleaned.complete(Unit)
        idle()
        assertEquals(listOf("aufräumen", "prüfen"), calls)
        assertEquals(RestoreStep.Preview(preview, "2026-12-02T06:15:12Z"), runner.step)
    }

    private fun messageFor(result: RestoreResult): String? {
        val runner = runner(restore = { result })
        runner.check(uri)
        idle()
        runner.confirm()
        idle()
        return runner.message
    }

    @Test
    fun resultNamesWhatIsMissing() {
        assertEquals(
            "Eingespielt. Neu dazu: 3 Tracks, 5 Punkte, 1 Ordner. " +
                "Nicht dabei: 1 Aufzeichnung, die beim Sichern noch nicht gespeichert war. " +
                "Nicht dabei: 2 Einträge mit fehlerhaften Werten. 4 Fotos ließen sich nicht speichern. Ihre Punkte sind da.",
            messageFor(RestoreResult.Done(preview.copy(unsaved = 1, unreadable = 2), failedPhotos = 4)),
        )
    }

    /** Gegenstück: Mehrzahl der Aufzeichnungen, Einzahl der fehlerhaften Einträge. */
    @Test
    fun resultUsesSingularAndPlural() {
        assertEquals(
            "Eingespielt. Neu dazu: 3 Tracks, 5 Punkte, 1 Ordner. " +
                "Nicht dabei: 2 Aufzeichnungen, die beim Sichern noch nicht gespeichert waren. " +
                "Nicht dabei: 1 Eintrag mit fehlerhaften Werten.",
            messageFor(RestoreResult.Done(preview.copy(unsaved = 2, unreadable = 1))),
        )
    }

    @Test
    fun closingThePreviewWritesNothingAndCleansUp() {
        val runner = runner()
        runner.check(uri)
        idle()
        runner.cancel()
        idle()
        assertEquals(listOf("prüfen", "aufräumen"), calls)
        assertNull(runner.step)
        assertEquals("Nichts eingespielt. Deine Tracks und Punkte sind unverändert.", runner.message)
        runner.confirm() // die verworfene Sicherung lässt sich nicht mehr einspielen
        idle()
        assertEquals(listOf("prüfen", "aufräumen"), calls)
    }

    @Test
    fun cancelDuringTheCheckShowsNoPreview() {
        val never = CompletableDeferred<RestoreOpen>()
        val runner = runner(open = { never.await() })
        runner.check(uri)
        idle()
        runner.cancel()
        idle()
        assertNull(runner.step)
        assertEquals(listOf("prüfen", "aufräumen"), calls)
    }

    /** Zwei Tipper auf „Abbrechen“: das zweite Aufräumen träfe sonst womöglich schon die nächste Prüfung. */
    @Test
    fun cancellingTwiceCleansUpOnce() {
        val runner = runner()
        runner.check(uri)
        idle()
        runner.cancel()
        runner.cancel()
        idle()
        assertEquals(listOf("prüfen", "aufräumen"), calls)
        runner.check(uri)
        idle()
        runner.cancel() // nach dem Aufräumen geht Abbrechen wieder
        idle()
        assertNull(runner.step)
    }

    @Test
    fun cancelWhileRestoringIsIgnored() {
        val done = CompletableDeferred<RestoreResult>()
        val runner = runner(restore = { done.await() })
        runner.check(uri)
        idle()
        runner.confirm()
        idle()
        runner.cancel()
        assertEquals(RestoreStep.Restoring, runner.step)
        done.complete(RestoreResult.Done(preview))
        idle()
        assertEquals("Eingespielt. Neu dazu: 3 Tracks, 5 Punkte, 1 Ordner.", runner.message)
    }

    @Test
    fun errorsSayWhyAndThatNothingChanged() {
        val runner = runner(open = { RestoreOpen.Failed(RestoreError.NEWER_VERSION) })
        runner.check(uri)
        idle()
        assertNull(runner.step)
        assertEquals(
            "Die Sicherung stammt aus einer neueren App-Version. Aktualisiere zuerst TrailScout. Deine Tracks und Punkte sind unverändert.",
            runner.message,
        )
        val failing = runner(restore = { RestoreResult.Failed(RestoreError.WRITE_FAILED) })
        failing.check(uri)
        idle()
        failing.confirm()
        idle()
        assertEquals(true, failing.message?.endsWith("Deine Tracks und Punkte sind unverändert."))
        assertNull(failing.step)
    }

    @Test
    fun withoutAFileNothingHappens() {
        val runner = runner()
        runner.check(null)
        idle()
        assertNull(runner.step)
        assertEquals(emptyList<String>(), calls)
    }
}
