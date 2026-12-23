package de.ctreitges.locuscraft.ui

import android.content.Context
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.R
import de.ctreitges.locuscraft.io.PointPhotos
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.FolderRename
import de.ctreitges.locuscraft.library.MemoryLibraryDao
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.library.TrackActivity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackPointEntity
import de.ctreitges.locuscraft.points.PhotoRules
import de.ctreitges.locuscraft.points.PointForm
import de.ctreitges.locuscraft.points.PointRules
import de.ctreitges.locuscraft.points.PointSymbol
import de.ctreitges.locuscraft.recording.SaveForm
import de.ctreitges.locuscraft.track.GeoPoint
import de.ctreitges.locuscraft.ui.library.LibraryUiState
import de.ctreitges.locuscraft.ui.library.UndoDelete
import de.ctreitges.locuscraft.ui.library.Undoable
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

/**
 * Bibliothek aus Sicht des Nutzers: Werte nach „Weiter aufzeichnen“, voller Speicher ohne Absturz und ohne verlorene
 * Eingabe, Löschen mit „Rückgängig“. Die Datenbank ist im Speicher ([MemoryLibraryDao]); Room prüft UndoDeleteTest.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class LibraryControllerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val lib = MemoryLibraryDao()
    private val full = IOException("database or disk is full")

    /** Was in der App ein Absturz wäre. */
    private val crashes = mutableListOf<Throwable>()

    /** Stehende Meldung und ihr Vorgang, wenn „Rückgängig“ daneben steht. */
    private var message: String? = null
    private var button: Undoable? = null

    private fun controller(undo: UndoDelete = UndoDelete()) = LibraryController(
        context,
        CoroutineScope(SupervisorJob() + Dispatchers.Unconfined + CoroutineExceptionHandler { _, e -> crashes += e }),
        lib,
        undoDelete = undo,
        onUndoable = {
            button = it
            message = it.message
        },
    ) {
        button = null
        message = it
    }

    private val controller = controller()

    private fun trackPoints(trackId: Long, from: Int, count: Int) = List(count) { i ->
        val n = from + i
        TrackPointEntity(trackId = trackId, lat = 50.0 + n * 0.001, lon = 7.0, timeMillis = n * 60_000L, altitudeM = 300.0 + n * 5)
    }

    private suspend fun track(name: String, points: Int, folderId: Long? = null): TrackEntity {
        val id = lib.insertTrack(TrackEntity(name = name, startedAtMillis = 1_000, activeMillis = points * 60_000L, folderId = folderId))
        lib.insertTrackPoints(trackPoints(id, 0, points))
        return lib.track(id)!!
    }

    private fun photoFile(): String = PhotoRules.newName().also {
        File(context.filesDir, PointPhotos.DIR).apply { mkdirs() }.resolve(it).writeText("jpeg")
    }

    private fun exists(photo: String) = File(context.filesDir, "${PointPhotos.DIR}/$photo").exists()

    private suspend fun until(what: String, check: () -> Boolean) {
        withTimeout(5_000) { while (!check()) delay(10) }
        assertTrue(what, check())
    }

    private fun point(name: String, photo: String? = null, folderId: Long? = null) =
        PointEntity(name = name, lat = 50.3, lon = 6.9, symbol = "VIEW", createdAtMillis = 1, photo = photo, folderId = folderId)

    // --- „Weiter aufzeichnen“ ---

    @Test
    fun lengthAndDurationFollowAContinuedRecording() = runBlocking {
        val track = track("Runde", points = 11)
        val before = controller.summaries(listOf(track)).getValue(track.id)
        assertEquals(1_112.0, before.lengthM, 5.0)
        assertEquals(11 * 60_000L, before.durationMillis)

        lib.insertTrackPoints(trackPoints(track.id, 11, 10))
        val longer = track.copy(activeMillis = 21 * 60_000L)

        val after = controller.summaries(listOf(longer)).getValue(track.id)
        assertEquals(2_224.0, after.lengthM, 5.0)
        assertEquals(21 * 60_000L, after.durationMillis)
    }

    @Test
    fun elevationProfileFollowsAContinuedRecording() = runBlocking {
        val track = track("Runde", points = 11)
        val before = controller.elevation(track)!!.points.last().distanceM
        lib.insertTrackPoints(trackPoints(track.id, 11, 10))

        val after = controller.elevation(track)!!.points.last().distanceM

        assertEquals(1_112.0, before, 5.0)
        assertEquals(2_224.0, after, 5.0)
    }

    // --- Speicher voll ---

    @Test
    fun newPointSurvivesFullStorage() = runBlocking {
        controller.startNewPoint(50.3, 6.9)
        val edit = controller.pointEdit!!
        val form = PointForm("Quelle", PointSymbol.VIEW, "kalt", "Eifel")
        lib.writeError = full

        controller.savePoint(edit, form)

        assertEquals(emptyList<Throwable>(), crashes)
        assertTrue("Hinweis „Nicht gespeichert“", controller.saveFailed)
        assertEquals("Formular bleibt offen", edit, controller.pointEdit)
        assertNull(message)

        lib.writeError = null
        controller.dismissSaveFailed()
        controller.savePoint(edit, form)
        assertNull(controller.pointEdit)
        assertFalse(controller.saveFailed)
        assertEquals("Punkt gespeichert: Quelle", message)
        assertEquals(listOf("Quelle" to "kalt"), lib.allPoints().map { it.name to it.note })
    }

    @Test
    fun renamedTrackSurvivesFullStorage() = runBlocking {
        val track = track("Aufzeichnung", points = 3)
        val form = SaveForm("Ahrtal", "mit Pause", TrackActivity.BIKE, "")
        controller.trackEdit = track
        lib.writeError = full

        controller.saveTrackEdit(track, form)

        assertEquals(emptyList<Throwable>(), crashes)
        assertTrue(controller.saveFailed)
        assertEquals("Formular bleibt offen", track, controller.trackEdit)
        assertEquals("Aufzeichnung", lib.track(track.id)!!.name)

        lib.writeError = null
        controller.saveTrackEdit(track, form)
        assertNull(controller.trackEdit)
        assertEquals("Ahrtal", lib.track(track.id)!!.name)
    }

    // --- Ordner des nächsten Punkts nach „Hier parke ich“ ---

    /** So legt „Hier parke ich“ das Auto ab. */
    private suspend fun park() = RoomParkingPoints(lib).add(
        PointRules.newPoint(50.4, 7.1, "Parkplatz 22.12.2026 09:00", 5).copy(symbol = PointSymbol.PARKING.name),
        context.getString(R.string.parking_folder),
    ).first

    private suspend fun folderOfNewest() = lib.allPoints().maxBy { it.id }.folderId?.let { lib.folder(it)!!.name }

    private suspend fun folderInForm(): String {
        val edit = PointEdit(PointRules.newPoint(50.3, 6.9, "Neu", 9), isNew = true)
        return controller.folderNameFor(edit, lib.allFolders(), lib.allPoints())
    }

    @Test
    fun parkingDoesNotMoveTheNextPoint() = runBlocking {
        val ahr = lib.insertFolder(FolderEntity(name = "Ahr"))
        lib.insertPoint(point("Quelle", folderId = ahr))
        park()
        assertEquals("Formular", "Ahr", folderInForm())
        controller.quickPoints.add(50.3, 6.9)
        assertEquals("Punkt hier", "Ahr", folderOfNewest())
    }

    @Test
    fun theFirstPointAfterParkingGoesToTheUsualFolder() = runBlocking {
        park()
        assertEquals("Formular", "Meine Punkte", folderInForm())
        controller.quickPoints.add(50.3, 6.9)
        assertEquals("Punkt hier", "Meine Punkte", folderOfNewest())
    }

    /** Vor dem Fix landeten eigene Punkte im Ordner „Parkplatz“; sie ziehen die nächsten nicht weiter dorthin. */
    @Test
    fun anOwnPointInTheParkingFolderDoesNotKeepTheNextOnesThere() = runBlocking {
        val car = park()
        lib.insertPoint(point("Bank", folderId = car.folderId))
        assertEquals("Formular", "Meine Punkte", folderInForm())
        controller.quickPoints.add(50.3, 6.9)
        assertEquals("Punkt hier", "Meine Punkte", folderOfNewest())
    }

    /** Ordner umbenannt: Das Auto erkennt man noch am Zeichen. Bewusst „ohne Ordner“ bleibt ohne Ordner. */
    @Test
    fun aRenamedParkingFolderDoesNotCountEither() = runBlocking {
        lib.insertPoint(point("Quelle"))
        val car = park()
        lib.setFolderName(car.folderId!!, "Auto")
        assertEquals("Formular", "", folderInForm())
        controller.quickPoints.add(50.3, 6.9)
        assertNull("Punkt hier", folderOfNewest())
    }

    // --- Ausgeblendete Ordner ---

    private suspend fun onMap() = lib.observeMapPoints().first().map { it.name }

    private suspend fun saveNew(name: String, folder: String) {
        val edit = PointEdit(PointRules.newPoint(50.3, 6.9, name, 9), isNew = true)
        controller.savePoint(edit, PointRules.form(edit.point, folder))
    }

    @Test
    fun aNewPointIsOnTheMapEvenIfItsUsualFolderIsHidden() = runBlocking {
        lib.insertFolder(FolderEntity(name = "Meine Punkte", visible = false))
        assertEquals("Formular", "", folderInForm())
        saveNew("Bank", folderInForm())
        assertEquals(listOf("Bank"), onMap())

        controller.quickPoints.add(50.3, 6.9)
        assertNull("Punkt hier", folderOfNewest())
        assertEquals(2, onMap().size)
    }

    /** Wer den Ordner selbst wählt, behält ihn. „Einblenden“ zeigt genau diesen Ordner und ändert sonst nichts. */
    @Test
    fun showingTheFolderAtTheMessageBringsThePointToTheMap() = runBlocking {
        val mosel = lib.insertFolder(FolderEntity(name = "Mosel", visible = false))
        lib.insertFolder(FolderEntity(name = "Ahr", visible = false))
        lib.insertFolder(FolderEntity(name = "Eifel"))
        saveNew("Bank", "Mosel")
        assertEquals(context.getString(R.string.point_saved_hidden, "Bank", "Mosel"), message)
        assertEquals("die App blendet nie von selbst ein", emptyList<String>(), onMap())
        val before = lib.data.value

        controller.undo(checkNotNull(button) { "kein Knopf an der Meldung" })

        assertEquals(listOf("Bank"), onMap())
        val expected = before.copy(folders = before.folders.map { if (it.id == mosel) it.copy(visible = true) else it })
        assertEquals("nur dieser Ordner ändert sich", expected, lib.data.value)
    }

    @Test
    fun aFolderThatCannotBeShownIsReported() = runBlocking {
        lib.insertFolder(FolderEntity(name = "Mosel", visible = false))
        saveNew("Bank", "Mosel")
        val show = checkNotNull(button) { "kein Knopf an der Meldung" }
        lib.writeError = full

        controller.undo(show)

        assertEquals(context.getString(R.string.lib_change_failed), message)
        assertEquals("Knopf zum Wiederholen", NoticeAction.SHOW_FOLDER, button?.action)
        assertEquals(emptyList<Throwable>(), crashes)
        assertEquals(emptyList<String>(), onMap())
    }

    @Test
    fun aPointInAVisibleFolderNeedsNoButton() = runBlocking {
        lib.insertFolder(FolderEntity(name = "Eifel"))
        saveNew("Bank", "Eifel")
        assertEquals(context.getString(R.string.point_saved, "Bank"), message)
        assertNull(button)
    }

    @Test
    fun quickPointKeepsPlaceAndTimeUntilThereIsRoom() = runBlocking {
        lib.writeError = full
        controller.quickPoints.add(50.3412, 6.9518)

        assertEquals(emptyList<Throwable>(), crashes)
        val failed = controller.quickPoints.failed!!
        assertNull("keine Erfolgsmeldung", message)

        // Drehen, während der Hinweis steht.
        val state = Bundle().also(controller::saveState)
        val after = controller()
        after.restoreState(state)
        assertEquals(failed, after.quickPoints.failed)

        lib.writeError = null
        after.quickPoints.retry()
        assertNull(after.quickPoints.failed)
        val saved = lib.allPoints().single()
        assertEquals(GeoPoint(50.3412, 6.9518), GeoPoint(saved.lat, saved.lon))
        assertEquals(failed.atMillis, saved.createdAtMillis)
    }

    @Test
    fun failedDeletionKeepsTheTrackAndSaysSo() = runBlocking {
        val track = track("Runde", points = 5)
        val before = lib.data.value
        lib.writeError = full

        controller.deleteTrack(track)

        assertEquals(emptyList<Throwable>(), crashes)
        assertEquals(before, lib.data.value)
        assertTrue(message, message!!.contains("nicht geklappt"))
        assertNull("kein Rückgängig", button)
    }

    // --- Rückgängig ---

    /** Bestand wie auf dem Handy: 11 Tracks, zusammen gut 100 000 Punkte. Nur der gelöschte ändert sich, dann keiner. */
    @Test
    fun undoRestoresTheTrackInARealisticLibrary() = runBlocking {
        val folder = lib.insertFolder(FolderEntity(name = "Eifel"))
        val tracks = List(11) { track("Tour $it", points = 9_100, folderId = folder) }
        lib.insertPoints(List(4_000) { point("Punkt $it", folderId = folder) })
        val before = lib.data.value

        controller.ui.openTrack = tracks[4].id
        controller.deleteTrack(tracks[4])

        assertEquals("Track gelöscht: Tour 4", message)
        assertNull(controller.ui.openTrack)
        assertEquals(before.tracks - tracks[4], lib.data.value.tracks)
        assertEquals(10 * 9_100, lib.data.value.trackPoints.size)
        assertEquals(before.points, lib.data.value.points)
        val deleted = button!!
        assertTrue(controller.canUndo(deleted))

        controller.undo(deleted)

        assertEquals("Der Track ist wieder da.", message)
        assertEquals(before.tracks.toSet(), lib.data.value.tracks.toSet())
        assertEquals(before.trackPoints, lib.data.value.trackPoints)
        assertFalse("nur einmal", controller.canUndo(deleted))
    }

    @Test
    fun pointComesBackWithItsPhoto() = runBlocking {
        val photo = photoFile()
        val id = lib.insertPoint(point("Blick", photo))
        val saved = lib.point(id)!!
        controller.deletePoint(PointEdit(saved, isNew = false))
        assertNull(lib.point(id))
        assertTrue("Foto bleibt, solange „Rückgängig“ geht", exists(photo))
        controller.sweepPhotos()

        val deleted = button!!
        controller.undo(deleted)

        assertEquals("Der Punkt ist wieder da.", message)
        assertEquals(saved, lib.point(id))
        controller.forgetUndo(deleted)
        delay(200)
        assertTrue("Foto gehört wieder zum Punkt", exists(photo))
    }

    @Test
    fun photoGoesWhenTheMessageIsGone() = runBlocking {
        val photo = photoFile()
        val id = lib.insertPoint(point("Blick", photo))
        controller.deletePoint(PointEdit(lib.point(id)!!, isNew = false))
        val deleted = button!!

        controller.forgetUndo(deleted)

        assertFalse(controller.canUndo(deleted))
        until("Foto gelöscht") { !exists(photo) }
        controller.undo(deleted)
        assertNull("zu spät: bleibt gelöscht", lib.point(id))
    }

    @Test
    fun undoSurvivesRotationAndFullStorage() = runBlocking {
        val undo = UndoDelete()
        val track = track("Runde", points = 5)
        val before = lib.data.value
        controller(undo).deleteTrack(track)
        val deleted = button!!
        val rotated = controller(undo)

        lib.writeError = full
        rotated.undo(deleted)
        assertEquals(emptyList<Throwable>(), crashes)
        rotated.forgetUndo(deleted)

        val again = controller(undo)
        lib.writeError = null
        again.retryUndo(again.undoFailed!!)
        assertEquals(before, lib.data.value)
        assertEquals("Der Track ist wieder da.", message)
    }

    // --- Ordner, Stand der Liste, Planer ---

    @Test
    fun renamingRefusesATakenNameAndKeepsEverything() = runBlocking {
        val eifel = lib.insertFolder(FolderEntity(name = "Eifel"))
        lib.insertFolder(FolderEntity(name = "Ägypten"))
        track("Runde", points = 3, folderId = eifel)
        val before = lib.data.value
        val folder = lib.folder(eifel)!!

        assertEquals(FolderRename.TAKEN, controller.renameFolder(folder, " ägypten "))
        assertNull(message)
        assertEquals(before, lib.data.value)

        assertEquals(FolderRename.DONE, controller.renameFolder(folder, " Vulkaneifel "))
        assertEquals("Der Ordner heißt jetzt „Vulkaneifel“.", message)
        assertEquals("Vulkaneifel", lib.folder(eifel)!!.name)
        assertEquals(before.tracks, lib.data.value.tracks)

        lib.writeError = full
        assertNull(controller.renameFolder(folder, "Ahr"))
        assertEquals("Vulkaneifel", lib.folder(eifel)!!.name)
    }

    @Test
    fun listKeepsItsStateAfterRotation() {
        controller.ui.toggleFolder(3)
        controller.ui.toggleFolder(LibraryUiState.NO_FOLDER)
        controller.ui.openTrack = 7
        val state = Bundle().also(controller::saveState)

        val after = controller()
        after.restoreState(state)

        assertEquals(setOf(3L, LibraryUiState.NO_FOLDER), after.ui.collapsed)
        assertEquals(7L, after.ui.openTrack)
    }

    @Test
    fun plannerGetsStartAndEndOfTheTrack() = runBlocking {
        val track = track("Runde", points = 50)
        var opened: List<GeoPoint>? = null

        controller.loadPlannerPoints(track) { opened = it }

        until("Punkte geladen") { opened != null }
        assertEquals(GeoPoint(50.0, 7.0), opened!!.first())
        assertEquals(50.049, opened!!.last().lat, 1e-9)

        controller.loadPlannerPoints(track("Kurz", points = 1)) { error("zu kurz") }
        until("Grund genannt") { message != null }
        assertEquals("Der Track hat zu wenige Punkte zum Folgen.", message)
        assertNotNull(lib.track(track.id))
    }
}
