package de.ctreitges.locuscraft.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.io.PointPhotos
import de.ctreitges.locuscraft.library.MemoryLibraryDao
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.points.PhotoRules
import de.ctreitges.locuscraft.ui.library.UndoDelete
import de.ctreitges.locuscraft.ui.library.Undoable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

/**
 * „Rückgängig“ scheitert am vollen Speicher: Das Gelöschte bleibt samt Foto gemerkt, bis es zurück ist oder der Nutzer
 * verzichtet. Verdrahtet wie in MainActivity: Eine Meldung mit „Rückgängig“ kommt mit ihrem Vorgang ([button]).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class UndoFailedTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val lib = MemoryLibraryDao()
    private val full = IOException("database or disk is full")
    private val undo = UndoDelete()
    private val crashes = mutableListOf<Throwable>()
    private var message: String? = null

    /** Vorgang der stehenden Meldung. */
    private var button: Undoable? = null

    /** Lebt so lange wie die Activity. */
    private var activity = newScope()
    private var controller = newController()

    private fun newScope() =
        CoroutineScope(SupervisorJob() + Dispatchers.Unconfined + CoroutineExceptionHandler { _, e -> crashes += e })

    private fun newController() = LibraryController(
        context, activity, lib, undoDelete = undo,
        onUndoable = {
            button = it
            message = it.message
        },
    ) {
        button = null
        message = it
    }

    /** Die 10 Sekunden sind um. */
    private fun messageExpires() {
        message = null
        button?.let(controller::forgetUndo)
        button = null
    }

    /** Neue Activity; Gelöschtes meldet sich dort von selbst wieder (MapMessages). */
    private fun rotate() {
        activity.cancel()
        activity = newScope()
        controller = newController()
        controller.sweepPhotos()
    }

    private fun track(name: String): TrackEntity = runBlocking {
        val id = lib.insertTrack(TrackEntity(name = name, startedAtMillis = 1_000))
        lib.insertTrackPoints(
            List(5) { TrackPointEntity(trackId = id, lat = 50.0 + it * 0.001, lon = 7.0, timeMillis = it * 60_000L, altitudeM = 300.0) },
        )
        lib.track(id)!!
    }

    private fun pointWithPhoto(name: String): PointEntity = runBlocking {
        val photo = PhotoRules.newName()
        photoFile(photo).apply { parentFile!!.mkdirs() }.writeText("jpeg")
        lib.point(lib.insertPoint(PointEntity(name = name, lat = 50.3, lon = 6.9, symbol = "VIEW", createdAtMillis = 1, photo = photo)))!!
    }

    private fun photoFile(name: String) = File(context.filesDir, "${PointPhotos.DIR}/$name")

    private fun delete(point: PointEntity) = controller.deletePoint(PointEdit(point, isNew = false))

    /** Löscht, dann läuft der Speicher voll und „Rückgängig“ scheitert. */
    private fun failUndo() {
        lib.writeError = full
        controller.undo(button!!)
    }

    private fun retry() = controller.retryUndo(controller.undoFailed!!)

    /** Fotos löscht ein Hintergrund-Faden: kurz warten, bevor „noch da“ etwas heißt. */
    private suspend fun assertPhotoStays(point: PointEntity) {
        delay(200)
        assertTrue("Foto noch da", photoFile(point.photo!!).exists())
    }

    @After
    fun nothingCrashed() = assertEquals(emptyList<Throwable>(), crashes)

    @Test
    fun trackStaysUntilThereIsRoom() {
        val track = track("Ahrtal")
        val before = lib.data.value
        controller.deleteTrack(track)

        failUndo()
        assertEquals("Ahrtal", controller.undoFailed?.name)
        assertFalse("der Hinweis übernimmt, kein zweiter Knopf", controller.canUndo(button!!))

        messageExpires() // Platz schaffen dauert länger als die Meldung
        retry() // zweiter Fehlversuch
        assertEquals("Ahrtal", controller.undoFailed?.name)

        lib.writeError = null
        retry()
        assertEquals(before, lib.data.value)
        assertEquals("Der Track ist wieder da.", message)
        assertNull(controller.undoFailed)
    }

    @Test
    fun pointKeepsItsPhotoThroughExpiryRotationAndCleanup() = runBlocking {
        val point = pointWithPhoto("Blick")
        delete(point)

        failUndo()
        messageExpires()
        rotate()
        assertPhotoStays(point)
        assertEquals("Hinweis steht nach dem Drehen wieder da", "Blick", controller.undoFailed?.name)

        retry()
        controller.sweepPhotos()
        assertPhotoStays(point)

        lib.writeError = null
        retry()
        controller.sweepPhotos()
        assertEquals(point, lib.point(point.id))
        assertEquals("Der Punkt ist wieder da.", message)
        assertPhotoStays(point)
    }

    @Test
    fun otherMessageDoesNotDropIt() = runBlocking {
        val point = pointWithPhoto("Blick")
        delete(point)
        failUndo()

        message = "Karte gewechselt: Eifel"
        button = null

        assertPhotoStays(point)
        lib.writeError = null
        retry()
        assertEquals(point, lib.point(point.id))
    }

    @Test
    fun laterDeletionsLeaveItAlone() = runBlocking {
        val point = pointWithPhoto("Blick")
        val track = track("Ahrtal")
        val other = track("Moseltal")
        val before = lib.data.value
        delete(point)
        failUndo()

        lib.writeError = null
        controller.deleteTrack(track)
        failUndo() // auch das zweite scheitert: beide bleiben
        lib.writeError = null
        controller.deleteTrack(other)
        controller.undo(button!!) // das dritte klappt und betrifft nur sich selbst
        assertEquals(listOf(other), lib.data.value.tracks)
        assertPhotoStays(point)

        assertEquals("der Hinweis wechselt nicht von selbst", "Blick", controller.undoFailed?.name)
        retry()
        assertEquals("Ahrtal", controller.undoFailed?.name)
        retry()
        assertNull(controller.undoFailed)
        assertEquals(before.tracks.toSet(), lib.data.value.tracks.toSet())
        assertEquals(before.trackPoints, lib.data.value.trackPoints)
        assertEquals(before.points, lib.data.value.points)
    }

    @Test
    fun onlyDiscardingGivesItUp() = runBlocking {
        val point = pointWithPhoto("Blick")
        delete(point)
        failUndo()
        val failed = controller.undoFailed!!

        controller.discardUndo(failed)

        assertNull(controller.undoFailed)
        withTimeout(5_000) { while (photoFile(point.photo!!).exists()) delay(10) }
        lib.writeError = null
        controller.retryUndo(failed) // zweiter Tipp auf den alten Hinweis
        assertNull(lib.point(point.id))
    }

    @Test
    fun photoStaysWhileThePointIsWritten() = runBlocking {
        val point = pointWithPhoto("Blick")
        delete(point)
        val slow = CompletableDeferred<Unit>()
        lib.slowInsert = slow

        controller.undo(button!!)
        messageExpires()
        controller.sweepPhotos()
        assertPhotoStays(point)

        slow.complete(Unit)
        assertEquals(point, lib.point(point.id))
        assertPhotoStays(point)
    }

    @Test
    fun rotationWhileWritingStillBringsItBack() = runBlocking {
        val point = pointWithPhoto("Blick")
        delete(point)
        val slow = CompletableDeferred<Unit>()
        lib.slowInsert = slow

        controller.undo(button!!)
        rotate()
        slow.complete(Unit)

        assertEquals(point, lib.point(point.id))
        assertNull(controller.undoFailed)
        assertPhotoStays(point)
    }

    @Test
    fun lateOrSecondTapLeavesAnEarlierQuickPointAlone() = runBlocking {
        controller.quickPoints.add(50.3, 6.9)
        val quick = lib.allPoints().single()
        messageExpires()

        controller.deleteTrack(track("Ahrtal"))
        val tapped = button!!
        controller.undo(tapped)
        controller.undo(tapped) // Doppeltipp
        assertEquals(listOf(quick), lib.allPoints())

        controller.deleteTrack(lib.allSavedTracks().single())
        val expired = button!!
        messageExpires()
        controller.undo(expired) // gerade abgelaufen
        assertEquals(listOf(quick), lib.allPoints())
        assertEquals("abgelaufen: bleibt gelöscht", emptyList<TrackEntity>(), lib.allSavedTracks())
    }

    @Test
    fun quickPointUndoStillWorksWhileADeletionWaits() = runBlocking {
        val track = track("Ahrtal")
        controller.deleteTrack(track)
        failUndo()
        lib.writeError = null
        controller.quickPoints.add(50.3, 6.9)

        controller.undo(button!!)

        assertEquals(emptyList<PointEntity>(), lib.allPoints())
        assertEquals("Ahrtal", controller.undoFailed?.name)
        retry()
        assertEquals(track, lib.track(track.id))
    }
}
