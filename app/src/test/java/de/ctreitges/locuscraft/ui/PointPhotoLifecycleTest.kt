package de.ctreitges.locuscraft.ui

import android.content.Context
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.io.PointPhotos
import de.ctreitges.locuscraft.library.AppDatabase
import de.ctreitges.locuscraft.library.FolderEntity
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.points.PhotoRules
import de.ctreitges.locuscraft.points.PointForm
import de.ctreitges.locuscraft.points.PointSymbol
import de.ctreitges.locuscraft.ui.library.UndoDelete
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/**
 * Foto am Punkt (F25): ein Foto lebt genau so lange wie sein Punkt. Abbrechen verwirft ein neues Foto, Ersetzen löscht
 * das alte erst beim Speichern, Löschen von Punkt (nach „Rückgängig“) oder Ordner nimmt die Fotos mit. Dazu der Schnellpunkt mit Rückgängig.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PointPhotoLifecycleTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = AppDatabase.build(context, "photo-lifecycle-test.db")
    private val lib = db.libraryDao()
    private val messages = mutableListOf<String>()
    private val undo = UndoDelete()
    private val controller = LibraryController(context, CoroutineScope(Dispatchers.Default), lib, undoDelete = undo) { synchronized(messages) { messages += it } }

    @After
    fun close() {
        db.close()
        context.deleteDatabase("photo-lifecycle-test.db")
    }

    /** Eine Foto-Datei, wie PointPhotos sie anlegt (Inhalt egal). */
    private fun photoFile(): String {
        val name = PhotoRules.newName()
        File(context.filesDir, PointPhotos.DIR).apply { mkdirs() }.resolve(name).writeText("jpeg")
        return name
    }

    private fun exists(name: String) = File(context.filesDir, "${PointPhotos.DIR}/$name").exists()

    private suspend fun until(what: String, check: suspend () -> Boolean) {
        withTimeout(5_000) { while (!check()) delay(10) }
        assertTrue(what, check())
    }

    private fun form(name: String) = PointForm(name, PointSymbol.VIEW, "", "")

    @Test
    fun cancelDiscardsNewPhotoButKeepsSavedOne() = runBlocking {
        val saved = photoFile()
        val id = lib.insertPoint(PointEntity(name = "Blick", lat = 50.3, lon = 6.9, symbol = "VIEW", createdAtMillis = 1, photo = saved))
        val fresh = photoFile()
        val edit = PointEdit(lib.point(id)!!, isNew = false)
        assertEquals(saved, edit.savedPhoto)
        controller.pointEdit = edit.copy(point = edit.point.copy(photo = fresh))

        controller.cancelPointEdit()

        assertNull(controller.pointEdit)
        until("neues Foto gelöscht") { !exists(fresh) }
        assertTrue("gespeichertes Foto bleibt", exists(saved))
        assertEquals(saved, lib.point(id)!!.photo)
    }

    @Test
    fun replacingPhotoDeletesOldOneOnlyOnSave() = runBlocking {
        val old = photoFile()
        val id = lib.insertPoint(PointEntity(name = "Blick", lat = 50.3, lon = 6.9, symbol = "VIEW", createdAtMillis = 1, photo = old))
        val new = photoFile()
        val edit = PointEdit(lib.point(id)!!, isNew = false).let { it.copy(point = it.point.copy(photo = new)) }
        assertTrue(exists(old))

        controller.savePoint(edit, form("Blick"))

        until("neues Foto gespeichert") { lib.point(id)?.photo == new }
        until("altes Foto gelöscht") { !exists(old) }
        assertTrue(exists(new))
    }

    @Test
    fun newPointKeepsItsPhotoOnSave() = runBlocking {
        val photo = photoFile()
        controller.startNewPoint(50.3, 6.9)
        val edit = controller.pointEdit!!.let { it.copy(point = it.point.copy(photo = photo)) }
        assertNull(edit.savedPhoto)

        controller.savePoint(edit, form("Quelle"))

        until("Punkt mit Foto gespeichert") { newestPoint()?.photo == photo }
        assertTrue(exists(photo))
    }

    @Test
    fun deletingPointDeletesItsPhoto() = runBlocking {
        val photo = photoFile()
        val id = lib.insertPoint(PointEntity(name = "Blick", lat = 50.3, lon = 6.9, symbol = "VIEW", createdAtMillis = 1, photo = photo))
        val other = photoFile()
        lib.insertPoint(PointEntity(name = "Bank", lat = 50.4, lon = 6.8, symbol = "PIN", createdAtMillis = 2, photo = other))

        controller.deletePoint(PointEdit(lib.point(id)!!, isNew = false))

        until("Punkt weg") { lib.point(id) == null }
        until("Meldung mit Rückgängig") { undo.waiting.isNotEmpty() }
        assertTrue("Foto bleibt, solange die Meldung steht", exists(photo))
        controller.forgetUndo(undo.waiting.single())
        until("Foto weg") { !exists(photo) }
        assertTrue("Foto eines anderen Punkts bleibt", exists(other))
    }

    @Test
    fun deletingFolderDeletesPhotosOfItsPoints() = runBlocking {
        val folderId = lib.insertFolder(FolderEntity(name = "Eifel"))
        val inside = photoFile()
        val outside = photoFile()
        lib.insertPoint(PointEntity(name = "Burg", lat = 50.3, lon = 6.9, symbol = "VIEW", folderId = folderId, createdAtMillis = 1, photo = inside))
        lib.insertPoint(PointEntity(name = "Bank", lat = 50.4, lon = 6.8, symbol = "PIN", createdAtMillis = 2, photo = outside))

        controller.actions(onShowTrack = {}, onImportFile = {}).onDeleteFolder(lib.folder(folderId)!!)

        until("Foto im Ordner weg") { !exists(inside) }
        assertTrue("Foto außerhalb bleibt", exists(outside))
    }

    @Test
    fun photoStateSurvivesRecreation() {
        val saved = photoFile()
        val fresh = photoFile()
        val point = PointEntity(id = 4, name = "Blick", lat = 50.3, lon = 6.9, symbol = "VIEW", createdAtMillis = 1, photo = saved)
        val edit = PointEdit(point, isNew = false).let { it.copy(point = it.point.copy(photo = fresh)) }

        val back = PointEdit.fromBundle(edit.toBundle())

        assertEquals(edit, back)
        assertEquals(fresh, back.pendingPhoto)
        assertEquals(saved, back.savedPhoto)
        // Und über den Controller (Drehen, Prozessende)
        controller.pointEdit = edit
        val out = Bundle().also(controller::saveState)
        val after = LibraryController(context, CoroutineScope(Dispatchers.Default), lib) {}
        after.restoreState(out)
        assertEquals(edit, after.pointEdit)
    }

    @Test
    fun quickPointIsSavedAtOnceAndCanBeUndone() = runBlocking {
        controller.quickPoints.add(50.3412, 6.9518)

        until("Schnellpunkt gespeichert") { newestPoint() != null }
        val point = newestPoint()!!
        assertEquals("PIN", point.symbol)
        assertTrue(point.name, Regex("^Punkt \\d{2}:\\d{2}$").matches(point.name))
        assertEquals(50.3412, point.lat, 0.0)
        assertEquals(6.9518, point.lon, 0.0)
        assertEquals("Meine Punkte", point.folderId?.let { lib.folder(it)?.name })
        until("Meldung mit Rückgängig") { controller.quickPoints.last != null }
        assertEquals(point.id, controller.quickPoints.last!!.id)
        assertTrue(synchronized(messages) { messages.contains(controller.quickPoints.last!!.message) })

        controller.undo(controller.quickPoints.last!!)

        assertNull(controller.quickPoints.last)
        until("Schnellpunkt entfernt") { lib.point(point.id) == null }
    }

    private suspend fun newestPoint() = lib.allPoints().maxByOrNull { it.id }

    @Test
    fun quickPointFollowsFolderOfLastPoint() = runBlocking {
        val folderId = lib.insertFolder(FolderEntity(name = "Ahr"))
        lib.insertPoint(PointEntity(name = "Alt", lat = 50.5, lon = 7.0, symbol = "PIN", folderId = folderId, createdAtMillis = 1))

        controller.quickPoints.add(50.3, 6.9)

        until("Schnellpunkt im Ordner des letzten Punkts") { newestPoint()?.name?.startsWith("Punkt ") == true }
        assertEquals(folderId, newestPoint()!!.folderId)
        assertNotNull(controller.quickPoints.last)
        assertFalse(controller.photo.busy)
    }

    /** Review PR #33: beim Start verschwinden nur Fotos, die weder ein Punkt noch der offene Punkt-Bildschirm nennt. */
    @Test
    fun startupSweepRemovesOnlyOrphans() = runBlocking {
        val used = photoFile()
        val pending = photoFile()
        val orphan = photoFile()
        lib.insertPoint(PointEntity(name = "Blick", lat = 50.3, lon = 6.9, symbol = "VIEW", createdAtMillis = 1, photo = used))
        controller.startNewPoint(50.3, 6.9)
        controller.pointEdit = controller.pointEdit!!.let { it.copy(point = it.point.copy(photo = pending)) }

        controller.sweepPhotos()

        until("verwaistes Foto weg") { !exists(orphan) }
        assertTrue(exists(used))
        assertTrue(exists(pending))
    }

    /** Review PR #33: der Schnellpunkt landet nie unbemerkt unsichtbar. Ist „Meine Punkte“ ausgeblendet, bleibt er ohne Ordner. */
    @Test
    fun quickPointIsOnTheMapEvenIfItsUsualFolderIsHidden() = runBlocking {
        lib.insertFolder(FolderEntity(name = "Meine Punkte", visible = false))

        controller.quickPoints.add(50.3, 6.9)

        until("Meldung") { controller.quickPoints.last != null }
        assertEquals("ohne Ordner", null, newestPoint()!!.folderId)
        assertEquals("auf der Karte", listOf(controller.quickPoints.last!!.id), lib.observeMapPoints().first().map { it.id })
        assertFalse(controller.quickPoints.last!!.message, controller.quickPoints.last!!.message.contains("ausgeblendet"))
    }
}
